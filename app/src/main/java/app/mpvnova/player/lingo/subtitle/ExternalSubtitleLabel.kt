package app.mpvnova.player.lingo.subtitle

import java.net.URLDecoder

/**
 * Names for subtitles another app hands over with the video (the "subs" and "subs.name"
 * intent extras, used by LampaX, Lampa, Nuvio and others).
 *
 * Without a title mpv names an external track after the last part of its URL, which for
 * links like `https://host/sub/?token=abc,label=English SDH` is the whole query string.
 * This picks a readable title and, from it, the track's language.
 */
object ExternalSubtitleLabel {
    private val labelParam = Regex("""(?i)(?:^|[?&,;])(?:label|name|title)=([^&,;]+)""")
    private val subtitleExtension = Regex("""(?i)\.(srt|vtt|ass|ssa|sub|smi|sup|ttml|dfxp|txt)$""")

    /** Track title, or null to leave mpv's own. [name] is the launching app's name for it. */
    fun title(name: String?, url: String): String? =
        name?.let(::clean)?.takeUnless { it.isEmpty() || looksLikeUrl(it) }
            ?: name?.let(::labelIn)
            ?: labelIn(url)
            ?: fileName(url)

    /** Language code guessed from [title] ("English SDH" -> "en"), or null. */
    fun language(title: String?): String? = SubtitleLanguage.guessFromTitle(title)

    private fun clean(value: String): String = value.trim().trim('"', '\'').trim()

    private fun looksLikeUrl(value: String): Boolean =
        value.contains("://") || value.startsWith("?") || labelParam.containsMatchIn(value)

    private fun labelIn(value: String): String? =
        labelParam.find(value)?.groupValues?.get(1)?.let(::decode)?.let(::clean)?.takeIf { it.isNotEmpty() }

    /** "…/English.SDH.srt?token=…" -> "English.SDH"; null for links without a file name. */
    private fun fileName(url: String): String? {
        val path = url.substringBefore('#').substringBefore('?')
        if (!path.contains("://")) return null
        val last = path.substringAfter("://").substringAfter('/', "").substringAfterLast('/')
        return decode(last).replace(subtitleExtension, "").let(::clean).takeIf { it.isNotEmpty() }
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
}

/**
 * mpv `sub-add` for a subtitle handed over by another app, with a readable title and the
 * language taken from it (mpv's arguments: url, flags, title, lang).
 */
internal fun lingoSubAddCommand(url: String, flag: String, name: String?): Array<String> {
    val title = ExternalSubtitleLabel.title(name, url) ?: return arrayOf("sub-add", url, flag)
    val language = ExternalSubtitleLabel.language(title)
    val base = arrayOf("sub-add", url, flag, title)
    return if (language == null) base else base + language
}
