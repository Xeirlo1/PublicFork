package pro.cslauncher.core

import pro.cslauncher.core.presence.*
import pro.cslauncher.core.profile.LoaderSpec
import pro.cslauncher.core.profile.LoaderType
import pro.cslauncher.core.profile.Profile
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.util.Base64
import java.util.zip.GZIPOutputStream
import kotlin.test.*

class RichPresenceTest {
    private val fabric = PresenceInfo("Spunky Optimized", "1.21.11", "fabric")

    @Test fun arclightBrandIsPresentInEveryRpcScene() {
        for (scene in Scene.entries) {
            val spec = PresenceComposer.compose(PresenceInput(scene, null))
            assertEquals("Arclight Launcher", spec.name)
            assertTrue(spec.largeText == "Arclight Launcher", scene.name)
        }
    }

    @Test
    fun infoFromProfiles() {
        val p = PresenceInfo.of(Profile(name = "Spunky Optimized", versionId = "1.21.11", loader = LoaderSpec(LoaderType.FABRIC, "0.18.2"),
            iconUrl = "https://cdn.modrinth.com/data/22jj8tHD/icon.png"))
        assertEquals("fabric", p.loader); assertEquals("Fabric", p.loaderLabel)
        assertEquals("https://cdn.modrinth.com/data/22jj8tHD/icon.png", p.iconUrl)
        assertEquals("forge", PresenceInfo.of(Profile(name = "F", versionId = "1.20.1", loader = LoaderSpec(LoaderType.FORGE, "1.20.1-47.4.28"))).loader)
        assertEquals("NeoForge", PresenceInfo.of(Profile(name = "N", versionId = "1.21.1", loader = LoaderSpec(LoaderType.NEOFORGE, "21.1.1"))).loaderLabel)
        assertEquals("optifine", PresenceInfo.of(Profile(name = "O", versionId = "1.21.11", launchVersionId = "1.21.11-OptiFine_HD_U_J9")).loader)
        assertEquals("", PresenceInfo.of(Profile(name = "V", versionId = "26.3")).loader)
        assertNull(PresenceInfo.of(Profile(name = "V", versionId = "26.3", iconUrl = "http://insecure/x.png")).iconUrl)
        assertEquals("Minecraft", PresenceInfo.of(Profile(name = "  ", versionId = "26.3")).profileName)
    }

    @Test
    fun followsTheGameLog() {
        var now = 1_000_000L
        val t = GameLogTracker { now }
        assertEquals(Scene.LOADING, t.place.scene)
        assertNull(t.onLine("[Render thread/INFO]: Disconnected from server"))   // nothing to leave while loading
        assertEquals(Scene.MENU, t.onLine("[Render thread/INFO]: Sound engine started")?.scene)
        assertNull(t.onLine("[Render thread/INFO]: OpenAL initialized"))         // menu markers only lift LOADING

        assertEquals(Scene.SINGLEPLAYER, t.onLine("[Server thread/INFO]: Starting integrated minecraft server version 1.21.11")?.scene)
        assertEquals(Place(Scene.SINGLEPLAYER, world = "My World"), t.onLine("[Server thread/INFO]: Preparing level \"My World\""))
        assertEquals(Place(Scene.LAN_HOST, world = "My World"), t.onLine("[Server thread/INFO]: Started serving on 51234"))
        assertNull(t.onLine("[Server thread/INFO]: Starting integrated minecraft server version 1.21.11"))
        assertEquals(Scene.MENU, t.onLine("[Server thread/INFO]: Stopping server")?.scene)

        assertEquals(Place(Scene.MULTIPLAYER, host = "mc.hypixel.net", port = 25565), t.onLine("[Render thread/INFO]: Connecting to mc.hypixel.net, 25565"))
        now += 5_000
        assertNull(t.onLine("[Render thread/INFO]: Stopping worker threads"))    // logged while joining: ignored
        now += 91_000
        assertEquals(Scene.MENU, t.onLine("[Render thread/INFO]: Stopping worker threads")?.scene)

        t.onLine("[Render thread/INFO]: Connecting to play.example.net, 25570")
        assertEquals(Scene.MENU, t.onLine("x\n[Render thread/INFO]: Lost connection: Timed out\r\n")?.scene)   // several lines at once
    }

