package app.mpvnova.player.lingo.store

import app.mpvnova.player.lingo.anki.CardExporter
import app.mpvnova.player.lingo.anki.Destination
import app.mpvnova.player.lingo.anki.ExportResult

/** Storage of saved terms (implemented by [LingoDb]; faked in tests). */
interface SavedTermDao {
    fun findSaved(sourceLanguage: String, targetLanguage: String, key: String): SavedTerm?

    /** Inserts [term] and returns its id. */
    fun insertSaved(term: SavedTerm): Long

    fun markExported(id: Long, destination: Destination, remoteId: Long)

    /** Saved terms still to be sent to [destination], oldest first. */
    fun pendingExport(destination: Destination): List<SavedTerm>
}

/** What happened when the viewer pressed Save. */
data class SaveOutcome(
    /** The term was saved earlier (nothing new was stored). */
    val alreadySaved: Boolean,
    /**
     * Result per destination, filled in as they are tried: a missing entry means "not tried yet",
     * null means the card was already there.
     */
    val exports: Map<Destination, ExportResult?> = emptyMap(),
)

/**
 * Saves terms locally first, then sends them to every destination. The destinations are
 * independent: a term one of them can't take now stays in that one's queue and is retried by
 * [exportPending] (e.g. once AnkiDroid access is granted or the server is back).
 * Blocking: call on a background thread.
 */
class LearningStore(private val dao: SavedTermDao, private val exporters: List<CardExporter>) {

    /** [onProgress] gets the outcome so far after each destination, in [exporters] order. */
    fun save(term: SavedTerm, onProgress: (SaveOutcome) -> Unit = {}): SaveOutcome {
        val existing = dao.findSaved(term.sourceLanguage, term.targetLanguage, term.key)
        val stored = existing ?: term.copy(id = dao.insertSaved(term))
        return exporters.fold(SaveOutcome(alreadySaved = existing != null)) { outcome, exporter ->
            val result = if (stored.isIn(exporter.destination)) null else export(stored, exporter)
            outcome.copy(exports = outcome.exports + (exporter.destination to result)).also(onProgress)
        }
    }

    /**
     * Sends the waiting terms of [destinations]; returns how many each one took. Stops with a
     * destination as soon as it is unreachable.
     */
    fun exportPending(destinations: Set<Destination> = Destination.entries.toSet()): Map<Destination, Int> =
        exporters.filter { it.destination in destinations }.associate { exporter ->
            var added = 0
            for (term in dao.pendingExport(exporter.destination)) {
                val result = export(term, exporter)
                if (result is ExportResult.Added) added++ else if (result.stopsBatch) break
            }
            exporter.destination to added
        }

    private fun export(term: SavedTerm, exporter: CardExporter): ExportResult {
        val result = exporter.export(term)
        if (result is ExportResult.Added) dao.markExported(term.id, exporter.destination, result.noteId)
        return result
    }
}
