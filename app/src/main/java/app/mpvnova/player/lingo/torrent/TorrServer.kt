package app.mpvnova.player.lingo.torrent

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder

/** What TorrServer says about a torrent it works on. */
internal data class TorrentState(
    val hash: String,
    val files: List<TorrentFile>,
    val preloadedBytes: Long,
    val preloadSize: Long,
    val bytesPerSecond: Long,
    val peers: Int,
)

/** TorrServer needs a password that only the TorrServe app knows. */
internal class TorrServerLocked : IOException("TorrServer asks for a password")

/**
 * The server of the TorrServe app on this device: it downloads torrents and serves their files
 * over HTTP. Blocking, off the main thread only.
 */
internal class TorrServer(private val address: String = "http://127.0.0.1:8090") {

    fun answers(): Boolean = try {
        request("/echo", PROBE_TIMEOUT_MS).isNotBlank()
    } catch (_: IOException) {
        false
    }

    fun add(magnet: String, title: String?): TorrentState = torrents(
        JSONObject().put("action", "add").put("link", magnet).put("title", title.orEmpty()).put("save_to_db", false),
    )

    fun state(hash: String): TorrentState = torrents(JSONObject().put("action", "get").put("hash", hash))

    /** Stops the download; a torrent saved in TorrServe's list stays there. */
    fun drop(hash: String) {
        request("/torrents", TIMEOUT_MS, JSONObject().put("action", "drop").put("hash", hash))
    }

    /** Returns when TorrServer has buffered the beginning and the end of the file. */
    fun preload(hash: String, file: TorrentFile) {
        request("${path(hash, file)}&preload", PRELOAD_TIMEOUT_MS)
    }

    fun streamUrl(hash: String, file: TorrentFile): String = "$address${path(hash, file)}&play"

    private fun path(hash: String, file: TorrentFile): String {
        val name = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
        return "/stream/$name?link=$hash&index=${file.id}"
    }

    private fun torrents(body: JSONObject): TorrentState = try {
        parse(JSONObject(request("/torrents", TIMEOUT_MS, body)))
    } catch (error: JSONException) {
        throw IOException("Unexpected answer from TorrServer", error)
    }

    private fun request(path: String, timeoutMs: Int, body: JSONObject? = null): String {
        val connection = URL(address + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        return try {
            connection.connectTimeout = PROBE_TIMEOUT_MS
            connection.readTimeout = timeoutMs
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> connection.inputStream.use { it.readBytes().decodeToString() }
                HttpURLConnection.HTTP_UNAUTHORIZED -> throw TorrServerLocked()
                else -> throw IOException("TorrServer: HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val PROBE_TIMEOUT_MS = 2_000
        private const val TIMEOUT_MS = 15_000
        private const val PRELOAD_TIMEOUT_MS = 600_000

        fun parse(json: JSONObject): TorrentState {
            val files = json.optJSONArray("file_stats")
            return TorrentState(
                hash = json.getString("hash"),
                files = (0 until (files?.length() ?: 0)).mapNotNull { files?.optJSONObject(it) }.map {
                    TorrentFile(it.getInt("id"), it.getString("path"), it.optLong("length"))
                },
                preloadedBytes = json.optLong("preloaded_bytes"),
                preloadSize = json.optLong("preload_size"),
                bytesPerSecond = json.optDouble("download_speed", 0.0).toLong(),
                peers = json.optInt("active_peers"),
            )
        }
    }
}
