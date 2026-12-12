package pro.cslauncher.core.presence

import kotlinx.serialization.Serializable
import pro.cslauncher.core.profile.LoaderType
import pro.cslauncher.core.profile.Profile

/**
 * Discord Rich Presence content, independent of how it is published.
 *
 * The launcher process shows [Scene.HOME] and [Scene.LAUNCHING]; the game process takes over with [Scene.LOADING] and
 * follows the game log with [GameLogTracker]. [PresenceComposer] turns the current state into the exact
 * [PresenceSpec] sent to Discord.
 */
@Serializable
data class PresenceInfo(
    val profileName: String,
    val minecraftVersion: String,
    /** "", "fabric", "quilt", "forge", "neoforge", "optifine" or "csengine" (a CS Engine profile). */
    val loader: String = "",
    /** Public https picture of the instance (a modpack's Modrinth icon). */
    val iconUrl: String? = null,
    /** Raw icon choice of the profile and its own picture file, for rendering the icon exactly as the launcher does. */
    val iconKey: String = "grass",
    val iconImage: String? = null,
    val profileId: String = "",
    /** In-game name of the account that plays (empty when unknown or hidden). */
    val playerName: String = "",
    /** Where the player's skin comes from: an https URL or an absolute file path (offline skins). */
    val playerSkin: String? = null,
) {
    val loaderLabel: String get() = loaderLabel(loader)

    companion object {
        fun of(p: Profile): PresenceInfo {
            val name0 = p.name.trim().ifEmpty { "Minecraft" }
            if (p.isCsEngine) return PresenceInfo(name0, pro.cslauncher.core.engine.CsEngineSpec.MINECRAFT_VERSION, pro.cslauncher.core.engine.CsEngineSpec.ICON_KEY,
                p.iconUrl?.takeIf { it.startsWith("https://") }, p.iconKey, p.iconImage, p.id)
            val optiFine = p.launchVersionId?.contains("-OptiFine_") == true
            val loader = when {
                optiFine -> "optifine"
                p.loader == null || p.loader.type == LoaderType.VANILLA -> ""
                else -> p.loader.type.name.lowercase()
            }
            val name = p.name.trim().ifEmpty { "Minecraft" }
            return PresenceInfo(name, p.versionId, loader, p.iconUrl?.takeIf { it.startsWith("https://") }, p.iconKey, p.iconImage, p.id)
        }

        fun loaderLabel(key: String): String = when (key) {
            "" -> ""
            "neoforge" -> "NeoForge"
            "optifine" -> "OptiFine"
            "csengine" -> "CS Engine"
            else -> key.replaceFirstChar(Char::uppercase)
        }
    }
}

enum class Scene { HOME, LAUNCHING, LOADING, MENU, SINGLEPLAYER, LAN_HOST, MULTIPLAYER }

/** Where the player is inside the game. [host]/[port] are set for [Scene.MULTIPLAYER]; [world] for singleplayer/LAN. */
data class Place(val scene: Scene, val world: String = "", val host: String = "", val port: Int = 0) {
    companion object { val LOADING = Place(Scene.LOADING) }
}

/**
 * Follows Minecraft's client log (any version since 1.13, any loader) to know whether the player is loading, in the
 * menus, in a singleplayer world, hosting a LAN world or on a server.
 *
 * "Stopping worker threads" is printed when the chunk renderer is torn down. That happens on leaving a world, but also
 * while joining a server, on server resource-pack reloads and on graphics changes. It only counts as "left the world"
 * when the last world switch was more than [WORKERS_GRACE_MS] ago; otherwise multiplayer presence would vanish right
 * after joining.
 */
class GameLogTracker(private val clock: () -> Long = System::currentTimeMillis) {
    @Volatile var place: Place = Place.LOADING; private set
    private var lastSwitchAt = 0L

    /** Feeds one log line (several lines separated by newlines are fine); returns the new place when it changed. */
    @Synchronized
    fun onLine(text: String): Place? {
        var changed: Place? = null
        for (raw in text.split('\n')) {
            val line = raw.trimEnd('\r').take(600)
            if (line.isNotEmpty()) handle(line)?.let { changed = it }
        }
        return changed
    }

