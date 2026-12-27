package app.mpvnova.player.lingo.cast

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A server on this phone that only the phone itself can reach, e.g. `127.0.0.1:8090`. */
internal data class LocalServer(val host: String, val port: Int)

/**
 * Some apps (LampaX, TorrServer) play through their own server on `127.0.0.1`, which a TV can't
 * reach. This passes the TV's requests on to that server and the answers back.
 *
 * Open to the network, so kept narrow: only [viewer] may connect, only by GET, and only to [source].
 */
internal class CastRelay(
    private val source: LocalServer,
    private val own: InetAddress,
    private val viewer: InetAddress,
) : Closeable {
    private val socket = ServerSocket().apply { bind(InetSocketAddress(own, 0)) }
    private val workers = ThreadPoolExecutor(0, MAX_WORKERS, IDLE_SECONDS, TimeUnit.SECONDS, SynchronousQueue()) {
        Thread(it, "curl-relay-worker").apply { isDaemon = true }
    }
    private val running = AtomicInteger()

    @Volatile
    private var lastUse = System.nanoTime()

    private val address = "${urlHost(own.hostAddress.orEmpty())}:${socket.localPort}"
    private val localAddresses = CastLinks.LOOPBACK.map { "://${urlHost(it)}:${source.port}" }

    init {
        Thread(::accept, "curl-relay-accept").apply { isDaemon = true }.start()
    }

    /** How long the TV has asked for nothing. A paused film may keep its connection open: not idle. */
    fun idleMinutes(): Long =
        if (running.get() > 0) 0 else TimeUnit.NANOSECONDS.toMinutes(System.nanoTime() - lastUse)

    /** The address under which the TV finds [url] of the local server. */
    fun linkFor(url: String): String {
        val rest = url.substringAfter("://")
        val path = rest.indexOfFirst { it == '/' || it == '?' }.let { if (it < 0) "/" else rest.substring(it) }
        return "http://$address" + if (path.startsWith("/")) path else "/$path"
    }

    override fun close() {
        socket.close()
        workers.shutdownNow()
    }

    private fun accept() {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                continue // closed, or the TV gave up
            }
            try {
                if (client.inetAddress == viewer) workers.execute { serve(client) } else client.close()
            } catch (_: RejectedExecutionException) {
                client.close()
            }
        }
    }

    private fun serve(client: Socket) {
        running.incrementAndGet()
        try {
            client.use {
                it.soTimeout = TIMEOUT_MS
                val request = HttpRequest.read(BufferedInputStream(it.getInputStream()), MAX_LINE)
                val output = it.getOutputStream()
                val (method, path) = request?.target?.split(' ', limit = 2) ?: listOf("", "")
                if (request == null || method !in METHODS || !path.startsWith("/")) {
                    output.write(head(HttpURLConnection.HTTP_BAD_REQUEST, mapOf("Content-Length" to "0")))
                } else {
                    pass(method, path, request.headers, output)
                }
            }
        } catch (_: IOException) {
            // One side went away, e.g. the viewer skipped ahead: the TV asks again if it needs to.
        } finally {
            lastUse = System.nanoTime()
            running.decrementAndGet()
        }
    }

    private fun pass(method: String, path: String, headers: Map<String, String>, output: OutputStream) {
        val url = URL("http://${urlHost(source.host)}:${source.port}$path")
        val connection = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            headers.filterKeys { it !in OWN_HEADERS }.forEach(connection::setRequestProperty)
            connection.setRequestProperty("Accept-Encoding", "identity")
            val status = try {
                connection.responseCode
            } catch (_: IOException) {
                HttpURLConnection.HTTP_BAD_GATEWAY // the other app is gone, or slow
            }
            val answer = LinkedHashMap<String, String>()
            ANSWER_HEADERS.forEach { name -> connection.header(name)?.let { answer[name] = it } }
            answer["Location"]?.let { answer["Location"] = here(it) }
            val body = when {
                method == "HEAD" -> null
                status >= HttpURLConnection.HTTP_BAD_REQUEST -> connection.errorStream
                else -> connection.inputStream
            }
            if (body != null && isPlaylist(path, answer["Content-Type"])) {
                val bytes = here(body.use { it.readBytes() }.decodeToString()).toByteArray()
                answer["Content-Length"] = bytes.size.toString()
                output.write(head(status, answer))
                output.write(bytes)
            } else {
                output.write(head(status, answer))
                body?.use { copy(it, output) }
            }
            output.flush()
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.header(name: String): String? = try {
        getHeaderField(name)
    } catch (_: IOException) {
        null
    }

    private fun head(status: Int, headers: Map<String, String>): ByteArray =
        ("HTTP/1.1 $status \r\n" + headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } +
            "Connection: close\r\n\r\n").toByteArray()

    private fun copy(from: InputStream, to: OutputStream) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            val count = from.read(buffer)
            if (count < 0) return
            to.write(buffer, 0, count)
        }
    }

    /** Playlists may name the local server in full; relative links already come back here. */
    private fun here(text: String): String =
        localAddresses.fold(text) { result, local -> result.replace(local, "://$address") }

    private fun isPlaylist(path: String, type: String?): Boolean {
        val file = path.substringBefore('?').lowercase()
        return PLAYLIST_TYPES.any { type?.contains(it, ignoreCase = true) == true } ||
            PLAYLIST_FILES.any(file::endsWith)
    }

    companion object {
        private val PLAYLIST_TYPES = listOf("mpegurl", "dash+xml")
        private val PLAYLIST_FILES = listOf(".m3u8", ".m3u", ".mpd")
        private val METHODS = setOf("GET", "HEAD")
        private val OWN_HEADERS = setOf("host", "connection", "accept-encoding", "content-length", "transfer-encoding")
        private val ANSWER_HEADERS = listOf(
            "Content-Type", "Content-Length", "Content-Range", "Accept-Ranges", "Location", "ETag", "Last-Modified",
        )
        private const val MAX_WORKERS = 16
        private const val MAX_LINE = 32 * 1_024 // signed segment links are long
        private const val IDLE_SECONDS = 10L
        private const val TIMEOUT_MS = 30_000
        private const val BUFFER = 64 * 1_024

        private fun urlHost(host: String) = if (':' in host) "[$host]" else host
    }
}

