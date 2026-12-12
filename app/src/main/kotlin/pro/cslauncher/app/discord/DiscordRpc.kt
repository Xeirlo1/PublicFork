package pro.cslauncher.app.discord

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import pro.cslauncher.core.presence.PresenceSpec
import pro.cslauncher.core.util.CsLog
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The official Discord Social SDK client of this process (libdiscord_partner_sdk.so + libcsdiscord.so).
 *
 * With only an application ID the SDK publishes Rich Presence through the Discord app installed and signed in on the
 * phone: no account linking, no login, no token here. Only one process should hold the connection at a time; the
 * launcher calls [shutdown] before the game process takes over.
 */
object DiscordRpc {
    /** Arclight Launcher Discord Developer Portal application ID (public identifier). */
    const val APPLICATION_ID = 1581345049021648978L
    const val DISCORD_PACKAGE = "com.discord"

    val libraryLoaded: Boolean by lazy {
        runCatching { System.loadLibrary("discord_partner_sdk"); System.loadLibrary("csdiscord"); true }
            .onFailure { CsLog.w("Discord", "Discord SDK library not available: ${it.message}") }.getOrDefault(false)
    }

    @Volatile var initialized = false; private set
    private var ticker: ScheduledExecutorService? = null

    fun discordInstalled(ctx: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33) ctx.packageManager.getPackageInfo(DISCORD_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(DISCORD_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /** Creates the client (once). The SDK needs an Activity to reach the Discord app. */
    @Synchronized
    fun initialize(activity: Activity): Boolean {
        if (initialized) return true
        if (!libraryLoaded) return false
        return runCatching {
            com.discord.socialsdk.DiscordSocialSdkInit.setEngineActivity(activity)   // always the live activity of this process
            val ok = nativeInit(APPLICATION_ID)
            initialized = ok
            if (ok) {
                ticker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "DiscordSdk-Callbacks").apply { isDaemon = true } }
                    .also { it.scheduleWithFixedDelay({ runCatching { nativeRunCallbacks() } }, 50, 100, TimeUnit.MILLISECONDS) }
                CsLog.i("Discord", "Discord Social SDK client ready")
            }
            ok
        }.onFailure { CsLog.w("Discord", "Discord SDK init failed: ${it.message}") }.getOrDefault(false)
    }

    fun update(spec: PresenceSpec): Boolean {
        if (!initialized) return false
        val b = spec.buttons
        return runCatching {
            nativeUpdate(spec.name, spec.details, spec.state, spec.largeImage, spec.largeText, spec.largeUrl, spec.smallImage, spec.smallText,
                spec.startEpochSec, spec.endEpochSec, spec.activityType, spec.statusDisplayType,
                b.getOrNull(0)?.label, b.getOrNull(0)?.url, b.getOrNull(1)?.label, b.getOrNull(1)?.url,
                spec.partyId, spec.partySize, spec.partyMax)
        }.onFailure { CsLog.w("Discord", "Presence update failed: ${it.message}") }.getOrDefault(false)
    }

    /** "" = nothing acknowledged yet, "ok" = accepted by the Discord app, otherwise the SDK's error. */
    fun lastResult(): String = if (initialized) runCatching { nativeLastResult() }.getOrDefault("") else ""

    /** Clears the presence and drops the client so the other process can own the connection. */
    @Synchronized
    fun shutdown() {
        ticker?.let { it.shutdownNow(); runCatching { it.awaitTermination(400, TimeUnit.MILLISECONDS) } }
        ticker = null
        if (initialized) {
            runCatching { nativeShutdown() }
            initialized = false
        }
    }

    @JvmStatic private external fun nativeInit(applicationId: Long): Boolean
    @JvmStatic private external fun nativeUpdate(name: String, details: String, state: String, largeImage: String?, largeText: String?, largeUrl: String?,
                                                 smallImage: String?, smallText: String?, startEpochSec: Long, endEpochSec: Long,
                                                 activityType: Int, statusDisplayType: Int,
                                                 button1Label: String?, button1Url: String?, button2Label: String?, button2Url: String?,
                                                 partyId: String?, partySize: Int, partyMax: Int): Boolean
    @JvmStatic private external fun nativeRunCallbacks()
    @JvmStatic private external fun nativeLastResult(): String
    @JvmStatic private external fun nativeShutdown()
}
