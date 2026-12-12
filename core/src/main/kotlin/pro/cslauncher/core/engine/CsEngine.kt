package pro.cslauncher.core.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.util.Locale

/**
 * CS Engine: the native Minecraft Java 26.3 client (Horizon, Rust, MIT) that CS Launcher Plus ships as
 * `libcs_engine.so`. The launcher never runs it through the JVM pipeline: it installs the engine's shared resources
 * once (the engine downloads them itself, ~500 MB), then starts it as a NativeActivity in its own process with a
 * `cs_launch` JSON request, and feeds it touch/keyboard/mouse input through `HorizonNative.nativeHost*`.
 *
 * This file holds the platform-independent parts: identifiers, the install-progress model, the launch request,
 * the status line, the GLFW → engine key names, and the CS Engine mod registry / profile files.
 */
object CsEngineSpec {
    /** [pro.cslauncher.core.profile.Profile.engine] value of a CS Engine profile (the same id CS Launcher Plus uses). */
    const val ENGINE_ID = "horizon"
    const val MINECRAFT_VERSION = "26.3"
    const val VERSION_ID = "horizon-$MINECRAFT_VERSION"
    const val DISPLAY_NAME = "Arclight Engine"
    const val ICON_KEY = "csengine"
    /** Android 9+: the engine library is built for API 28 and 64-bit ARM. */
    const val MIN_SDK = 28
    const val ABI = "arm64-v8a"

    const val RENDERER_VULKAN_COMPAT = "vulkan-compatibility"
    const val RENDERER_VULKAN = "vulkan"
    const val RENDERER_OPENGL = "opengl"
    val RENDERERS = listOf(RENDERER_VULKAN_COMPAT, RENDERER_VULKAN, RENDERER_OPENGL)
    val SCALE_STEPS = (25..100 step 5).toList()

    fun rendererLabel(id: String?): String = when (id) {
        RENDERER_VULKAN_COMPAT -> "Vulkan (compatibility)"
        RENDERER_VULKAN -> "Vulkan"
        RENDERER_OPENGL -> "OpenGL ES"
        else -> "Engine default"
    }
    fun rendererDetail(id: String?): String = when (id) {
        RENDERER_VULKAN_COMPAT -> "Safest Vulkan path; works on most phones"
        RENDERER_VULKAN -> "Full Vulkan features; fastest on recent GPUs"
        RENDERER_OPENGL -> "For devices whose Vulkan driver misbehaves"
        else -> "Let the engine choose (Vulkan compatibility)"
    }

    /** Folders the engine uses inside a profile's own game folder. */
    val GAME_HOME_DIRS = listOf("saves", "resourcepacks", "shaderpacks", "horizon-mods", "logs", "screenshots")
}

/** BUILD.json bundled next to the engine (assets/horizon/BUILD.json). */
data class CsEngineBuild(val name: String, val version: String, val minecraft: String, val commit: String, val run: String, val engineVersion: String) {
    val label: String get() = (engineVersion.ifEmpty { version }).let { productVersion -> if (commit.isEmpty()) productVersion else "$productVersion · ${commit.take(7)}" }

    companion object {
        fun parse(text: String): CsEngineBuild? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            CsEngineBuild(s("name").ifEmpty { CsEngineSpec.DISPLAY_NAME }, s("version"), s("minecraft").ifEmpty { CsEngineSpec.MINECRAFT_VERSION },
                s("commit"), s("run"), s("cs_engine_version"))
        }.getOrNull()
    }
}

/**
 * Progress of the shared engine install, written by the install service (`:horizon` process) and read by the
 * launcher. A running state that has not been refreshed for [STALE_AFTER_MS] means the service died (interrupted).
 */