    @Test
    fun composesArclightPresenceWithoutServerDetailsOrButtons() {
        val home = PresenceComposer.compose(PresenceInput(Scene.HOME, fabric, startEpochSec = 10))
        assertEquals("Arclight Launcher", home.name)
        assertEquals("Launcher open", home.details)
        assertEquals("Browsing profiles", home.state)
        assertEquals(PresenceComposer.LOGO_URL, home.largeImage)
        assertNull(home.smallImage)
        assertEquals(PresenceComposer.DISPLAY_NAME, home.statusDisplayType)

        val launching = PresenceComposer.compose(PresenceInput(Scene.LAUNCHING, fabric, mods = 42))
        assertEquals("Launching Minecraft", launching.details)
        assertEquals("Minecraft 1.21.11 · Fabric · 42 mods", launching.state)

        val loading = PresenceComposer.compose(PresenceInput(Scene.LOADING, fabric))
        assertEquals("Playing Minecraft", loading.details)
        assertTrue(loading.state.startsWith("Starting · Minecraft 1.21.11"))

        val sp = PresenceComposer.compose(PresenceInput(Scene.SINGLEPLAYER, fabric, place = Place(Scene.SINGLEPLAYER, world = "Private World")))
        assertEquals("Playing Minecraft", sp.details)
        assertTrue(sp.state.startsWith("Singleplayer · Minecraft 1.21.11"))
        assertFalse(sp.state.contains("Private World"))

        val mp = PresenceComposer.compose(PresenceInput(Scene.MULTIPLAYER, fabric,
            place = Place(Scene.MULTIPLAYER, host = "secret.example.net", port = 25565),
            serverName = "Secret Server", serverIconUrl = "https://x/server.png",
            server = ServerPing.Status(online = 12, max = 100, versionName = null, protocol = null, motd = "Private MOTD", favicon = null)))
        assertEquals("Playing Minecraft", mp.details)
        assertTrue(mp.state.startsWith("Multiplayer · Minecraft 1.21.11"))
        assertFalse(mp.details.contains("Secret"))
        assertFalse(mp.state.contains("secret.example.net"))
        assertFalse(mp.largeText.contains("secret.example.net"))
        assertFalse(mp.largeText.contains("Secret"))
        assertNull(mp.partyId)
        assertEquals(emptyList(), mp.buttons)
        assertEquals(PresenceComposer.LOGO_URL, mp.largeImage)
        assertNull(mp.largeUrl)

        val lan = PresenceComposer.compose(PresenceInput(Scene.LAN_HOST, fabric, place = Place(Scene.LAN_HOST, world = "LAN World")))
        assertTrue(lan.state.startsWith("Multiplayer · LAN"))
        assertFalse(lan.state.contains("LAN World"))

        for (scene in Scene.entries) {
            val spec = PresenceComposer.compose(PresenceInput(scene, fabric, startEpochSec = 123))
            assertEquals("Arclight Launcher", spec.name)
            assertEquals(PresenceComposer.LOGO_URL, spec.largeImage)
            assertEquals(123L, spec.startEpochSec)
            assertTrue(spec.buttons.isEmpty())
        }
    }

    @Test
    fun linesFitTheMobileCard() {
        val long = PresenceInfo("A very very long instance name that keeps going", "1.21.11", "neoforge")
        val s = PresenceComposer.compose(PresenceInput(Scene.MENU, long))
        assertEquals("Playing Minecraft", s.details)
        assertTrue(s.state.length <= 120)
        assertTrue(PresenceComposer.compose(PresenceInput(Scene.HOME, long)).state.length <= 36)
    }

    @Test
    fun privateAddresses() {
        for (h in listOf("localhost", "127.0.0.1", "192.168.1.5", "10.0.0.2", "myserver", "box.local", "nas.lan", "[::1]", "2001:db8::1", ""))
            assertTrue(PresenceComposer.isPrivateAddress(h), h)
        for (h in listOf("mc.hypixel.net", "play.example.net.", "eu.minemen.club")) assertFalse(PresenceComposer.isPrivateAddress(h), h)
    }

    // ------------------------------------------------------------------ servers.dat
    private fun nbtServers(vararg servers: Triple<String, String, ByteArray?>, gzip: Boolean): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(if (gzip) GZIPOutputStream(bytes) else bytes).use { d ->
            d.writeByte(10); d.writeUTF("")
            d.writeByte(9); d.writeUTF("servers"); d.writeByte(10); d.writeInt(servers.size)
            for ((name, ip, icon) in servers) {
                d.writeByte(1); d.writeUTF("hidden"); d.writeByte(0)
                d.writeByte(8); d.writeUTF("name"); d.writeUTF(name)
                d.writeByte(8); d.writeUTF("ip"); d.writeUTF(ip)
                if (icon != null) { d.writeByte(8); d.writeUTF("icon"); d.writeUTF(Base64.getEncoder().encodeToString(icon)) }
                d.writeByte(11); d.writeUTF("ints"); d.writeInt(2); d.writeInt(1); d.writeInt(2)
                d.writeByte(0)
            }
            d.writeByte(0)
        }
        return bytes.toByteArray()
    }

    @Test
    fun readsSavedServers() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0, 0)
        val data = nbtServers(Triple("Hypixel", "mc.hypixel.net", png), Triple("SMP", "Play.Example.net:25570", null), gzip = false)
        val list = ServerList.parse(data)
        assertEquals(2, list.size)
        assertEquals("Hypixel", ServerList.find(list, "MC.hypixel.net", 25565)?.name)
        assertContentEquals(png, ServerList.find(list, "mc.hypixel.net", 25565)?.icon)
        assertEquals("SMP", ServerList.find(list, "play.example.net", 25570)?.name)
        assertNull(ServerList.find(list, "play.example.net", 25565))
        assertEquals(2, ServerList.parse(nbtServers(Triple("a", "a.b", null), Triple("c", "c.d", null), gzip = true)).size)

        val dir = Files.createTempDirectory("srv")
        Files.write(dir.resolve("servers.dat"), data)
        assertEquals("Hypixel", ServerList.find(dir, "mc.hypixel.net", 25565)?.name)
        assertNull(ServerList.find(dir.resolve("missing"), "mc.hypixel.net", 25565))
        Files.write(dir.resolve("servers.dat"), byteArrayOf(10, 0, 0, 9, 0))   // truncated: no crash
        assertTrue(ServerList.read(dir.resolve("servers.dat")).isEmpty())
        assertEquals("[::1]".let { ServerList.splitAddress("[::1]:25600") }, "::1" to 25600)
    }
}
