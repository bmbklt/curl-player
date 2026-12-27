package app.mpvnova.player.lingo.torrent

import app.mpvnova.player.lingo.cast.HttpRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class TorrServerTest {
    private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    private val server = TorrServer("http://127.0.0.1:${socket.localPort}")
    private val asked = CopyOnWriteArrayList<String>()

    @Volatile
    private var status = "200 OK"

    @Volatile
    private var reply = ""

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) try {
                socket.accept().use(::answer)
            } catch (_: IOException) {
                // closed
            }
        }
    }

    @After
    fun close() = socket.close()

    private fun answer(client: Socket) {
        val input = BufferedInputStream(client.getInputStream())
        val request = HttpRequest.read(input, 8_192) ?: return
        asked += request.target + " " + request.body
        val bytes = reply.toByteArray()
        client.getOutputStream().write(
            "HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes,
        )
    }

    @Test
    fun addsATorrentWithoutSavingIt() {
        reply = """{"hash":"abc","stat":1,"title":"Film"}"""
        val state = server.add("magnet:?xt=urn:btih:abc", "Film")
        assertEquals("abc", state.hash)
        assertTrue(state.files.isEmpty())
        val sent = JSONObject(asked.single().substringAfter("/torrents "))
        assertEquals("add", sent.getString("action"))
        assertEquals("magnet:?xt=urn:btih:abc", sent.getString("link"))
        assertFalse(sent.getBoolean("save_to_db"))
    }

    @Test
    fun readsFilesAndProgress() {
        reply = """{"hash":"abc","file_stats":[{"id":2,"path":"Show/a b.mkv","length":70}],
            "preloaded_bytes":5,"preload_size":10,"download_speed":1234.5,"active_peers":7}"""
        assertEquals(
            TorrentState("abc", listOf(TorrentFile(2, "Show/a b.mkv", 70)), 5, 10, 1234, 7),
            server.state("abc"),
        )
    }

    @Test
    fun streamLinksCarryTheFileName() {
        val url = server.streamUrl("abc", TorrentFile(3, "Show/Серия 1+2.mkv", 1))
        assertTrue(url, url.endsWith("/stream/%D0%A1%D0%B5%D1%80%D0%B8%D1%8F%201%2B2.mkv?link=abc&index=3&play"))
    }

    @Test
    fun tellsAPasswordFromOtherFailures() {
        status = "401 Unauthorized"
        assertThrows(TorrServerLocked::class.java) { server.state("abc") }
        status = "500 Internal Server Error"
        assertFalse(server.answers())
        status = "200 OK"
        reply = "not json"
        assertThrows(IOException::class.java) { server.state("abc") }
    }
}