@Serializable
data class CsEngineInstallState(
    val status: Int = IDLE,
    val stage: String = "",
    val done: Long = 0,
    val total: Long = 0,
    val error: String? = null,
    val updatedAt: Long = 0,
) {
    fun stale(now: Long = System.currentTimeMillis()) = status == RUNNING && now - updatedAt > STALE_AFTER_MS
    fun isRunning(now: Long = System.currentTimeMillis()) = status == RUNNING && !stale(now)
    fun isInterrupted(now: Long = System.currentTimeMillis()) = status == RUNNING && stale(now)
    val stageIndex: Int get() = stageIndex(stage)

    val stagePercent: Int get() = percent(done, total)

    /** One bar for the whole install: each engine stage owns a window of the overall percentage. */
    fun overallPercent(now: Long = System.currentTimeMillis()): Int {
        if (status == DONE) return 100
        if (status != RUNNING || stale(now)) return 0
        val i = stageIndex
        if (i < 0) return 0
        val (a, b) = WINDOWS[i]
        val inner = if (total > 0) stagePercent else 0
        return minOf(99, a + (b - a) * inner / 100)
    }

    val stageLabel: String get() = when (stageIndex) {
        STAGE_METADATA -> "Checking game files"
        STAGE_DOWNLOAD -> "Downloading game resources"
        STAGE_EXTRACT -> "Unpacking resources"
        STAGE_WORLD_DATA -> "Preparing world data"
        STAGE_CONTROLS -> "Downloading touch controls"
        STAGE_FINALIZE -> "Finishing"
        STAGE_VERIFY -> "Verifying installation"
        else -> stage.ifEmpty { "Preparing" }
    }

    val detailLabel: String get() {
        if (status != RUNNING || total <= 0) return ""
        return when (stageIndex) {
            STAGE_DOWNLOAD -> "${mb(done)} / ${mb(total)} MB"
            STAGE_EXTRACT, STAGE_CONTROLS -> "$done / $total files"
            else -> ""
        }
    }

    companion object {
        const val IDLE = 0; const val RUNNING = 1; const val DONE = 2; const val FAILED = 3; const val CANCELLED = 4
        const val STAGE_UNKNOWN = -1; const val STAGE_METADATA = 0; const val STAGE_DOWNLOAD = 1; const val STAGE_EXTRACT = 2
        const val STAGE_WORLD_DATA = 3; const val STAGE_CONTROLS = 4; const val STAGE_FINALIZE = 5; const val STAGE_VERIFY = 6
        const val STALE_AFTER_MS = 45_000L
        private val WINDOWS = arrayOf(0 to 2, 2 to 72, 72 to 90, 90 to 94, 94 to 97, 97 to 99, 99 to 100)

        /** The engine reports free-text stages; their first words identify the phase. */
        fun stageIndex(label: String?): Int {
            val l = label?.lowercase(Locale.ROOT) ?: return STAGE_UNKNOWN
            return when {
                l.startsWith("checking") -> STAGE_METADATA
                l.startsWith("downloading touch") -> STAGE_CONTROLS
                l.startsWith("downloading") -> STAGE_DOWNLOAD
                l.startsWith("unpacking") -> STAGE_EXTRACT
                l.startsWith("preparing") -> STAGE_WORLD_DATA
                l.startsWith("finishing") -> STAGE_FINALIZE
                l.startsWith("verifying") -> STAGE_VERIFY
                else -> STAGE_UNKNOWN
            }
        }
        fun percent(done: Long, total: Long): Int = if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 100).toInt()
        private fun mb(bytes: Long) = String.format(Locale.ROOT, "%.0f", bytes / 1048576.0)
    }
}

/** What a CS Engine profile shows: derived from the one shared engine install. */
enum class CsEngineProfileState(val label: String) {
    NOT_INSTALLED("Engine not installed"), DOWNLOADING("Downloading"), VERIFYING("Verifying"), PREPARING("Preparing"),
    READY("Ready"), FAILED("Setup failed");

    companion object {
        fun of(installed: Boolean, s: CsEngineInstallState, now: Long = System.currentTimeMillis()): CsEngineProfileState = when {
            installed -> READY
            s.isRunning(now) -> when (s.stageIndex) {
                CsEngineInstallState.STAGE_UNKNOWN, CsEngineInstallState.STAGE_METADATA, CsEngineInstallState.STAGE_DOWNLOAD -> DOWNLOADING
                CsEngineInstallState.STAGE_EXTRACT, CsEngineInstallState.STAGE_VERIFY -> VERIFYING
                else -> PREPARING
            }
            s.status == CsEngineInstallState.FAILED || s.isInterrupted(now) -> FAILED
            else -> NOT_INSTALLED
        }
    }
}

