package app.mpvnova.player.lingo.youtube

import org.json.JSONObject
import java.util.Locale

/**
 * YouTube's captions (its "json3" format) as SubRip text.
 *
 * Captions people wrote are kept line by line. Automatic ones arrive as short overlapping pieces
 * that scroll up the screen, so the player would show every line twice; they are put together
 * again from their words, a sentence at a time where the recognition set punctuation.
 */
internal object Captions {
    private const val MAX_LINE = 84
    private const val PAUSE_MS = 1_500L
    private const val LAST_WORD_MS = 2_000L
    private const val WRAP_AT = 46
    private val sentenceEnd = Regex("""[.?!…]["'”’)]*$""")
    private val speakerMark = Regex("""^(>>|&gt;&gt;)\s*""")
    private val spaces = Regex("""\s+""")

    data class Cue(val startMs: Long, val endMs: Long, val text: String)

    private data class Word(val startMs: Long, val text: String)

    fun toSrt(json3: String, automatic: Boolean): String =
        srt(if (automatic) sentences(words(json3)) else lines(json3))

    fun srt(cues: List<Cue>): String = buildString {
        cues.forEachIndexed { index, cue ->
            append(index + 1).append('\n')
            append(time(cue.startMs)).append(" --> ").append(time(cue.endMs)).append('\n')
            append(cue.text).append("\n\n")
        }
    }

    private fun lines(json3: String): List<Cue> =
        events(json3).mapNotNull { event ->
            val text = segments(event).joinToString("") { it.optString("utf8") }
                .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            val start = event.optLong("tStartMs")
            Cue(start, start + event.optLong("dDurationMs"), text).takeIf { text.isNotEmpty() && it.endMs > start }
        }.toList()

    private fun words(json3: String): List<Word> =
        events(json3).flatMap { event ->
            val start = event.optLong("tStartMs")
            segments(event).mapIndexed { index, segment ->
                // Only words inside a piece bring their space along.
                val space = if (index == 0) " " else ""
                Word(start + segment.optLong("tOffsetMs"), space + segment.optString("utf8"))
            }
        }.filter { it.text.isNotBlank() }.sortedBy { it.startMs }.toList()

    private fun sentences(words: List<Word>): List<Cue> {
        val cues = mutableListOf<Cue>()
        var from = 0
        for (index in words.indices) {
            val next = words.getOrNull(index + 1)
            val last = words[index]
            val length = text(words, from, index).length + (next?.text?.length ?: 0)
            val ends = next == null || length > MAX_LINE || next.startMs - last.startMs > PAUSE_MS + LAST_WORD_MS ||
                sentenceEnd.containsMatchIn(last.text.trim()) || speakerMark.containsMatchIn(next.text.trim())
            if (!ends) continue
            val end = minOf(next?.startMs ?: Long.MAX_VALUE, last.startMs + LAST_WORD_MS)
            val text = text(words, from, index).replace(speakerMark, "")
            if (text.isNotEmpty() && end > words[from].startMs) cues += Cue(words[from].startMs, end, wrap(text))
            from = index + 1
        }
        return cues
    }

    private fun text(words: List<Word>, from: Int, to: Int): String =
        words.subList(from, to + 1).joinToString("") { it.text }.replace(spaces, " ").trim()

    /** Two lines of about the same length instead of one across the whole screen. */
    private fun wrap(text: String): String {
        if (text.length <= WRAP_AT) return text
        val middle = text.length / 2
        val space = text.indices.filter { text[it] == ' ' }.minByOrNull { kotlin.math.abs(it - middle) } ?: return text
        return text.substring(0, space) + "\n" + text.substring(space + 1)
    }

    private fun events(json3: String): Sequence<JSONObject> {
        val events = JSONObject(json3).optJSONArray("events") ?: return emptySequence()
        return (0 until events.length()).asSequence().mapNotNull(events::optJSONObject)
    }

    private fun segments(event: JSONObject): List<JSONObject> {
        val segments = event.optJSONArray("segs") ?: return emptyList()
        return (0 until segments.length()).mapNotNull(segments::optJSONObject)
    }

    @Suppress("MagicNumber") // milliseconds, seconds, minutes
    private fun time(ms: Long): String = String.format(
        Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1_000 % 60, ms % 1_000,
    )
}