/** The relays of one stream: usually a single one, two if its subtitles come from another local server. */
internal class CastRelays private constructor(
    val stream: CastStream,
    private val relays: Collection<CastRelay>,
) : Closeable {
    fun idleMinutes(): Long = relays.minOf { it.idleMinutes() }

    override fun close() = relays.forEach { it.close() }

    companion object {
        /** Null if [stream] needs no help: the TV can open all of its links itself. */
        fun open(stream: CastStream, own: InetAddress, viewer: InetAddress): CastRelays? {
            val relays = HashMap<LocalServer, CastRelay>()
            fun link(url: String): String {
                val source = CastLinks.localServer(url) ?: return url
                return relays.getOrPut(source) { CastRelay(source, own, viewer) }.linkFor(url)
            }
            val shared = try {
                stream.copy(url = link(stream.url), subtitles = stream.subtitles.map { it.copy(url = link(it.url)) })
            } catch (e: IOException) {
                relays.values.forEach { it.close() }
                throw e
            }
            return if (relays.isEmpty()) null else CastRelays(shared, relays.values)
        }

        /** This phone's address as [target] sees it, whatever other networks there are. */
        fun ownAddress(target: CastTarget, port: Int = CastServer.PORT): InetAddress = Socket(Proxy.NO_PROXY).use {
            it.connect(InetSocketAddress(target.host, port), CONNECT_TIMEOUT_MS)
            it.localAddress
        }

        private const val CONNECT_TIMEOUT_MS = 5_000
    }
}
