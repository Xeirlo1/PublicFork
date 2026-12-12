package pro.cslauncher.app.discord

import android.app.Activity
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import pro.cslauncher.app.Services
import pro.cslauncher.core.presence.*
import pro.cslauncher.core.profile.Profile
import pro.cslauncher.core.util.CsLog
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * Discord Rich Presence for this process, composed from what is running:
 *
 * * Launcher process: [launcherIdle] (Home screen, selected profile), [launching] (PLAY pressed), and
 *   [releaseLauncher] when the launcher goes to the background (clears and drops its SDK client).
 * * Game process (`:game`): [gameStarted] shows "Loading…" after a short delay (so the launcher has released the
 *   single connection to the Discord app first), then follows the game log ([onLogLine]); [gameExiting] clears it.
 *
 * All work (composition, icon uploads, SDK calls) runs on one background thread; the server status ping has its own.
 * Settings → Discord: on/off, show name & skin head, show server addresses.
 */
object DiscordPresence {
    private const val GAME_TAKEOVER_DELAY_MS = 1500L

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "DiscordPresence").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private var host = WeakReference<Activity>(null)
    private val icons by lazy { PresenceIcons(Services.app) }

    // ---- session state (guarded by this)
    private var scene = Scene.HOME
    private var info: PresenceInfo? = null
    private var gameDir: File? = null
    private var place = Place(Scene.HOME)
    private var startSec = 0L
    private val launcherOpenedSec = System.currentTimeMillis() / 1000
    private var released = true
    private var revision = 0
    private var tracker = GameLogTracker()
    private var profileIconFor: String? = null
    private var profileIconUrl: String? = null
    private var lastSent: PresenceSpec? = null
    // Player head and background state.
    private var headFor: String? = null
    private var headUrl: String? = null
    private var away = false
    private var launcherVisible = false
    private var gameProcessRunning = false

    private val _snapshot = MutableStateFlow<PresenceSpec?>(null)
    /** What is (or would be) shown in Discord right now; the Settings preview mirrors it. */
    val snapshot: StateFlow<PresenceSpec?> = _snapshot
    private val _delivery = MutableStateFlow("")
    /** "" = not sent yet, "ok" = accepted by the Discord app, otherwise the SDK's error text. */
    val delivery: StateFlow<String> = _delivery

    private fun enabled() = Services.settings.state.value.discordRpc

    // ------------------------------------------------------------------ launcher process
    fun launcherIdle(activity: Activity, profile: Profile?) {
        synchronized(this) {
            host = WeakReference(activity)
            launcherVisible = true
            scene = Scene.HOME; info = profile?.let(PresenceInfo::of); gameDir = profile?.let { it.gameDir(Services.dirs).toFile() }
            place = Place(Scene.HOME); released = false
        }
        refresh()
    }

    fun launching(activity: Activity, profile: Profile) {
        synchronized(this) {
            host = WeakReference(activity)
            gameProcessRunning = true
            scene = Scene.LAUNCHING; info = PresenceInfo.of(profile); gameDir = profile.gameDir(Services.dirs).toFile()
            place = Place(Scene.LAUNCHING); startSec = System.currentTimeMillis() / 1000; released = false
        }
        refresh()
    }

    /** The launcher went to the background: drop its Discord connection so the game process can take over. */
    fun releaseLauncher() {
        synchronized(this) {
            launcherVisible = false
            released = true
            lastSent = null
        }
        worker.execute { DiscordRpc.shutdown() }
    }

    /** Tracks whether a Minecraft / CS Engine process is active. */
    fun setGameProcessRunning(running: Boolean) {
        val action = synchronized(this) {
            if (gameProcessRunning == running) return
            gameProcessRunning = running
            when {
                running && !launcherVisible -> { released = true; lastSent = null; -1 }
                running -> 1
                launcherVisible -> { scene = Scene.HOME; place = Place(Scene.HOME); released = false; 1 }
                else -> 0
            }
        }
        when (action) {
            -1 -> worker.execute { DiscordRpc.shutdown() }
            1 -> refresh()
        }
    }

    // ------------------------------------------------------------------ game process
    fun gameStarted(activity: Activity, presence: PresenceInfo, workingDir: File) {
        synchronized(this) {
            host = WeakReference(activity)
            scene = Scene.LOADING; info = presence; gameDir = workingDir; place = Place.LOADING
            startSec = System.currentTimeMillis() / 1000; released = false; tracker = GameLogTracker(); away = false
        }
        main.postDelayed({ refresh() }, GAME_TAKEOVER_DELAY_MS)
    }

    /** The game went to the background (true) or came back (false). */
    fun setAway(value: Boolean) {
        val changed = synchronized(this) { if (away == value || scene == Scene.HOME || scene == Scene.LAUNCHING) false else { away = value; true } }
        if (changed) refresh()
    }

    /** One decoded game log line (any thread). */
    fun onLogLine(line: String) {
        val t = synchronized(this) { if (scene == Scene.HOME || scene == Scene.LAUNCHING) return; tracker }
        val next = t.onLine(line) ?: return
        synchronized(this) { place = next; scene = next.scene }
        refresh()
    }

    /**
     * CS Engine: there is no game log; the engine reports the scene itself (`nativeHostStatus`, polled by the engine
     * activity): `menu`, `singleplayer`, `hosting` or `multiplayer` with the world name or `host[:port]`.
     */
    fun onEngineScene(scene: String, world: String, host: String, port: Int) {
        val next = when (scene) {
            "menu" -> Place(Scene.MENU)
            "singleplayer" -> Place(Scene.SINGLEPLAYER, world)
            "hosting" -> Place(Scene.LAN_HOST, world)
            "multiplayer" -> Place(Scene.MULTIPLAYER, host = host, port = port)
            else -> return
        }
        synchronized(this) {
            if (this.scene == Scene.HOME || this.scene == Scene.LAUNCHING || place == next) return
            place = next; this.scene = next.scene
        }
        updatePing(next)
        refresh()
    }

    fun gameExiting() {
        synchronized(this) { released = true; lastSent = null }
        DiscordRpc.shutdown()
    }

    // ------------------------------------------------------------------ composition & publishing
    /** Recompose, update the preview and push to Discord (unless released or switched off). */
    fun refresh() {
        val rev = synchronized(this) { ++revision }
        worker.execute {
            val shouldDrop = synchronized(this) {
                if (scene == Scene.HOME && !launcherVisible) { released = true; lastSent = null; true } else false
            }
            if (shouldDrop) { DiscordRpc.shutdown(); return@execute }
            val spec = PresenceComposer.compose(input())
            _snapshot.value = spec
            publish(spec, rev)
            publishProfileIcon(rev)
            publishPlayerHead(rev)
        }
    }

    private fun input(): PresenceInput {
        val (sc, inf, dir, pl) = synchronized(this) { Quad(scene, info, gameDir, place) }
        val mods = if (inf?.loader == "csengine") dir?.let { File(it, "horizon-mods").listFiles { f -> f.name.endsWith(".hmod", ignoreCase = true) }?.size } ?: 0
            else dir?.let { File(it, "mods").listFiles { f -> f.name.endsWith(".jar", ignoreCase = true) }?.size } ?: 0
        val settings = Services.settings.state.value
        return synchronized(this) {
            val shownInfo = if (settings.discordShowPlayer) inf else inf?.copy(playerName = "", playerSkin = null)
            PresenceInput(
                scene = sc,
                info = shownInfo,
                mods = mods,
                place = pl,
                startEpochSec = if (sc == Scene.HOME) launcherOpenedSec else startSec,
                playerHeadUrl = headUrl.takeIf { settings.discordShowPlayer && inf?.playerSkin != null && headFor == inf.playerSkin },
                away = away,
            )
        }
    }

    private fun publish(spec: PresenceSpec, rev: Int) {
        val (stale, activity) = synchronized(this) { (released || rev != revision) to host.get() }
        if (stale) return
        if (!enabled()) { if (DiscordRpc.initialized) DiscordRpc.shutdown(); synchronized(this) { lastSent = null }; return }
        if (synchronized(this) { spec == lastSent && DiscordRpc.initialized }) return
        if (!DiscordRpc.discordInstalled(Services.app)) return
        if (!DiscordRpc.initialized && (activity == null || !DiscordRpc.initialize(activity))) { CsLog.i("Discord", "Discord SDK not ready; presence deferred"); return }
        if (DiscordRpc.update(spec)) synchronized(this) { lastSent = spec }
        main.postDelayed({ _delivery.value = DiscordRpc.lastResult() }, 1200)
    }

    private fun iconIdentity(i: PresenceInfo) = listOf(i.profileId, i.iconKey, i.iconImage, i.iconUrl, i.loader).joinToString("|")

    /** First time a profile is shown: publish its icon, then refresh so the real art appears. */
    private fun publishProfileIcon(rev: Int) {
        val inf = synchronized(this) {
            val i = info ?: return
            val id = iconIdentity(i)
            if (scene == Scene.HOME || id == profileIconFor || rev != revision || !enabled()) return
            profileIconFor = id; profileIconUrl = null
            i
        }
        val url = icons.profileIconUrl(inf) ?: return
        synchronized(this) { if (profileIconFor == iconIdentity(inf)) profileIconUrl = url }
        refresh()
    }

    /** Renders the player's skin face once per skin and publishes it, then refreshes so it becomes the small picture. */
    private fun publishPlayerHead(rev: Int) {
        val skin = synchronized(this) {
            val s = info?.playerSkin ?: return
            if (s == headFor || rev != revision || !enabled() || !Services.settings.state.value.discordShowPlayer) return
            if (scene == Scene.HOME || scene == Scene.LAUNCHING) return
            headFor = s; headUrl = null
            s
        }
        val url = runCatching { icons.playerHeadUrl(skin) }.onFailure { CsLog.w("Discord", "Player head unavailable: ${it.message}") }.getOrNull() ?: return
        synchronized(this) { if (headFor == skin) headUrl = url }
        refresh()
    }

    private data class Quad(val scene: Scene, val info: PresenceInfo?, val dir: File?, val place: Place)
}
