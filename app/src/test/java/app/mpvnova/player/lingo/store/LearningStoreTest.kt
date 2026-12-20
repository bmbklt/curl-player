package app.mpvnova.player.lingo.store

import app.mpvnova.player.lingo.anki.CardExporter
import app.mpvnova.player.lingo.anki.ExportResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningStoreTest {

    private class FakeDao : SavedTermDao {
        val rows = LinkedHashMap<Long, SavedTerm>()
        private var nextId = 1L

        override fun findSaved(sourceLanguage: String, targetLanguage: String, key: String) =
            rows.values.firstOrNull { it.sourceLanguage == sourceLanguage && it.targetLanguage == targetLanguage && it.key == key }

        override fun insertSaved(term: SavedTerm): Long {
            val id = nextId++
            rows[id] = term.copy(id = id)
            return id
        }

        override fun markExported(id: Long, ankiNoteId: Long) {
            rows[id] = rows.getValue(id).copy(ankiNoteId = ankiNoteId)
        }

        override fun pendingExport() = rows.values.filter { it.ankiNoteId == null }
    }

    private class FakeExporter(var next: ExportResult? = null) : CardExporter {
        val exported = ArrayList<String>()
        private var noteId = 100L

        override fun export(term: SavedTerm): ExportResult {
            exported += term.term
            return next ?: ExportResult.Added(noteId++, "Lingo::English")
        }
    }

    private fun term(text: String, source: String = "en") =
        SavedTerm(sourceLanguage = source, targetLanguage = "ru", term = text, selection = text,
            translation = "x", sentence = "s", createdAt = 1)

    @Test
    fun newTermIsStoredAndExported() {
        val dao = FakeDao()
        val outcome = LearningStore(dao, FakeExporter()).save(term("blow"))
        assertFalse(outcome.alreadySaved)
        assertEquals(ExportResult.Added(100, "Lingo::English"), outcome.export)
        assertEquals(100L, dao.rows.values.single().ankiNoteId)
    }

    @Test
    fun sameTermTwiceIsNotExportedAgain() {
        val exporter = FakeExporter()
        val store = LearningStore(FakeDao(), exporter)
        store.save(term("blow"))
        val outcome = store.save(term("Blow"))
        assertTrue(outcome.alreadySaved)
        assertNull(outcome.export)
        assertEquals(listOf("blow"), exporter.exported)
    }

    @Test
    fun sameWordInAnotherLanguageIsANewTerm() {
        val store = LearningStore(FakeDao(), FakeExporter())
        store.save(term("pain", source = "en"))
        assertFalse(store.save(term("pain", source = "fr")).alreadySaved)
    }

    @Test
    fun failedExportStaysPendingAndIsRetried() {
        val dao = FakeDao()
        val exporter = FakeExporter(ExportResult.NoPermission)
        val store = LearningStore(dao, exporter)
        assertEquals(ExportResult.NoPermission, store.save(term("blow")).export)
        store.save(term("leave"))
        assertEquals(2, dao.pendingExport().size)

        exporter.next = null
        assertEquals(2, store.exportPending())
        assertTrue(dao.pendingExport().isEmpty())
    }

    @Test
    fun savingAPendingTermAgainRetriesItsExport() {
        val dao = FakeDao()
        val exporter = FakeExporter(ExportResult.Failed("busy"))
        val store = LearningStore(dao, exporter)
        store.save(term("blow"))
        exporter.next = null
        val outcome = store.save(term("blow"))
        assertTrue(outcome.alreadySaved)
        assertTrue(outcome.export is ExportResult.Added)
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun retryStopsWhenAnkiIsUnreachable() {
        val dao = FakeDao()
        val exporter = FakeExporter(ExportResult.NotInstalled)
        val store = LearningStore(dao, exporter)
        store.save(term("a"))
        store.save(term("b"))
        store.save(term("c"))
        exporter.exported.clear()
        assertEquals(0, store.exportPending())
        assertEquals("stops after the first", listOf("a"), exporter.exported)

        exporter.next = ExportResult.Failed("one bad note")
        exporter.exported.clear()
        store.exportPending()
        assertEquals("a failure of one note doesn't stop the rest", listOf("a", "b", "c"), exporter.exported)
    }
}
