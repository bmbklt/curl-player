package app.mpvnova.player.lingo.cast

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The "other app" is a small server that answers like LampaX's: playlists, segments, redirects. */
class CastRelayTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val film = ByteArray(300_000) { (it % 251).toByte() }
    private val asked = CopyOnWriteArrayList<HttpRequest>()
    private val app = ServerSocket(0, 10, loopback)
    private val local = "http://127.0.0.1:${app.localPort}"
    private val opened = ArrayList<CastRelays>()

    init {
        thread(isDaemon = true) {
            while (!app.isClosed) try {
                // On Linux one more connection can still get in while the socket closes.
                app.accept().use { if (!app.isClosed) answer(it) }
            } catch (_: IOException) {
                // closed, or the relay hung up
            }
        }
    }

    private fun answer(client: Socket) {
        val request = HttpRequest.read(BufferedInputStream(client.getInputStream()), 32_768) ?: return
        asked += request
        val output = client.getOutputStream()
        fun send(head: String, body: ByteArray = ByteArray(0)) {
            output.write("HTTP/1.1 $head\r\nConnection: close\r\n\r\n".toByteArray())
            output.write(body)
        }
        val path = request.target.substringAfter(' ')
        val range = request.headers["range"]?.removePrefix("bytes=")?.substringBefore('-')?.toInt()
        when {
            path.startsWith("/play.m3u8") -> send(
                "200 OK\r\nContent-Type: application/vnd.apple.mpegurl",
                "#EXTM3U\n/seg?u=1\n$local/seg?u=2\nhttps://cdn.example/3.ts\n".toByteArray(),
            )
            path.startsWith("/moved") -> send("302 Found\r\nLocation: $local/seg?u=9\r\nContent-Length: 0")
            path.startsWith("/away") -> send("302 Found\r\nLocation: https://cdn.example/a.mkv\r\nContent-Length: 0")
            path.startsWith("/seg") && range != null -> send(
                "206 Partial Content\r\nContent-Range: bytes $range-${film.size - 1}/${film.size}\r\n" +
                    "Content-Length: ${film.size - range}",
                film.copyOfRange(range, film.size),
            )
            path.startsWith("/seg") -> send("200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: ${film.size}", film)
            else -> send("404 Not Found\r\nContent-Length: 4", "gone".toByteArray())
        }
    }

    @After
    fun stop() {
        opened.forEach { it.close() }
        app.close()
    }

    private fun share(url: String, viewer: String = "127.0.0.1", subtitles: List<String> = emptyList()): CastStream {
        val stream = CastStream(url, "Film", 5, subtitles.map { CastSubtitle(it, "s", true) })
        return CastRelays.open(stream, loopback, InetAddress.getByName(viewer))!!.also { opened += it }.stream
    }

    private fun get(url: String, range: String? = null) = (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        range?.let { setRequestProperty("Range", it) }
    }

    @Test
    fun playlistLinksComeBackThroughThePhone() {
        val link = share("$local/play.m3u8?k=a%20b&q=1080p").url
        val base = link.substringBefore("/play")
        assertTrue(link, base != local && link.endsWith("/play.m3u8?k=a%20b&q=1080p"))
        val lines = get(link).inputStream.bufferedReader().readLines()
        assertEquals(listOf("#EXTM3U", "/seg?u=1", "$base/seg?u=2", "https://cdn.example/3.ts"), lines)
        assertEquals("GET /play.m3u8?k=a%20b&q=1080p", asked.single().target)
        assertEquals("127.0.0.1:${app.localPort}", asked.single().headers["host"])
    }

    @Test
    fun videoArrivesWholeAndFromTheMiddle() {
        val link = share("$local/seg?u=" + "x".repeat(9_000)).url
        assertArrayEquals(film, get(link).inputStream.readBytes())
        val part = get(link, "bytes=250000-")
        assertEquals(206, part.responseCode)
        assertEquals("bytes 250000-299999/300000", part.getHeaderField("Content-Range"))
        assertArrayEquals(film.copyOfRange(250_000, film.size), part.inputStream.readBytes())
    }

    @Test
    fun errorsAndRedirectsArePassedOn() {
        val base = share("$local/moved").url.substringBefore("/moved")
        assertEquals("$base/seg?u=9", get("$base/moved").getHeaderField("Location"))
        assertEquals("https://cdn.example/a.mkv", get("$base/away").getHeaderField("Location"))
        assertEquals(404, get("$base/nothing").responseCode)
        app.close()
        assertEquals(502, get("$base/seg").responseCode)
    }

    @Test
    fun onlyTheChosenTvGetsAnAnswer() {
        val link = share("$local/seg", viewer = "192.168.50.20").url
        val refused = try {
            get(link).responseCode
            false
        } catch (_: IOException) {
            true
        }
        assertTrue(refused)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun nothingButReading() {
        val link = share("$local/seg").url
        val post = get(link).apply {
            requestMethod = "POST"
            doOutput = true
            outputStream.use { it.write(1) }
        }
        assertEquals(400, post.responseCode)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun streamsTheTvCanOpenStayAsTheyAre() {
        val stream = CastStream("https://example.org/a.m3u8", null, 0, listOf(CastSubtitle("https://e.org/a.srt", null, true)))
        assertNull(CastRelays.open(stream, loopback, loopback))
    }

    @Test
    fun subtitlesOfTheSameServerShareTheRelay() {
        val stream = share("$local/seg", subtitles = listOf("$local/sub.vtt", "https://e.org/a.srt"))
        assertEquals(stream.url.replace("/seg", "/sub.vtt"), stream.subtitles[0].url)
        assertEquals("https://e.org/a.srt", stream.subtitles[1].url)
        assertNotNull(CastStream.fromJson(stream.toJson()))
    }

    @Test
    fun recognisesServersOnThisPhone() {
        assertEquals(LocalServer("127.0.0.1", 8090), CastLinks.localServer("http://127.0.0.1:8090/stream/a.mkv?link=x&play"))
        assertEquals(LocalServer("localhost", 80), CastLinks.localServer("http://localhost/x"))
        assertEquals(LocalServer("::1", 81), CastLinks.localServer("http://[::1]:81/x"))
        assertEquals(LocalServer("127.0.0.1", 82), CastLinks.localServer("http://0.0.0.0:82/x"))
        for (url in listOf("http://192.168.50.3:8090/x", "https://127.0.0.1/x", "http://127.0.0.1:99999/x", "http://a@localhost/x")) {
            assertNull(url, CastLinks.localServer(url))
        }
    }
}
