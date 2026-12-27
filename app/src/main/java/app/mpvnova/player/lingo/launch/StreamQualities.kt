package app.mpvnova.player.lingo.launch

import org.json.JSONArray

/** One quality of a video: its name as the source calls it ("1080p", "4K") and its link. */
internal data class StreamQuality(val name: String, val url: String) {
    /** Picture height the name stands for; null for names like "Auto". */
    val height: Int? = when {
        Regex("\\b(4k|uhd)\\b", RegexOption.IGNORE_CASE).containsMatchIn(name) -> 2160
        Regex("\\b2k\\b", RegexOption.IGNORE_CASE).containsMatchIn(name) -> 1440
        else -> Regex("\\d{3,4}").find(name)?.value?.toInt()
    }
}

/**
 * The other qualities of the same video, as LampaX and the Lampa plugins send them for DDD
 * Player: JSON `[{"name","url"}]` in the pseudo header `X-DDD-Quality`.
 */
internal object StreamQualities {
    private const val HEADER = "X-DDD-Quality"
    private const val MAX_JSON = 100_000
    private val SCHEMES = listOf("http://", "https://")

    /** The JSON from the launching app's headers, or null. */
    fun json(headers: Array<String>?): String? {
        val name = headers.orEmpty().indices.step(2).firstOrNull { headers!![it].equals(HEADER, ignoreCase = true) }
        return name?.let { headers?.getOrNull(it + 1) }?.takeIf { it.length <= MAX_JSON }
    }

    fun parse(json: String?): List<StreamQuality> {
        val list = json?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until list.length()).mapNotNull(list::optJSONObject)
            .map { StreamQuality(it.optString("name"), it.optString("url")) }
            .filter { quality -> SCHEMES.any { quality.url.startsWith(it, ignoreCase = true) } }
    }

    /** The best quality up to [maxHeight] that is lower than the one at [playing]. */
    fun lower(qualities: List<StreamQuality>, playing: String?, maxHeight: Int): StreamQuality? {
        val current = qualities.firstOrNull { it.url == playing }?.height ?: Int.MAX_VALUE
        return qualities
            .filter { it.url != playing && (it.height ?: Int.MAX_VALUE) <= maxHeight && (it.height ?: 0) < current }
            .maxByOrNull { it.height ?: 0 }
    }
}
