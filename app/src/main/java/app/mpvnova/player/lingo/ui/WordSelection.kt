package app.mpvnova.player.lingo.ui

import app.mpvnova.player.lingo.text.Token

/**
 * Which word (or run of words) is selected in a subtitle line.
 *
 * Left/Right move a one-word cursor between selectable tokens. Extend grows the selection
 * by the next word to the right (for phrases like "get away with"); Shrink undoes that.
 * Non-selectable tokens (punctuation, sound descriptions) are skipped but stay inside a
 * phrase's text when they sit between selected words.
 */
class WordSelection(private val text: String, val tokens: List<Token>) {

    /** Indices into [tokens] of the selectable ones, in order. */
    private val selectable: List<Int> = tokens.indices.filter { tokens[it].selectable }

    private var first = 0
    private var last = 0

    val isEmpty: Boolean get() = selectable.isEmpty()

    /** Selected range as [start, end) offsets into the line text; null if nothing to select. */
    val range: IntRange?
        get() = if (isEmpty) null else tokens[selectable[first]].start until tokens[selectable[last]].end

    /** The selected word or phrase as written in the line; a line break inside it becomes a space. */
    val selectedText: String
        get() = range?.let { text.substring(it.first, it.last + 1).replace('\n', ' ') } ?: ""

    val isPhrase: Boolean get() = last > first

    fun next(): Boolean {
        if (isEmpty || last >= selectable.lastIndex) return false
        first = last + 1
        last = first
        return true
    }

    fun previous(): Boolean {
        if (isEmpty || first <= 0) return false
        first -= 1
        last = first
        return true
    }

    fun extend(): Boolean {
        if (isEmpty || last >= selectable.lastIndex) return false
        last += 1
        return true
    }

    fun shrink(): Boolean {
        if (last <= first) return false
        last -= 1
        return true
    }
}
