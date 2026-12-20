package app.mpvnova.player.lingo.text

import java.text.BreakIterator
import java.util.Locale

/** A piece of a subtitle line: [start, end) offsets into the line text. */
data class Token(
    val start: Int,
    val end: Int,
    val text: String,
    /** True for words the user can pick; false for punctuation and sound descriptions. */
    val selectable: Boolean,
)

/** Splits a subtitle line into tokens. Implementations must not assume a language. */
fun interface Tokenizer {
    /** [language] is an ISO 639-1/2 code (see SubtitleLanguage) or null if unknown. */
    fun tokenize(text: String, language: String?): List<Token>
}

/**
 * Word segmentation with [BreakIterator]. On Android this is ICU, which handles Latin and
 * Cyrillic scripts as well as dictionary-based segmentation for Chinese, Japanese and Thai.
 *
 * Subtitle-specific rules:
 *  - Only segments containing a letter are words (numbers and symbols are not picked).
 *  - Words joined by an apostrophe or hyphen stay one word ("don't", "l'homme", "I’m",
 *    "well-known", "кто-то"). Engines differ here (ICU splits hyphens, the JDK does not),
 *    so the rule is applied explicitly for the same result everywhere.
 *  - Text inside brackets or parentheses ("[ Laughs ]", "(door creaks)") is a sound
 *    description for the hard of hearing, so it is not selectable.
 */
class BreakIteratorTokenizer : Tokenizer {

    override fun tokenize(text: String, language: String?): List<Token> {
        if (text.isEmpty()) return emptyList()
        val locale = language?.let(Locale::forLanguageTag) ?: Locale.ROOT
        val iterator = BreakIterator.getWordInstance(locale)
        iterator.setText(text)

        val raw = ArrayList<Token>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val piece = text.substring(start, end)
            if (piece.isNotBlank()) raw += Token(start, end, piece, selectable = piece.any(Char::isLetter))
            start = end
            end = iterator.next()
        }
        val joined = joinConnectedWords(text, raw)
        val hidden = soundDescriptionRanges(text)
        if (hidden.isEmpty()) return joined
        return joined.map { token ->
            if (token.selectable && hidden.any { token.start >= it.first && token.end <= it.last + 1 }) {
                token.copy(selectable = false)
            } else {
                token
            }
        }
    }

    private fun joinConnectedWords(text: String, tokens: List<Token>): List<Token> {
        val out = ArrayList<Token>(tokens.size)
        var i = 0
        while (i < tokens.size) {
            var current = tokens[i]
            while (i + 2 < tokens.size && connects(current, tokens[i + 1], tokens[i + 2])) {
                val last = tokens[i + 2]
                current = Token(current.start, last.end, text.substring(current.start, last.end), selectable = true)
                i += 2
            }
            out += current
            i++
        }
        return out
    }

    /** True for word + joiner + word written without spaces, e.g. "don" + "'" + "t". */
    private fun connects(left: Token, joiner: Token, right: Token): Boolean {
        val adjacent = joiner.start == left.end && right.start == joiner.end
        return adjacent && left.selectable && right.selectable && joiner.text in WORD_JOINERS
    }

    /** Index ranges (inclusive) of bracketed/parenthesized parts, including the brackets. */
    private fun soundDescriptionRanges(text: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        var open = -1
        var closer = ' '
        for ((index, char) in text.withIndex()) {
            if (open < 0) {
                val expected = BRACKETS[char] ?: continue
                open = index
                closer = expected
            } else if (char == closer) {
                ranges += open..index
                open = -1
            }
        }
        return ranges
    }

    private companion object {
        /** Apostrophes and hyphens that connect two words into one. */
        val WORD_JOINERS = setOf("'", "\u2019", "\u02BC", "-", "\u2010", "\u2011")
        val BRACKETS = mapOf('[' to ']', '(' to ')')
    }
}
