package app.mpvnova.player.lingo.anki

import app.mpvnova.player.lingo.store.SavedTerm

/** Where saved words go. Each destination has its own queue of words still to send. */
enum class Destination { ANKI, CARDS }

/** Sends a saved term to a flashcard app: AnkiDroid, or Curl Cards (the Telegram app's server). */
interface CardExporter {
    val destination: Destination

    /** Blocking: call on a background thread. */
    fun export(term: SavedTerm): ExportResult
}

sealed interface ExportResult {
    /** [noteId] is the card's id at the destination. */
    data class Added(val noteId: Long, val deck: String) : ExportResult

    data object NotInstalled : ExportResult

    data object NoPermission : ExportResult

    /** Turned off in the settings, or not connected; the term stays pending. */
    data object Disabled : ExportResult

    /** The server can't be reached right now; the term stays pending. */
    data object Offline : ExportResult

    data class Failed(val reason: String) : ExportResult

    /** Whether retrying the next terms right away is pointless. */
    val stopsBatch: Boolean
        get() = this is NotInstalled || this is NoPermission || this is Disabled || this is Offline
}
