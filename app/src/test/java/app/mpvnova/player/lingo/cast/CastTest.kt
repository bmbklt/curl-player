package app.mpvnova.player.lingo.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket

class CastTest {
    private val requests = ArrayList<CastRequest>()
    private var reply = CastReply.PLAYING
    private val server = CastServer(0, { "Гостиная" }) {
        requests += it
        reply
    }
    private val port = server.start()!!
    private val client = CastClient(port)
    private val tv = CastTarget("tv", "127.0.0.1")
    private val stream = CastStream(
        "https://example.org/film.mp4:hls:manifest.m3u8?a=1&b=2",
        "Гарри Поттер · S1 E2",
        362_883,
        listOf(CastSubtitle("https://example.org/en.vtt", "English", true), CastSubtitle("http://e.org/r.srt", null, false)),
        mapOf("User-Agent" to "Mozilla/5.0 (KHTML, like Gecko)", "Referer" to "https://example.org/"),
    )

    @After
    fun stop() = server.stop()

    @Test
    fun streamArrivesUnchanged() {
        assertEquals(CastReply.PLAYING, client.play(tv, TOKEN, "Телефон", stream))
        assertEquals(listOf(CastRequest(TOKEN, "Телефон", stream)), requests)
    }

    @Test
    fun phoneLearnsWhyNothingPlays() {
        for (answer in CastReply.entries) {
            reply = answer
            assertEquals(answer, client.play(tv, TOKEN, "Phone", stream))
        }
        server.stop()
        assertNull(client.play(tv, TOKEN, "Phone", stream))
    }

    @Test
    fun findsOnlyCurlPlayer() {
        val found = ArrayList<CastTarget>()
        client.find(listOf("127.0.0.1")) { synchronized(found) { found += it } }
        assertEquals(listOf(CastTarget("Гостиная", "127.0.0.1")), found)
        server.stop()
        assertNull(client.ask("127.0.0.1"))
    }

    @Test
    fun refusesFilesOfTheTvAndMissingTokens() {
        for (url in listOf("file:///data/x.mkv", "/sdcard/x.mkv", "content://a/b", "edl://x", "http://", "https://a/b\nc")) {
            assertEquals(url, CastReply.BAD_REQUEST, client.play(tv, TOKEN, "Phone", stream.copy(url = url)))
        }
        assertEquals(CastReply.BAD_REQUEST, client.play(tv, "short", "Phone", stream))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun leavesOutSubtitlesTheTvMustNotOpen() {
        val sent = stream.copy(subtitles = listOf(CastSubtitle("file:///data/secret", "x", true)))
        client.play(tv, TOKEN, "Phone", sent)
        assertEquals(emptyList<CastSubtitle>(), requests.single().stream.subtitles)
    }

    @Test
    fun ignoresWebPagesAndGarbage() {
        val body = """{"sender":"x","stream":${stream.toJson()}}"""
        val page = "POST /curl-cast/play HTTP/1.1\r\nOrigin: https://evil.example\r\nAuthorization: Bearer $TOKEN\r\n" +
            "Content-Length: ${body.toByteArray().size}\r\n\r\n$body"
        assertTrue(raw(page).startsWith("HTTP/1.1 400"))
        assertTrue(raw("nonsense\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(raw("POST /curl-cast/play HTTP/1.1\r\nContent-Length: 99999999\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(raw("GET / HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404"))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun sendsOnlyLinksTheTvCanPlay() {
        assertTrue(CastLinks.canSend("https://user:pw@example.org:8443/a.m3u8"))
        assertTrue(CastLinks.canSend("http://192.168.1.10:8096/video"))
        assertTrue(CastLinks.canSend("RTSP://cam.local/1"))
        assertTrue(CastLinks.canSend("http://127.0.0.1:4000/s/x")) // through CastRelay
        for (url in listOf("https://127.0.0.1:4000/x", "rtsp://localhost/x", "/sdcard/a.mkv", "content://x/y")) {
            assertFalse(url, CastLinks.canSend(url))
        }
    }

    @Test
    fun searchesTheOwnNetwork() {
        val hosts = CastClient.neighbours("192.168.50.7")
        assertEquals(254, hosts.size)
        assertTrue("192.168.50.20" in hosts)
    }

    private fun raw(text: String): String = Socket("127.0.0.1", port).use {
        it.getOutputStream().write(text.toByteArray())
        it.shutdownOutput()
        it.getInputStream().readBytes().decodeToString()
    }

    private companion object {
        const val TOKEN = "0123456789abcdef0123456789abcdef"
    }
}
