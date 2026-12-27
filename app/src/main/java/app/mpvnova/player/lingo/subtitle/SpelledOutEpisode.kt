package app.mpvnova.player.lingo.subtitle

import app.mpvnova.player.OpenSubtitlesQuery

/**
 * Video apps name episodes in the viewer's language: "Друзья - Сезон 1 - Серия 2",
 * "Friends, Season 1, Episode 2". Any two "word number" parts at the end count, in any language.
 */
internal object SpelledOutEpisode {
    data class Parts(val title: String, val season: Int, val episode: Int)

    private const val BREAK = """\s*[-–—·•,.:|(]\s*"""
    private val pattern = Regex("""^(.+?)$BREAK\p{L}+\s+(\d{1,2})(?:$BREAK|\s+)\p{L}+\s+(\d{1,4})\)?$""")

    fun parse(title: String): Parts? = pattern.find(title.trim())?.destructured?.let { (name, season, episode) ->
        Parts(name.trim(), season.toInt(), episode.toInt())
            .takeIf { it.episode > 0 && it.title.any(Char::isLetterOrDigit) }
    }
}

/** Moves a season and episode written out in the title into their own fields. */
internal fun OpenSubtitlesQuery.withSpelledOutEpisode(): OpenSubtitlesQuery {
    if (season != null || episode != null) return this
    val parts = SpelledOutEpisode.parse(title) ?: return this
    return copy(title = parts.title, season = parts.season, episode = parts.episode)
}
