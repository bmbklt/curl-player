package app.mpvnova.player.lingo.cast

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
) {
    fun toJson(): JSONObject = JSONObject()
        .put("url", url)
        .put("title", title)
        .put("positionMs", positionMs)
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
            return CastStream(
                url = url,
                title = json.text("title"),
                positionMs = json.optLong("positionMs").coerceAtLeast(0),
                subtitles = (0 until minOf(subtitles.length(), MAX_SUBTITLES))
                    .mapNotNull { subtitles.optJSONObject(it) }
                    .filter { CastLinks.canOpen(it.optString("url")) }
                    .map { CastSubtitle(it.optString("url"), it.text("title"), it.optBoolean("selected")) },
            )
        }

        private fun JSONObject.text(key: String): String? =
            if (isNull(key)) null else optString(key).trim().take(MAX_TITLE).ifEmpty { null }
    }
}

internal object CastLinks {
    private const val MAX_LENGTH = 8_192
    private val SCHEMES = setOf("http", "https", "rtmp", "rtmps", "rtsp", "mms", "ftp")

    /** Network links only: a phone must not make the TV open the TV's own files. */
    fun canOpen(url: String): Boolean {
        val clean = url.length <= MAX_LENGTH && url.none { it.isISOControl() || it == ' ' }
        return clean && "://" in url && url.substringBefore("://").lowercase() in SCHEMES && host(url).isNotEmpty()
    }

    /** Whether another device can open [url] too: not a file here, and not this device's own proxy. */
    fun canSend(url: String): Boolean = canOpen(url) && host(url).let { host ->
        host != "localhost" && !host.startsWith("127.") && host != "::1" && host != "0.0.0.0"
    }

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
