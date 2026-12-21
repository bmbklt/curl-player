package app.mpvnova.player.lingo.ui

import app.mpvnova.player.lingo.text.Token

/**
 * Which word (or run of words) is selected in a subtitle line.
 *
 * Left/Right move a one-word cursor between selectable tokens. Extend grows the selection
 * by the next word to the right (for phrases like "get away with"); Shrink undoes that.
 * Non-selectable tokens (punctuation, sound descriptions) are skipped but stay inside a
 * phrase's text when they sit between selected words.
 *
 * Touch word mode starts with nothing selected ([clear]); a tap picks the word under the
 * finger ([wordAt] + [select]) and dragging selects every word between ([select] with two).
 */
class WordSelection(private val text: String, val tokens: List<Token>) {

    /** Indices into [tokens] of the selectable ones, in order. */
    private val selectable: List<Int> = tokens.indices.filter { tokens[it].selectable }

    private var first = 0
    private var last = 0
    private var hasCursor = true

    val isEmpty: Boolean get() = selectable.isEmpty()

    /** False before the first tap in touch word mode. */
    val hasSelection: Boolean get() = !isEmpty && hasCursor

    /** Selected range as [start, end) offsets into the line text; null if nothing is selected. */
    val range: IntRange?
        get() = if (!hasSelection) null else tokens[selectable[first]].start until tokens[selectable[last]].end

    /** The selected word or phrase as written in the line; a line break inside it becomes a space. */
    val selectedText: String
        get() = range?.let { text.substring(it.first, it.last + 1).replace('\n', ' ') } ?: ""

    val isPhrase: Boolean get() = hasSelection && last > first

    /**
     * Whether the selection opens a sentence: nothing but spaces, dialogue dashes, quotes,
     * opening brackets or a closed sound description ("[ Laughs ]") between it and the
     * start of the line or the previous sentence's end mark.
     */
    val startsSentence: Boolean
        get() {
            val start = range?.first ?: return false
            var i = start - 1
            while (i >= 0 && (text[i].isWhitespace() || text[i] in SENTENCE_LEAD)) i--
            return i < 0 || text[i] in SENTENCE_END
        }

    /** Deselects everything; the keys still work afterwards and start from the first word. */
    fun clear() {
        hasCursor = false
        first = 0
        last = 0
    }

    /**
     * The word at [offset] in the line text, or the nearest one when [offset] falls on a
     * space or punctuation: a number to pass to [select]. Null if the line has no words.
     */
    fun wordAt(offset: Int): Int? = selectable.indices.minByOrNull { index ->
        val token = tokens[selectable[index]]
        when {
            offset < token.start -> token.start - offset
            offset >= token.end -> offset - token.end + 1
            else -> 0
        }
    }

    /** Selects the words from [from] to [to] (as returned by [wordAt], either order). */
    fun select(from: Int, to: Int = from): Boolean {
        if (isEmpty) return false
        val newFirst = minOf(from, to).coerceIn(0, selectable.lastIndex)
        val newLast = maxOf(from, to).coerceIn(0, selectable.lastIndex)
        if (hasCursor && newFirst == first && newLast == last) return false
        first = newFirst
        last = newLast
        hasCursor = true
        return true
    }

    fun next(): Boolean {
        if (startCursor()) return true
        if (isEmpty || last >= selectable.lastIndex) return false
        first = last + 1
        last = first
        return true
    }

    fun previous(): Boolean {
        if (startCursor()) return true
        if (isEmpty || first <= 0) return false
        first -= 1
        last = first
        return true
    }

    fun extend(): Boolean {
        if (startCursor()) return true
        if (isEmpty || last >= selectable.lastIndex) return false
        last += 1
        return true
    }

    fun shrink(): Boolean {
        if (!hasCursor || last <= first) return false
        last -= 1
        return true
    }

    /** A key pressed with nothing selected selects the first word. */
    private fun startCursor(): Boolean {
        if (hasCursor || isEmpty) return false
        hasCursor = true
        return true
    }

    private companion object {
        const val SENTENCE_LEAD = "-‐‒–—―\"'“”„«»‹›([{¿¡"
        const val SENTENCE_END = ".!?…)]}。！？"
    }
}
