package app.mpvnova.player.lingo.cast

import app.mpvnova.player.lingo.launch.StreamHeaders
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class CastSubtitle(val url: String, val title: String?, val selected: Boolean)

/** A stream on its way from a phone to the TV: the TV opens the link itself. */
internal data class CastStream(
    val url: String,
    val title: String?,
    val positionMs: Long,
    val subtitles: List<CastSubtitle> = emptyList(),
    /** HTTP headers the link's server wants, see [StreamHeaders]. */
    val headers: Map<String, String> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("url", url)
        .put("title", title)
        .put("positionMs", positionMs)
        .put("headers", JSONArray(StreamHeaders.flatten(headers)))
        .put("subtitles", JSONArray(subtitles.map {
            JSONObject().put("url", it.url).put("title", it.title).put("selected", it.selected)
        }))

    companion object {
        private const val MAX_TITLE = 300
        private const val MAX_SUBTITLES = 60

        /** Null unless the link is one the TV may open. Subtitles it can't open are left out. */
        fun fromJson(json: JSONObject): CastStream? {
            val url = json.optString("url")
            if (!CastLinks.canOpen(url)) return null
            val subtitles = json.optJSONArray("subtitles") ?: JSONArray()
            val headers = json.optJSONArray("headers") ?: JSONArray()
            return CastStream(
                url = url,
                title = json.text("title"),
                positionMs = json.optLong("positionMs").coerceAtLeast(0),
                subtitles = (0 until minOf(subtitles.length(), MAX_SUBTITLES))
                    .mapNotNull { subtitles.optJSONObject(it) }
                    .filter { CastLinks.canOpen(it.optString("url")) }
                    .map { CastSubtitle(it.optString("url"), it.text("title"), it.optBoolean("selected")) },
                headers = StreamHeaders.parse(Array(headers.length()) { headers.optString(it) }),
            )
        }

        private fun JSONObject.text(key: String): String? =
            if (isNull(key)) null else optString(key).trim().take(MAX_TITLE).ifEmpty { null }
    }
}

internal object CastLinks {
    private const val MAX_LENGTH = 8_192
    private const val MAX_PORT = 65_535

    /** Names of "this device" that players' own servers use. */
    val LOOPBACK = listOf("127.0.0.1", "localhost", "::1")
    private val SCHEMES = setOf("http", "https", "rtmp", "rtmps", "rtsp", "mms", "ftp")

    /** Network links only: a phone must not make the TV open the TV's own files. */
    fun canOpen(url: String): Boolean {
        val clean = url.length <= MAX_LENGTH && url.none { it.isISOControl() || it == ' ' }
        return clean && "://" in url && url.substringBefore("://").lowercase() in SCHEMES && host(url).isNotEmpty()
    }

    /** Whether [url] can play on another device: opened there directly, or through [CastRelay]. */
    fun canSend(url: String): Boolean = canOpen(url) && (!isLocal(host(url)) || localServer(url) != null)

    /** The server on this very device that [url] points to, or null if other devices can open it too. */
    fun localServer(url: String): LocalServer? {
        val address = url.substringAfter("://").substringBefore('/').substringBefore('?')
        val host = host(url)
        if (!url.startsWith("http://", ignoreCase = true) || '@' in address || !isLocal(host)) return null
        val port = address.substringAfterLast(']').substringAfter(':', "").ifEmpty { "80" }.toIntOrNull()
        return port?.takeIf { it in 1..MAX_PORT }?.let { LocalServer(if (host == "0.0.0.0") "127.0.0.1" else host, it) }
    }

    private fun isLocal(host: String) = host in LOOPBACK || host.startsWith("127.") || host == "0.0.0.0"

    private fun host(url: String): String {
        val address = url.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@')
        return if (address.startsWith("[")) {
            address.substring(1).substringBefore(']')
        } else {
            address.substringBefore(':')
        }.lowercase()
    }
}

internal fun jsonOrNull(text: String): JSONObject? = try {
    JSONObject(text)
} catch (_: JSONException) {
    null
}
