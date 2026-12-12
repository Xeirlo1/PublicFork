package pro.cslauncher.app.engine

import android.content.Context
import android.os.Build
import pro.cslauncher.core.engine.CsEngineInstallation
import pro.cslauncher.core.engine.CsEngineBuild
import pro.cslauncher.core.engine.CsEngineInstallState
import pro.cslauncher.core.engine.CsEngineProfileState
import pro.cslauncher.core.engine.CsEngineSpec
import pro.cslauncher.core.util.CsJson
import pro.cslauncher.core.util.FsUtil
import java.io.File
import java.io.IOException

/**
 * The Arclight Engine on this device: where it lives, whether this build bundles it, and whether its shared resources are
 * installed. Used by the launcher process and the engine process (`:horizon`); all state is in files so both agree.
 *
 * Layout (internal storage, like CS Launcher Plus):
 *  * `<dataDir>/horizon/` engine home: `engine-data.zip` (staged from the APK), `cs-ready.json` marker, `sessions/`,
 *    and the shared resources in `.local/horizon-client/26.3/` (~500 MB, downloaded by the engine itself).
 *  * `<cacheDir>/horizon/` engine cache.
 *  * `<filesDir>/cs-engine-install.json` install progress (written by [CsEngineInstallService]).
 * Each Arclight Engine profile plays in its own instance folder (worlds, packs, `horizon-mods/`).
 */
object CsEngine {
    private const val ASSET_DIR = "horizon"
    const val ASSET_BUILD = "$ASSET_DIR/BUILD.json"
    const val ASSET_ENGINE_DATA = "$ASSET_DIR/engine-data.zip"
    const val ASSET_NATIVE_MODS = "$ASSET_DIR/cs-native-mods.json"
    const val ASSET_LICENSE = "$ASSET_DIR/LICENSE.txt"
    const val ASSET_NOTICES = "$ASSET_DIR/THIRD_PARTY_NOTICES.md"
    /** Engine exit report and Android error file the engine writes into its home. */
    const val EXIT_FILE = "cs-exit.json"
    const val ERROR_FILE = "android-error.txt"
    const val INPUT_DIAGNOSTICS = "cs-input-diagnostics.json"

    /** This build carries the engine (assets/horizon/BUILD.json was fetched at build time). */
    fun isBundled(ctx: Context): Boolean = hasAsset(ctx, ASSET_BUILD)

    /** Android 9+ on 64-bit ARM, and bundled. */
    fun isSupported(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= CsEngineSpec.MIN_SDK && Build.SUPPORTED_64_BIT_ABIS.contains(CsEngineSpec.ABI) && isBundled(ctx)

    /** Why the Arclight Engine cannot be used here (null = it can). */
    fun unsupportedReason(ctx: Context): String? = when {
        !isBundled(ctx) -> "This build of Arclight Launcher was made without the Arclight Engine."
        Build.VERSION.SDK_INT < CsEngineSpec.MIN_SDK -> "The Arclight Engine needs Android 9 or newer."
        !Build.SUPPORTED_64_BIT_ABIS.contains(CsEngineSpec.ABI) -> "The Arclight Engine needs a 64-bit ARM (arm64-v8a) device."
        else -> null
    }

    fun home(ctx: Context): File = File(ctx.dataDir, "horizon")
    fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "horizon")
    fun sessionsDir(ctx: Context): File = File(home(ctx), "sessions")
    fun resourcesDir(ctx: Context): File = File(home(ctx), ".local/horizon-client/${CsEngineSpec.MINECRAFT_VERSION}")
    fun engineDataFile(ctx: Context): File = File(home(ctx), "engine-data.zip")
    fun readyMarker(ctx: Context): File = File(home(ctx), "cs-ready.json")
    private fun stateFile(ctx: Context): File = File(ctx.filesDir, "cs-engine-install.json")

    /** Rust's three indexes are required; a leftover Starling resources/ index is not enough. */
    fun resourcesLookComplete(ctx: Context): Boolean = CsEngineInstallation.resourcesLookComplete(home(ctx).toPath())

    fun isInstalled(ctx: Context): Boolean = isSupported(ctx) && resourcesLookComplete(ctx) &&
        CsEngineInstallation.markerMatches(runCatching { readyMarker(ctx).readText() }.getOrNull(), build(ctx)?.commit)

