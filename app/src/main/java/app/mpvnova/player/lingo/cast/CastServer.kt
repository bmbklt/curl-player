package app.mpvnova.player.lingo.cast

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** What the TV answers to a phone. The names are part of the protocol. */
internal enum class CastReply(val status: String) {
    PLAYING("200 OK"),
    DENIED("403 Forbidden"),
    NO_ANSWER("408 Request Timeout"),
    BUSY("409 Conflict"),
    /** Newer Android only lets apps on the screen open a player: Curl Player must be open on the TV. */
    NOT_OPEN("409 Conflict"),
    BAD_REQUEST("400 Bad Request"),
    FAILED("500 Internal Server Error"),
}

internal data class CastRequest(val token: String, val sender: String, val stream: CastStream)

/**
 * The TV's side of "Play on TV": a tiny HTTP server in the home network.
 *
 *  - `GET /curl-cast` says that this is Curl Player and what the TV is called;
 *  - `POST /curl-cast/play` with `Authorization: Bearer <the phone's token>` plays a [CastStream].
 *    [onPlay] runs on a server thread and may take its time, e.g. to ask the viewer.
 */
internal class CastServer(
    private val port: Int,
    private val deviceName: () -> String,
    private val onPlay: (CastRequest) -> CastReply,
) {
    private var socket: ServerSocket? = null
    private var workers: ExecutorService? = null

    /** The port in use, or null if it is taken. */
    @Synchronized
    fun start(): Int? {
        socket?.let { return it.localPort }
        val bound = ServerSocket()
        try {
            bound.reuseAddress = true
            bound.bind(InetSocketAddress(port))
        } catch (_: IOException) {
            bound.close()
            return null
        }
        val pool = ThreadPoolExecutor(0, MAX_WORKERS, IDLE_SECONDS, TimeUnit.SECONDS, SynchronousQueue()) {
            Thread(it, "curl-cast-worker").apply { isDaemon = true }
        }
        socket = bound
        workers = pool
        Thread({ accept(bound, pool) }, "curl-cast-accept").apply { isDaemon = true }.start()
        return bound.localPort
    }

    @Synchronized
    fun stop() {
        socket?.close()
        workers?.shutdownNow()
        socket = null
        workers = null
    }

    private fun accept(bound: ServerSocket, pool: ExecutorService) {
        while (!bound.isClosed) {
            val client = try {
                bound.accept()
            } catch (_: IOException) {
                continue // closed by stop(), or the client gave up
            }
            try {
                pool.execute { serve(client) }
            } catch (_: RejectedExecutionException) {
                client.close()
            }
        }
    }

    private fun serve(client: Socket) {
        try {
            client.use {
                it.soTimeout = READ_TIMEOUT_MS
                val request = HttpRequest.read(BufferedInputStream(it.getInputStream()))
                val (status, body) = answer(request)
                write(it.getOutputStream(), status, body)
            }
        } catch (_: IOException) {
            // The phone went away; nobody is left to tell.
        }
    }

    private fun answer(request: HttpRequest?): Pair<String, JSONObject> = when {
        // Browsers always send Origin with a POST: web pages have no business here.
        request == null || "origin" in request.headers -> result(CastReply.BAD_REQUEST)
        request.target == "GET $PATH" ->
            CastReply.PLAYING.status to JSONObject().put("app", APP).put("name", deviceName())
        request.target == "POST $PATH/play" -> result(play(request))
        else -> "404 Not Found" to JSONObject()
    }

    private fun play(request: HttpRequest): CastReply {
        val token = request.headers["authorization"]?.removePrefix("Bearer ")?.trim().orEmpty()
        val json = jsonOrNull(request.body)
        val stream = json?.optJSONObject("stream")?.let(CastStream::fromJson)
        if (token.length !in TOKEN_LENGTH || stream == null) return CastReply.BAD_REQUEST
        val sender = json.optString("sender").filterNot { it.isISOControl() }.trim().take(MAX_NAME)
        return onPlay(CastRequest(token, sender.ifEmpty { "?" }, stream))
    }

    private fun result(reply: CastReply) = reply.status to JSONObject().put("result", reply.name)

    private fun write(output: OutputStream, status: String, body: JSONObject) {
        val bytes = body.toString().toByteArray()
        output.write(
            ("HTTP/1.1 $status\r\nContent-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        output.write(bytes)
        output.flush()
    }

    companion object {
        const val PORT = 45871
        const val PATH = "/curl-cast"
        const val APP = "curl-player"
        private const val MAX_WORKERS = 6
        private const val IDLE_SECONDS = 10L
        private const val READ_TIMEOUT_MS = 5_000
        private const val MAX_NAME = 60
        private val TOKEN_LENGTH = 16..128
    }
}

/** Just enough HTTP for [CastServer] and [CastRelay]. */
internal class HttpRequest(val target: String, val headers: Map<String, String>, val body: String) {
    companion object {
        private const val MAX_LINE = 4_096
        private const val MAX_HEADERS = 50
        private const val MAX_BODY = 512 * 1_024

        /** Null if it isn't a request this server could want. */
        fun read(input: InputStream, maxLine: Int = MAX_LINE): HttpRequest? {
            val start = line(input, maxLine)?.split(' ')?.takeIf { it.size == 3 } ?: return null
            val headers = HashMap<String, String>()
            repeat(MAX_HEADERS) {
                val line = line(input, maxLine) ?: return null
                if (line.isEmpty()) {
                    val length = headers["content-length"]?.let { it.toIntOrNull() ?: -1 } ?: 0
                    return body(input, length)?.let { HttpRequest("${start[0]} ${start[1]}", headers, it) }
                }
                headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
            }
            return null
        }

        private fun line(input: InputStream, max: Int): String? {
            val bytes = ByteArrayOutputStream()
            while (bytes.size() < max) {
                when (val next = input.read()) {
                    -1 -> return null
                    '\n'.code -> return bytes.toString("UTF-8").removeSuffix("\r")
                    else -> bytes.write(next)
                }
            }
            return null
        }

        private fun body(input: InputStream, length: Int): String? {
            if (length !in 0..MAX_BODY) return null
            val bytes = ByteArray(length)
            var read = 0
            while (read < length) {
                val count = input.read(bytes, read, length - read)
                if (count < 0) return null
                read += count
            }
            return bytes.decodeToString()
        }
    }
}
