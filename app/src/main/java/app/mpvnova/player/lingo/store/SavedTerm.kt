package app.mpvnova.player.lingo.store

import app.mpvnova.player.lingo.anki.Destination
import app.mpvnova.player.lingo.translate.LookupResult
import app.mpvnova.player.lingo.translate.LookupState
import app.mpvnova.player.lingo.translate.Sense
import java.util.Locale

/** A word or phrase the viewer saved, with the context it came from. */
data class SavedTerm(
    val id: Long = 0,
    val sourceLanguage: String,
    val targetLanguage: String,
    /** What is learned: the dictionary form for words ("blow"), the selection for phrases. */
    val term: String,
    /** Exactly what was picked in the subtitle ("blew"). */
    val selection: String,
    val translation: String,
    val senses: List<Sense> = emptyList(),
    val forms: List<String>? = null,
    val pronunciation: String? = null,
    /** The subtitle sentence, cleaned (see SubtitleText.sentence). */
    val sentence: String,
    val sentenceTranslation: String? = null,
    val mediaTitle: String? = null,
    val mediaPositionMs: Long? = null,
    val createdAt: Long,
    /** Set once the card is in Anki; null means the export is still pending. */
    val ankiNoteId: Long? = null,
    /**
     * Id of the card in Curl Cards. Null: still to be sent. [NOT_QUEUED]: saved before Curl Cards
     * existed, so it is only sent if the viewer saves the word again.
     */
    val cardsId: Long? = null,
) {
    fun isIn(destination: Destination): Boolean = when (destination) {
        Destination.ANKI -> ankiNoteId != null
        Destination.CARDS -> cardsId != null && cardsId != NOT_QUEUED
    }

    /** Saved terms are unique per language pair and [key]. */
    val key: String get() = keyOf(term)

    companion object {
        const val NOT_QUEUED = 0L

        fun keyOf(term: String): String = term.trim().lowercase(Locale.ROOT)

        /**
         * Builds what to save from a lookup shown on screen, or null if it has nothing to save
         * yet (still loading, or nothing found).
         */
        fun from(result: LookupResult, mediaTitle: String?, mediaPositionMs: Long?, now: Long): SavedTerm? {
            val entry = result.entry ?: return null
            val request = result.request
            val translation = entry.translation ?: entry.senses.firstOrNull()?.terms?.firstOrNull() ?: return null
            val rawTerm = if (request.isPhrase) {
                request.selection
            } else {
                entry.baseForm ?: result.forms?.firstOrNull() ?: request.selection
            }
            val term = if (entry.senses.isNotEmpty()) lowercaseIfOnlyCapitalized(rawTerm) else rawTerm
            val lineDone = result.lineState == LookupState.DONE || result.lineState == LookupState.FALLBACK
            return SavedTerm(
                sourceLanguage = request.pair.source ?: UNKNOWN_LANGUAGE,
                targetLanguage = request.pair.target,
                term = term,
                selection = request.selection,
                translation = translation,
                senses = entry.senses,
                forms = result.forms,
                pronunciation = entry.pronunciation,
                sentence = request.line,
                sentenceTranslation = result.lineTranslation?.takeIf { lineDone },
                mediaTitle = mediaTitle?.takeIf { it.isNotBlank() },
                mediaPositionMs = mediaPositionMs,
                createdAt = now,
            )
        }

        /**
         * "Sorry" at the start of a line is the word "sorry". Only applied to dictionary words:
         * names have no dictionary entry and keep their capital. "TV" and "I" are left alone.
         */
        private fun lowercaseIfOnlyCapitalized(term: String): String {
            val capitalized = term.length > 1 && term[0].isUpperCase() && term.drop(1).none { it.isUpperCase() }
            return if (capitalized) term.lowercase(Locale.ROOT) else term
        }

        /** ISO 639-2 code for "undetermined", used when the subtitle language is unknown. */
        const val UNKNOWN_LANGUAGE = "und"
    }
}
