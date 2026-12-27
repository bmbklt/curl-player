package app.mpvnova.player.lingo.cast

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A TV (or tablet) running Curl Player that takes streams. */
internal data class CastTarget(val name: String, val host: String)

/** The phone's side of "Play on TV", see [CastServer]. */
internal class CastClient(private val port: Int = CastServer.PORT) {

    /**
     * Asks every address in [hosts] whether Curl Player answers there. [onFound] is called on
     * worker threads. Blocks until done; interrupt the thread to stop early.
     */
    fun find(hosts: List<String>, onFound: (CastTarget) -> Unit) {
        val pool: ExecutorService = Executors.newFixedThreadPool(PROBES)
        try {
            hosts.forEach { host -> pool.execute { ask(host)?.let(onFound) } }
            pool.shutdown()
            pool.awaitTermination(SEARCH_SECONDS, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
    }

    /** Null if nothing (or something else) answers at [host]. */
    fun ask(host: String): CastTarget? = try {
        val (status, json) = request(host, CastServer.PATH, PROBE_TIMEOUT_MS)
        json?.takeIf { status == HttpURLConnection.HTTP_OK && it.optString("app") == CastServer.APP }
            ?.let { CastTarget(it.optString("name").ifBlank { host }, host) }
    } catch (_: IOException) {
        null
    }

    /** Waits for the viewer if the TV asks about this phone first. Null: the TV can't be reached. */
    fun play(target: CastTarget, token: String, sender: String, stream: CastStream): CastReply? = try {
        val body = JSONObject().put("sender", sender).put("stream", stream.toJson())
        val (_, json) = request(target.host, "${CastServer.PATH}/play", ANSWER_TIMEOUT_MS, token, body)
        val name = json?.optString("result")
        CastReply.entries.firstOrNull { it.name == name } ?: CastReply.FAILED
    } catch (_: IOException) {
        null
    }

    private fun request(
        host: String,
        path: String,
        answerTimeoutMs: Int,
        token: String? = null,
        body: JSONObject? = null,
    ): Pair<Int, JSONObject?> {
        val address = if (':' in host) "[$host]" else host
        val connection = URL("http://$address:$port$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection
        return try {
            connection.connectTimeout = if (body == null) PROBE_CONNECT_MS else CONNECT_TIMEOUT_MS
            connection.readTimeout = answerTimeoutMs
            connection.instanceFollowRedirects = false
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                val bytes = body.toString().toByteArray()
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val failed = status >= HttpURLConnection.HTTP_BAD_REQUEST
            val stream = if (failed) connection.errorStream else connection.inputStream
            status to stream?.use { jsonOrNull(it.readBytes().decodeToString()) }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val PROBES = 48
        private const val PROBE_CONNECT_MS = 700
        private const val PROBE_TIMEOUT_MS = 2_000
        private const val SEARCH_SECONDS = 20L
        private const val CONNECT_TIMEOUT_MS = 5_000

        /** Longer than the TV waits for the viewer and for the player to open. */
        private const val ANSWER_TIMEOUT_MS = 100_000

        private const val IPV4_BYTES = 4
        private const val LAST_HOST = 254

        /** The addresses next to [own]: home networks give the last number to the devices. */
        fun neighbours(own: String): List<String> {
            val bytes = InetAddress.getByName(own).address
            if (bytes.size != IPV4_BYTES) return emptyList()
            return (1..LAST_HOST).map { own.substringBeforeLast('.') + "." + it }
        }
    }
}