    private fun handle(line: String): Place? {
        val cur = place
        val next: Place = CONNECTING.find(line)?.let { m ->
            Place(Scene.MULTIPLAYER, host = m.groupValues[1], port = m.groupValues[2].toIntOrNull() ?: 25565)
        } ?: PREPARING_LEVEL.find(line)?.let { m ->
            Place(Scene.SINGLEPLAYER, world = m.groupValues[1])
        } ?: when {
            LAN.containsMatchIn(line) -> if (cur.scene == Scene.LAN_HOST) return null else Place(Scene.LAN_HOST, world = cur.world)
            INTEGRATED.containsMatchIn(line) -> if (cur.scene == Scene.SINGLEPLAYER || cur.scene == Scene.LAN_HOST) return null else Place(Scene.SINGLEPLAYER)
            LEAVE_WORLD.containsMatchIn(line) -> if (cur.scene == Scene.LOADING || cur.scene == Scene.MENU) return null else Place(Scene.MENU)
            WORKERS_STOPPED.containsMatchIn(line) -> {
                if (cur.scene != Scene.MULTIPLAYER && cur.scene != Scene.SINGLEPLAYER && cur.scene != Scene.LAN_HOST) return null
                if (clock() - lastSwitchAt < WORKERS_GRACE_MS) return null
                Place(Scene.MENU)
            }
            MENU_READY.containsMatchIn(line) -> if (cur.scene != Scene.LOADING) return null else Place(Scene.MENU)
            else -> return null
        }
        if (next.scene != Scene.MENU) lastSwitchAt = clock()
        if (next == cur) return null
        place = next
        return next
    }

    companion object {
        const val WORKERS_GRACE_MS = 90_000L
        private val CONNECTING = Regex("""Connecting to ([^,\s]+), (\d{1,5})""")
        private val PREPARING_LEVEL = Regex("""Preparing level "(.+?)"""")
        private val LAN = Regex("""(?:Started serving on|Local game hosted on port|Published LAN server on port)\s+\d{2,5}""")
        private val MENU_READY = Regex("""Sound engine started|OpenAL initialized|Created: \d+x\d+(?:x\d+)? [a-z_:/]*atlas""")
        private val LEAVE_WORLD = Regex("""Stopping singleplayer server|Stopping server$|Disconnected from server|Lost connection|Connection reset|Internal Exception|Timed out|Server closed|Disconnected:""")
        private val WORKERS_STOPPED = Regex("""Stopping worker threads""")
        private val INTEGRATED = Regex("""Starting integrated minecraft server version""")
    }
}

data class PresenceButton(val label: String, val url: String)

/** Exactly what is sent to Discord. Images are public https URLs. */
data class PresenceSpec(
    val name: String,
    val details: String,
    val state: String,
    val largeImage: String,
    val largeText: String,
    val smallImage: String?,
    val smallText: String?,
    val startEpochSec: Long,
    /** What friends see after "Playing": [PresenceComposer.DISPLAY_NAME] or [PresenceComposer.DISPLAY_DETAILS]. */
    val statusDisplayType: Int,
    val largeUrl: String?,
    val buttons: List<PresenceButton>,
    /** Discord party: shows "(current of max)" after the state. Null id = no party. */
    val partyId: String? = null,
    val partySize: Int = 0,
    val partyMax: Int = 0,
    /** Discord_ActivityTypes: 0 = Playing, 2 = Listening. */
    val activityType: Int = PresenceComposer.ACTIVITY_PLAYING,
    val endEpochSec: Long = 0,
)

/** Everything the composer needs; all of it is cheap to gather. */
data class PresenceInput(
    val scene: Scene,
    val info: PresenceInfo?,
    val mods: Int = 0,
    val place: Place = Place(scene),
    /** Name the player gave the server in the multiplayer list (servers.dat), if saved. */
    val serverName: String? = null,
    /** Published https URL of the saved server's icon, once uploaded. */
    val serverIconUrl: String? = null,
    /** Published https URL of the profile icon as the launcher draws it, once uploaded. */
    val profileIconUrl: String? = null,
    val startEpochSec: Long = 0,
    /** Live status of the server from a Server List Ping (player count, MOTD, version). */
    val server: ServerPing.Status? = null,
    /** Published https URL of the player's head, once rendered and uploaded. */
    val playerHeadUrl: String? = null,
    /** The game is open but in the background (the player switched apps). */
    val away: Boolean = false,
    /** Settings → Discord → show the server address of public servers. */
    val showServerAddress: Boolean = true,
)

object PresenceComposer {
    const val APP_NAME = "Arclight Launcher"
    // Public launcher logo; Discord requires a public HTTPS image URL for external rich-presence assets.
    const val LOGO_URL = "https://raw.githubusercontent.com/Xeirlo1/PublicFork/main/app/src/main/res/drawable-nodpi/arclight_logo.png"

