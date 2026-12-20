package app.mpvnova.player.lingo.store

import app.mpvnova.player.lingo.anki.CardExporter
import app.mpvnova.player.lingo.anki.ExportResult

/** Storage of saved terms (implemented by [LingoDb]; faked in tests). */
interface SavedTermDao {
    fun findSaved(sourceLanguage: String, targetLanguage: String, key: String): SavedTerm?

    /** Inserts [term] and returns its id. */
    fun insertSaved(term: SavedTerm): Long

    fun markExported(id: Long, ankiNoteId: Long)

    /** Saved terms whose card isn't in Anki yet, oldest first. */
    fun pendingExport(): List<SavedTerm>
}

/** What happened when the viewer pressed Save. */
data class SaveOutcome(
    /** The term was saved earlier (nothing new was stored). */
    val alreadySaved: Boolean,
    /** Result of sending it to Anki now, or null if it was already there. */
    val export: ExportResult?,
)

/**
 * Saves terms locally first, then sends them to Anki. A term whose export fails stays
 * pending and is retried by [exportPending] (e.g. once AnkiDroid access is granted).
 * Blocking: call on a background thread.
 */
class LearningStore(private val dao: SavedTermDao, private val exporter: CardExporter) {

    fun save(term: SavedTerm): SaveOutcome {
        val existing = dao.findSaved(term.sourceLanguage, term.targetLanguage, term.key)
        return when {
            existing == null -> {
                val id = dao.insertSaved(term)
                SaveOutcome(alreadySaved = false, export = export(term.copy(id = id)))
            }
            existing.ankiNoteId == null -> SaveOutcome(alreadySaved = true, export = export(existing))
            else -> SaveOutcome(alreadySaved = true, export = null)
        }
    }

    /** Sends pending terms to Anki; returns how many were added. Stops when Anki is unreachable. */
    fun exportPending(): Int {
        var added = 0
        for (term in dao.pendingExport()) {
            val result = export(term)
            if (result is ExportResult.Added) added++ else if (result.stopsBatch) break
        }
        return added
    }

    private fun export(term: SavedTerm): ExportResult {
        val result = exporter.export(term)
        if (result is ExportResult.Added) dao.markExported(term.id, result.noteId)
        return result
    }
}
