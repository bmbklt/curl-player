package app.mpvnova.player.lingo.anki

import app.mpvnova.player.lingo.store.SavedTerm

/** Sends a saved term to a flashcard app. AnkiDroid now; AnkiConnect could be another one. */
interface CardExporter {
    /** Blocking: call on a background thread. */
    fun export(term: SavedTerm): ExportResult
}

sealed interface ExportResult {
    data class Added(val noteId: Long, val deck: String) : ExportResult

    data object NotInstalled : ExportResult

    data object NoPermission : ExportResult

    /** Adding to Anki is turned off in the settings; the term stays pending. */
    data object Disabled : ExportResult

    data class Failed(val reason: String) : ExportResult

    /** Whether retrying the next terms right away is pointless. */
    val stopsBatch: Boolean get() = this is NotInstalled || this is NoPermission || this is Disabled
}