/** The account the engine plays with. */
sealed class CsEngineAccount {
    /** Microsoft account: written to a short-lived 0600 session file the engine reads and deletes. */
    data class Microsoft(val name: String, val uuid: String, val accessToken: String, val xuid: String?) : CsEngineAccount()
    data class Offline(val name: String) : CsEngineAccount()
}

/** The `cs_launch` request (intent extra) the engine parses at start. */
data class CsEngineLaunchRequest(
    val home: String,
    val cache: String,
    val gameHome: String,
    val resources: String,
    val engineData: String,
    val sessionFile: String? = null,
    val offlineName: String? = null,
    val server: String? = null,
    val renderer: String? = null,
    val renderScale: Int = 100,
    val skin: String = "",
    val skinModel: String = "classic",
    val cape: String = "",
    val extraArguments: List<String> = emptyList(),
) {
    fun toJson(): String = buildJsonObject {
        put("home", home); put("cache", cache); put("game_home", gameHome); put("resources", resources); put("engine_data", engineData)
        if (sessionFile != null) put("session_file", sessionFile) else if (!offlineName.isNullOrBlank()) put("offline_name", offlineName)
        server?.trim()?.takeIf { it.isNotEmpty() }?.let { put("server", it) }
        renderer?.takeIf { it in CsEngineSpec.RENDERERS }?.let { put("renderer", it) }
        putJsonArray("extra_arguments") { extraArguments.forEach { add(it) } }
        put("host_input", true)
        if (renderScale in 25..100) put("render_scale", renderScale)
        put("skin", skin); put("skin_model", if (skinModel == "slim") "slim" else "classic"); put("cape", cape)
    }.toString()

    companion object {
        /** Body of the Microsoft session file (`user_type` msa, undashed UUID). */
        fun sessionJson(a: CsEngineAccount.Microsoft): String = buildJsonObject {
            put("name", a.name); put("uuid", a.uuid.replace("-", "")); put("access_token", a.accessToken); put("user_type", "msa")
            a.xuid?.takeIf { it.isNotBlank() }?.let { put("xuid", it) }
        }.toString()
    }
}

/** `nativeHostStatus()`: `scene \t world \t server \t players` (scene: menu | singleplayer | hosting | multiplayer). */
data class CsEngineStatus(val scene: String, val world: String, val server: String, val players: Int?) {
    /** `host[:port]` of [server] (IPv6 in brackets kept intact). */
    val serverHost: String get() = split().first
    val serverPort: Int get() = split().second
    private fun split(): Pair<String, Int> {
        val colon = server.lastIndexOf(':')
        if (colon > 0 && colon < server.length - 1 && server.indexOf(']') < colon) {
            server.substring(colon + 1).toIntOrNull()?.let { return server.substring(0, colon) to it }
        }
        return server to 0
    }

    companion object {
        fun parse(line: String?): CsEngineStatus? {
            if (line.isNullOrEmpty()) return null
            val p = line.split('\t')
            return CsEngineStatus(p.getOrElse(0) { "" }, p.getOrElse(1) { "" }, p.getOrElse(2) { "" }, p.getOrNull(3)?.trim()?.toIntOrNull())
        }
    }
}

/** `nativeHostNotice()`: `title \n text` (a friends event inside the engine). */
data class CsEngineNotice(val title: String, val text: String) {
    companion object {
        fun parse(s: String?, defaultTitle: String = "CS Friends"): CsEngineNotice? {
            if (s.isNullOrEmpty()) return null
            val nl = s.indexOf('\n')
            return if (nl < 0) CsEngineNotice(defaultTitle, s) else CsEngineNotice(s.substring(0, nl), s.substring(nl + 1))
        }
    }
}

/** Bits of `nativeHostPoll()`. */
object CsEnginePoll {
    const val GRABBED = 1; const val KEYBOARD = 2; const val SKIN_DIALOG = 4; const val MIC_PERMISSION = 8; const val MIC_WANTED = 16
}

/** Host commands sent as keys (`nativeHostKey(token, down)`). */
object CsEngineCommands {
    const val HUD_EDIT = "cs:hud_edit"
    const val EXIT = "cs:exit"
    const val BLUR = "cs:blur"
}

/**
 * GLFW key codes (what CS Launcher X control layouts and the keyboard path use) to the engine's key names — the
 * names Minecraft itself writes to options.txt (`key.keyboard.*`).
 */
