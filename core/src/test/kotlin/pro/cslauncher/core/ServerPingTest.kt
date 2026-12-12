package pro.cslauncher.core

import kotlin.test.*
import pro.cslauncher.core.presence.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.Base64
import kotlin.concurrent.thread

class ServerPingTest {
    @Test fun varIntRoundTrip() {
        for (v in listOf(0, 1, 127, 128, 255, 25565, 2097151, Int.MAX_VALUE, -1)) {
            val out = ByteArrayOutputStream(); ServerPing.writeVarInt(out, v)
            assertEquals(v, ServerPing.readVarInt(ByteArrayInputStream(out.toByteArray())))
        }
        val out = ByteArrayOutputStream(); ServerPing.writeVarInt(out, -1); assertEquals(5, out.size())
    }

    @Test fun parsesStatusJson() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 1, 2)
        val json = """{"version":{"name":"Paper 1.21.4","protocol":769},"players":{"max":100,"online":37},
            "description":{"text":"","extra":[{"text":"§aBest ","bold":true},{"text":"Server\n  "},"§lEver"]},
            "favicon":"data:image/png;base64,${Base64.getEncoder().encodeToString(png)}"}"""
        val s = ServerPing.parse(json)
        assertEquals(37, s.online); assertEquals(100, s.max); assertEquals("Paper 1.21.4", s.versionName); assertEquals(769, s.protocol)
        assertEquals("Best Server · Ever", s.motd)
        assertContentEquals(png, s.favicon)
        val legacy = ServerPing.parse("""{"description":"§6Old §fstyle","players":{"max":20,"online":0}}""")
        assertEquals("Old style", legacy.motd); assertNull(legacy.favicon); assertEquals(0, legacy.online)
    }

    @Test fun rejectsExcessiveOrMalformedFavicon() {
        val huge = "A".repeat(200000)
        assertNull(ServerPing.parse("""{"favicon":"data:image/png;base64,$huge"}""").favicon)
        assertNull(ServerPing.parse("""{"favicon":"data:image/jpeg;base64,AAAA"}""").favicon)
        assertNull(ServerPing.parse("""{"favicon":"data:image/png;base64,!!"}""").favicon)
    }

    @Test fun srvAnswer() {
        val dns = """{"Status":0,"Answer":[{"name":"_minecraft._tcp.example.net.","type":33,"TTL":300,"data":"10 5 25570 mc2.example.net."},
            {"name":"_minecraft._tcp.example.net.","type":33,"TTL":300,"data":"0 5 25566 mc.example.net."}]}"""
        assertEquals(ServerPing.Target("mc.example.net", 25566), ServerPing.parseSrvAnswer(dns))
        assertNull(ServerPing.parseSrvAnswer("""{"Status":3}"""))
        assertNull(ServerPing.parseSrvAnswer("not json"))
    }

    @Test fun pingsALocalServer() {
        val server = ServerSocket(0)
        val seenHost = arrayOfNulls<String>(1)
        val t = thread {
            server.accept().use { c ->
                val input = c.getInputStream()
                // handshake
                val len = ServerPing.readVarInt(input); val hs = ByteArray(len); java.io.DataInputStream(input).readFully(hs)
                val b = ByteArrayInputStream(hs)
                assertEquals(0, ServerPing.readVarInt(b)); assertEquals(-1, ServerPing.readVarInt(b))
                val hl = ServerPing.readVarInt(b); seenHost[0] = String(b.readNBytes(hl)); b.read(); b.read()
                assertEquals(1, ServerPing.readVarInt(b))
                // status request
                assertEquals(1, ServerPing.readVarInt(input)); assertEquals(0, ServerPing.readVarInt(input))
                val json = """{"version":{"name":"1.21.4","protocol":769},"players":{"max":50,"online":12},"description":"Hello"}""".toByteArray()
                val body = ByteArrayOutputStream().also { ServerPing.writeVarInt(it, 0); ServerPing.writeVarInt(it, json.size); it.write(json) }.toByteArray()
                val out = c.getOutputStream(); ServerPing.writeVarInt(out, body.size); out.write(body); out.flush()
            }
        }
        val s = ServerPing.ping("play.example.net", 25565, "127.0.0.1", server.localPort, 3000)
        t.join(3000); server.close()
        assertEquals("play.example.net", seenHost[0])
        assertEquals(12, s.online); assertEquals(50, s.max); assertEquals("Hello", s.motd)
    }

    @Test fun presenceOmitsServerAndPartyDetails() {
        val info = PresenceInfo("Spunky", "1.21.11", "fabric", playerName = "Steve")
        val status = ServerPing.Status(37, 100, "Paper", 769, "Best Server", null)
        val mp = PresenceComposer.compose(PresenceInput(Scene.MULTIPLAYER, info,
            place = Place(Scene.MULTIPLAYER, host = "mc.hypixel.net", port = 25565),
            serverName = "Hypixel", serverIconUrl = "https://x/s.png", server = status,
            playerHeadUrl = "https://x/head.png"))
        assertEquals("Arclight Launcher", mp.name)
        assertEquals("Playing Minecraft", mp.details)
        assertTrue(mp.state.startsWith("Multiplayer"))
        assertEquals(PresenceComposer.LOGO_URL, mp.largeImage)
        assertEquals("Arclight Launcher", mp.largeText)
        assertNull(mp.smallImage)
        assertTrue(mp.buttons.isEmpty())
        assertNull(mp.partyId)
        assertEquals(0, mp.partySize)
        assertEquals(0, mp.partyMax)
        assertFalse(mp.details.contains("Hypixel"))
        assertFalse(mp.state.contains("hypixel"))
        assertFalse(mp.largeText.contains("Best Server"))

        val sp = PresenceComposer.compose(PresenceInput(Scene.SINGLEPLAYER, info,
            place = Place(Scene.SINGLEPLAYER, world = "Private World")))
        assertEquals("Playing Minecraft", sp.details)
        assertTrue(sp.state.startsWith("Singleplayer"))
        assertFalse(sp.state.contains("Private World"))
        assertNull(sp.partyId)
        assertTrue(sp.buttons.isEmpty())
    }
}