    fun profileState(ctx: Context): CsEngineProfileState = CsEngineProfileState.of(isInstalled(ctx), installState(ctx))

    fun build(ctx: Context): CsEngineBuild? = readAsset(ctx, ASSET_BUILD)?.let(CsEngineBuild::parse)
    fun label(ctx: Context): String = build(ctx)?.label.orEmpty()

    /** Size of the resources folder in bytes (walks ~15k files: call off the main thread). */
    fun resourcesSize(ctx: Context): Long = resourcesDir(ctx).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    // ------------------------------------------------------------------ install state (cross-process file)
    fun installState(ctx: Context): CsEngineInstallState = runCatching {
        CsJson.decodeFromString(CsEngineInstallState.serializer(), stateFile(ctx).readText())
    }.getOrDefault(CsEngineInstallState())

    @Synchronized internal fun writeState(ctx: Context, s: CsEngineInstallState) {
        runCatching { FsUtil.writeAtomic(stateFile(ctx).toPath(), CsJson.encodeToString(CsEngineInstallState.serializer(), s)) }
    }
    internal fun setState(ctx: Context, status: Int, stage: String, done: Long = 0, total: Long = 0, error: String? = null) =
        writeState(ctx, CsEngineInstallState(status, stage, done, total, error, System.currentTimeMillis()))
    /** Heartbeat while running, so a dead service shows as interrupted after 45 s. */
    internal fun touchState(ctx: Context) {
        val s = installState(ctx)
        if (s.status == CsEngineInstallState.RUNNING) writeState(ctx, s.copy(updatedAt = System.currentTimeMillis()))
    }
    fun clearState(ctx: Context) { stateFile(ctx).delete() }

    // ------------------------------------------------------------------ files the engine needs
    internal fun writeReadyMarker(ctx: Context) {
        val json = """{"distribution":"${CsEngineInstallation.DISTRIBUTION}","commit":"${build(ctx)?.commit.orEmpty()}","minecraft":"${CsEngineSpec.MINECRAFT_VERSION}","engine":"${label(ctx).replace("\"", "")}","time":${System.currentTimeMillis()}}"""
        FsUtil.writeAtomic(readyMarker(ctx).toPath(), json)
    }
    internal fun clearReadyMarker(ctx: Context) { readyMarker(ctx).delete() }

    /** Copies engine-data.zip out of the APK when it is missing or the bundled engine build changed. */
    @Throws(IOException::class)
    fun stageEngineData(ctx: Context): File {
        val home = home(ctx)
        if (!home.isDirectory && !home.mkdirs()) throw IOException("Cannot create $home")
        val target = engineDataFile(ctx)
        val stamp = File(home, "cs-engine-build.json")
        val build = readAsset(ctx, ASSET_BUILD)
        if (target.isFile && build != null && stamp.isFile && stamp.readText() == build) return target
        clearReadyMarker(ctx) // A changed distribution/build must be verified by nativeInstall/nativeReady again.
        val partial = File(home, "engine-data.partial")
        ctx.assets.open(ASSET_ENGINE_DATA).use { input -> partial.outputStream().use { input.copyTo(it, 64 * 1024) } }
        if (target.exists() && !target.delete()) throw IOException("Cannot replace $target")
        if (!partial.renameTo(target)) throw IOException("Cannot move $partial")
        if (build != null) stamp.writeText(build)
        return target
    }

    /** Removes the shared resources (profiles, worlds and mods are in the profile folders and stay). */
    fun uninstallResources(ctx: Context) {
        clearReadyMarker(ctx)
        val home = home(ctx)
        File(home, ".local").takeIf { it.isDirectory }?.let { FsUtil.deleteTreeWithin(home.toPath(), it.toPath()) }
        cacheDir(ctx).takeIf { it.isDirectory }?.deleteRecursively()
        clearState(ctx)
    }

    fun readAsset(ctx: Context, name: String): String? = runCatching { ctx.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    private fun hasAsset(ctx: Context, name: String): Boolean = runCatching { ctx.assets.open(name).use { true } }.getOrDefault(false)
}