object CsEngineKeys {
    private val map: Map<Int, String> = HashMap<Int, String>(160).apply {
        for (i in 0 until 26) put(65 + i, "key.keyboard.${'a' + i}")
        for (i in 0..9) put(48 + i, "key.keyboard.$i")
        for (i in 0 until 25) put(290 + i, "key.keyboard.f${i + 1}")
        for (i in 0..9) put(320 + i, "key.keyboard.keypad.$i")
        put(32, "key.keyboard.space"); put(39, "key.keyboard.apostrophe"); put(44, "key.keyboard.comma"); put(45, "key.keyboard.minus")
        put(46, "key.keyboard.period"); put(47, "key.keyboard.slash"); put(59, "key.keyboard.semicolon"); put(61, "key.keyboard.equal")
        put(91, "key.keyboard.left.bracket"); put(92, "key.keyboard.backslash"); put(93, "key.keyboard.right.bracket"); put(96, "key.keyboard.grave.accent")
        put(256, "key.keyboard.escape"); put(257, "key.keyboard.enter"); put(258, "key.keyboard.tab"); put(259, "key.keyboard.backspace")
        put(260, "key.keyboard.insert"); put(261, "key.keyboard.delete"); put(262, "key.keyboard.right"); put(263, "key.keyboard.left")
        put(264, "key.keyboard.down"); put(265, "key.keyboard.up"); put(266, "key.keyboard.page.up"); put(267, "key.keyboard.page.down")
        put(268, "key.keyboard.home"); put(269, "key.keyboard.end"); put(280, "key.keyboard.caps.lock"); put(281, "key.keyboard.scroll.lock")
        put(282, "key.keyboard.num.lock"); put(283, "key.keyboard.print.screen"); put(284, "key.keyboard.pause")
        put(330, "key.keyboard.keypad.decimal"); put(331, "key.keyboard.keypad.divide"); put(332, "key.keyboard.keypad.multiply")
        put(333, "key.keyboard.keypad.subtract"); put(334, "key.keyboard.keypad.add"); put(335, "key.keyboard.keypad.enter"); put(336, "key.keyboard.keypad.equal")
        put(340, "key.keyboard.left.shift"); put(341, "key.keyboard.left.control"); put(342, "key.keyboard.left.alt"); put(343, "key.keyboard.left.win")
        put(344, "key.keyboard.right.shift"); put(345, "key.keyboard.right.control"); put(346, "key.keyboard.right.alt"); put(347, "key.keyboard.right.win")
        put(348, "key.keyboard.menu")
    }
    fun token(glfwKey: Int): String? = map[glfwKey]
    private val reverse: Map<String, Int> by lazy { map.entries.associate { (key, name) -> name to key } }
    fun glfwKey(token: String): Int? = reverse[token]
}

// ------------------------------------------------------------------------------------------------ mods & packs

/** One entry of the CS Engine registry (https://horizon-rust.github.io/horizon-mods/index.json). */
data class CsEngineModEntry(
    val id: String, val name: String, val summary: String, val authors: String, val version: String, val icon: String?,
    val kind: Kind, val fileName: String?, val fileUrl: String?, val fileSha256: String?,
    /** false: a built-in mod this engine build could not compile, or a download without a file. */
    val available: Boolean, val unavailableReason: String?,
) {
    enum class Kind { NATIVE, HMOD, RESOURCE_PACK }
}

object CsEngineRegistry {
    const val INDEX_URL = "https://horizon-rust.github.io/horizon-mods/index.json"

    /** Native mods compiled into this engine build (assets/horizon/cs-native-mods.json): ids built, and skipped ids with the reason. */
    data class BuiltList(val built: Set<String>, val skipped: Map<String, String>)

    fun parseBuiltList(text: String?): BuiltList {
        if (text.isNullOrBlank()) return BuiltList(emptySet(), emptyMap())
        return runCatching {
            val root = Json.parseToJsonElement(text)
            val built = mutableSetOf<String>(); val skipped = mutableMapOf<String, String>()
            val arr: JsonArray? = when (root) {
                is JsonObject -> {
                    (root["skipped"] as? JsonArray)?.forEach { e -> (e as? JsonObject)?.let { o -> o.str("id")?.let { skipped[it] = o.str("reason").orEmpty() } } }
                    root["built"] as? JsonArray
                }
                is JsonArray -> root   // older engines: a bare list
                else -> null
            }
            arr?.forEach { e -> (e as? JsonObject)?.str("id")?.let(built::add) }
            BuiltList(built, skipped)
        }.getOrDefault(BuiltList(emptySet(), emptyMap()))
    }