    const val ACTIVITY_PLAYING = 0
    const val DISPLAY_NAME = 0
    const val DISPLAY_DETAILS = 2

    fun loaderIconUrl(loader: String): String =
        LOGO_URL

    fun fit(text: String, max: Int = 32): String {
        val t = text.trim()
        return if (t.length <= max) t else t.take(max - 1).trim() + "…"
    }

    private fun clamp(text: String): String = if (text.length <= 120) text else text.take(119) + "…"

    fun isPrivateAddress(host: String): Boolean {
        val h = host.trim().lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')
        if (h.isEmpty() || h == "localhost" || h.startsWith("127.") || h == "0.0.0.0") return true
        if (h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || h.endsWith(".internal")) return true
        if (!h.contains('.') && !h.contains(':')) return true
        if (Regex("""\\d{1,3}(\\.\\d{1,3}){3}""").matches(h)) return true
        return h.contains(':')
    }

    fun compose(input: PresenceInput): PresenceSpec {
        val info = input.info
        val version = info?.minecraftVersion?.takeIf { it.isNotBlank() } ?: ""
        val loader = PresenceInfo.loaderLabel(info?.loader.orEmpty())
        val versionLabel = buildList {
            if (version.isNotEmpty()) add("Minecraft $version")
            if (loader.isNotEmpty()) add(loader)
            if (input.mods > 0 && info?.loader.orEmpty().isNotEmpty() && info?.loader != "optifine") {
                add("${input.mods} ${if (input.mods == 1) "mod" else "mods"}")
            }
        }.joinToString(" · ").ifEmpty { "Minecraft" }

        val details: String
        val state: String
        val start = input.startEpochSec
        when (input.scene) {
            Scene.HOME -> {
                details = "Launcher open"
                state = "Browsing profiles"
            }
            Scene.LAUNCHING -> {
                details = "Launching Minecraft"
                state = versionLabel
            }
            Scene.LOADING -> {
                details = "Playing Minecraft"
                state = "Starting · $versionLabel"
            }
            Scene.MENU -> {
                details = "Playing Minecraft"
                state = "Main menu · $versionLabel"
            }
            Scene.SINGLEPLAYER -> {
                details = "Playing Minecraft"
                state = "Singleplayer · $versionLabel"
            }
            Scene.LAN_HOST -> {
                details = "Playing Minecraft"
                state = "Multiplayer · LAN · $versionLabel"
            }
            Scene.MULTIPLAYER -> {
                details = "Playing Minecraft"
                state = "Multiplayer · $versionLabel"
            }
        }
        val finalState = if (input.away && input.scene !in setOf(Scene.HOME, Scene.LAUNCHING)) "Away · $state" else state
        val smallText = if (loader.isNotEmpty()) loader else "Minecraft"
        return PresenceSpec(
            name = APP_NAME,
            details = clamp(details),
            state = clamp(finalState),
            largeImage = LOGO_URL,
            largeText = APP_NAME,
            smallImage = null,
            smallText = smallText,
            startEpochSec = start,
            statusDisplayType = if (input.scene == Scene.HOME) DISPLAY_NAME else DISPLAY_DETAILS,
            largeUrl = null,
            buttons = emptyList(),
            partyId = null,
            partySize = 0,
            partyMax = 0,
            activityType = ACTIVITY_PLAYING,
        )
    }
}
