package app.mpvnova.player.lingo.subtitle

/**
 * Normalizes subtitle text coming from mpv's `sub-text` / `secondary-sub-text`.
 *
 * mpv already strips ASS formatting from these properties; this is a safety net for
 * leftovers (override blocks, HTML-like tags, ASS hard spaces/line breaks) and for
 * whitespace noise, so word picking and saved sentences get clean text.
 */
object SubtitleText {
    private val assOverrideBlock = Regex("""\{\\[^}]*\}""")
    private val htmlTag = Regex("""</?[a-zA-Z][^>]*>""")
    private val horizontalSpace = Regex("""[ \t\u00A0\u2000-\u200B\u202F\u205F\u3000]+""")

    fun clean(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val text = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
            .replace(assOverrideBlock, "")
            .replace(htmlTag, "")
        return text
            .split('\n')
            .map { it.replace(horizontalSpace, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    /** One-line form for logs and compact display: line breaks become spaces. */
    fun singleLine(text: String): String = text.replace('\n', ' ')

    /**
     * The sentence as it is translated and saved: one line, without the dashes that mark
     * who speaks in two-person subtitles ("-What?\n-Quick!" becomes "What? Quick!").
     */
    fun sentence(text: String): String = text
        .split('\n')
        .map { it.trimStart(*DIALOGUE_DASHES).trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")

    private val DIALOGUE_DASHES = charArrayOf('-', '\u2010', '\u2011', '\u2013', '\u2014')
}