    fun parseIndex(text: String, builtList: BuiltList): List<CsEngineModEntry> {
        val root = Json.parseToJsonElement(text).jsonObject
        val revoked = (root["revoked"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("id") }?.toSet().orEmpty()
        val projects = root["projects"] as? JsonArray ?: error("index.json has no projects")
        val out = LinkedHashMap<String, CsEngineModEntry>()
        for (pe in projects) {
            val p = pe as? JsonObject ?: continue
            val id = p.str("id").orEmpty()
            if (id.isEmpty() || id in revoked) continue
            val v = (p["versions"] as? JsonArray)?.firstOrNull() as? JsonObject ?: continue
            val file = v["file"] as? JsonObject
            val kind = when (p.str("kind")) { "native-mod" -> CsEngineModEntry.Kind.NATIVE; "resourcepack" -> CsEngineModEntry.Kind.RESOURCE_PACK; else -> CsEngineModEntry.Kind.HMOD }
            val url = file?.str("url")?.takeIf { it.startsWith("https://") }
            val available = if (kind == CsEngineModEntry.Kind.NATIVE) id in builtList.built else url != null
            out[id] = CsEngineModEntry(id, p.str("name") ?: id, p.str("summary").orEmpty(),
                (p["authors"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.joinToString(", ").orEmpty(),
                v.str("version").orEmpty(), p.str("icon")?.takeIf { it.startsWith("https://") }, kind,
                file?.str("name")?.let(::safeFileName), url, file?.str("sha256")?.lowercase(Locale.ROOT),
                available, if (kind == CsEngineModEntry.Kind.NATIVE && !available) builtList.skipped[id] else null)
        }
        return out.values.toList()
    }

    /** Registry file names go into the profile folder: no paths, no hidden files. */
    fun safeFileName(name: String): String? {
        val n = name.substringAfterLast('/').substringAfterLast('\\').trim()
        if (n.isEmpty() || n.startsWith(".") || n.length > 120) return null
        return n
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/** `horizon-mods.txt` in the profile folder: `mod.<id>:true|false`, one per line, order kept (the in-game Mods screen uses it too). */
object CsEngineModsFile {
    const val NAME = "horizon-mods.txt"
    fun parse(text: String): LinkedHashMap<String, Boolean> {
        val m = LinkedHashMap<String, Boolean>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (!line.startsWith("mod.")) continue
            val c = line.lastIndexOf(':')
            if (c <= 4) continue
            m[line.substring(4, c)] = line.substring(c + 1).trim() == "true"
        }
        return m
    }
    fun render(m: Map<String, Boolean>): String = m.entries.joinToString("") { "mod.${it.key}:${if (it.value) "true" else "false"}\n" }
}

/** `resourcePacks:[...]` in options.txt: add or drop `file/<name>`. */
object CsEngineOptions {
    fun editPacks(options: String, fileName: String, on: Boolean): String {
        val key = "file/$fileName"
        val lines = if (options.isEmpty()) mutableListOf() else options.split("\n").toMutableList()
        val idx = lines.indexOfFirst { it.startsWith("resourcePacks:") }
        val current = if (idx >= 0) parseList(lines[idx].removePrefix("resourcePacks:")) else mutableListOf("vanilla")
        current.remove(key)
        if (on) current.add(key)
        val line = "resourcePacks:" + JsonArray(current.map { JsonPrimitive(it) }).toString()
        if (idx >= 0) lines[idx] = line
        else if (on) { if (lines.isNotEmpty() && lines.last().isEmpty()) lines.add(lines.size - 1, line) else lines.add(line) }
        var out = lines.joinToString("\n")
        if (options.isEmpty() && out.isNotEmpty()) out += "\n"
        return out
    }
    private fun parseList(s: String): MutableList<String> = runCatching {
        (Json.parseToJsonElement(s.trim()) as JsonArray).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toMutableList()
    }.getOrDefault(mutableListOf("vanilla"))
}
