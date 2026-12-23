package app.mpvnova.player.lingo.anki

/**
 * Anki tags for where a word was heard: the show or film, and the episode when the title
 * has one. "Друзья · S1 E1" -> "Друзья", "Друзья::S01E01" (Anki shows "::" as a tag tree).
 */
object MediaTags {
    data class Media(val title: String, val episode: String?)

    private val seasonEpisode = Regex("""(?i)(?<![\p{L}\p{N}])S(\d{1,2})[\s._-]*E(\d{1,3})(?![\p{N}])""")
    private val crossEpisode = Regex("""(?<![\p{L}\p{N}])(\d{1,2})x(\d{2,3})(?![\p{N}])""")
    private val fileExtension = Regex("""(?i)\.(mkv|mp4|avi|mov|webm|m4v|ts|m3u8)$""")
    private const val SEPARATORS = " ·•-–—:|.,_([{"
    private const val CODE_WIDTH = 2

    fun parse(mediaTitle: String?): Media? {
        val title = mediaTitle?.trim()?.replace(fileExtension, "")?.takeIf { it.isNotEmpty() } ?: return null
        val match = seasonEpisode.find(title) ?: crossEpisode.find(title)
            ?: return Media(title, null)
        val (season, episode) = match.destructured
        val show = title.substring(0, match.range.first)
            .replace('.', ' ').replace('_', ' ').trim().trimEnd { it in SEPARATORS }.trim()
        val code = "S${season.padStart(CODE_WIDTH, '0')}E${episode.padStart(CODE_WIDTH, '0')}"
        return if (show.isEmpty()) null else Media(show, code)
    }

    /** Tags for [mediaTitle]: the show or film, plus "show::SxxEyy" for an episode. */
    fun tags(mediaTitle: String?): List<String> {
        val media = parse(mediaTitle) ?: return emptyList()
        val show = tag(media.title).takeIf { it.isNotEmpty() } ?: return emptyList()
        return listOfNotNull(show, media.episode?.let { "$show::$it" })
    }

    /** Anki tags can't hold spaces or quotes, and "::" would start a sub-tag. */
    private fun tag(text: String): String =
        text.replace("::", ":").replace("\"", "").trim().replace(Regex("""\s+"""), "_")
}
