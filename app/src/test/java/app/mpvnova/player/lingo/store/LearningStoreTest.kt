package app.mpvnova.player.lingo.store

import app.mpvnova.player.lingo.anki.CardExporter
import app.mpvnova.player.lingo.anki.Destination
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

        override fun markExported(id: Long, destination: Destination, remoteId: Long) {
            val row = rows.getValue(id)
            rows[id] = when (destination) {
                Destination.ANKI -> row.copy(ankiNoteId = remoteId)
                Destination.CARDS -> row.copy(cardsId = remoteId)
            }
        }

        override fun pendingExport(destination: Destination) = rows.values.filter {
            when (destination) {
                Destination.ANKI -> it.ankiNoteId == null
                Destination.CARDS -> it.cardsId == null
            }
        }
    }

    private class FakeExporter(
        var next: ExportResult? = null,
        override val destination: Destination = Destination.ANKI,
    ) : CardExporter {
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
        val outcome = LearningStore(dao, listOf(FakeExporter())).save(term("blow"))
        assertFalse(outcome.alreadySaved)
        assertEquals(ExportResult.Added(100, "Lingo::English"), outcome.exports[Destination.ANKI])
        assertEquals(100L, dao.rows.values.single().ankiNoteId)
    }

    @Test
    fun sameTermTwiceIsNotExportedAgain() {
        val exporter = FakeExporter()
        val store = LearningStore(FakeDao(), listOf(exporter))
        store.save(term("blow"))
        val outcome = store.save(term("Blow"))
        assertTrue(outcome.alreadySaved)
        assertNull(outcome.exports[Destination.ANKI])
        assertEquals(listOf("blow"), exporter.exported)
    }

    @Test
    fun sameWordInAnotherLanguageIsANewTerm() {
        val store = LearningStore(FakeDao(), listOf(FakeExporter()))
        store.save(term("pain", source = "en"))
        assertFalse(store.save(term("pain", source = "fr")).alreadySaved)
    }

    @Test
    fun failedExportStaysPendingAndIsRetried() {
        val dao = FakeDao()
        val exporter = FakeExporter(ExportResult.NoPermission)
        val store = LearningStore(dao, listOf(exporter))
        assertEquals(ExportResult.NoPermission, store.save(term("blow")).exports[Destination.ANKI])
        store.save(term("leave"))
        assertEquals(2, dao.pendingExport(Destination.ANKI).size)

        exporter.next = null
        assertEquals(mapOf(Destination.ANKI to 2), store.exportPending())
        assertTrue(dao.pendingExport(Destination.ANKI).isEmpty())
    }

    @Test
    fun savingAPendingTermAgainRetriesItsExport() {
        val dao = FakeDao()
        val exporter = FakeExporter(ExportResult.Failed("busy"))
        val store = LearningStore(dao, listOf(exporter))
        store.save(term("blow"))
        exporter.next = null
        val outcome = store.save(term("blow"))
        assertTrue(outcome.alreadySaved)
        assertTrue(outcome.exports[Destination.ANKI] is ExportResult.Added)
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun retryStopsWhenAnkiIsUnreachable() {
        val dao = FakeDao()
        val exporter = FakeExporter(ExportResult.NotInstalled)
        val store = LearningStore(dao, listOf(exporter))
        store.save(term("a"))
        store.save(term("b"))
        store.save(term("c"))
        exporter.exported.clear()
        assertEquals(mapOf(Destination.ANKI to 0), store.exportPending())
        assertEquals("stops after the first", listOf("a"), exporter.exported)

        exporter.next = ExportResult.Failed("one bad note")
        exporter.exported.clear()
        store.exportPending()
        assertEquals("a failure of one note doesn't stop the rest", listOf("a", "b", "c"), exporter.exported)
    }

    @Test
    fun destinationsAreIndependent() {
        val dao = FakeDao()
        val cards = FakeExporter(ExportResult.Offline, Destination.CARDS)
        val store = LearningStore(dao, listOf(FakeExporter(), cards))
        val steps = ArrayList<SaveOutcome>()
        store.save(term("blow")) { steps += it }
        assertEquals("Anki's result shows before the server answers", setOf(Destination.ANKI), steps.first().exports.keys)
        assertEquals(ExportResult.Offline, steps.last().exports[Destination.CARDS])
        store.save(term("leave"))
        assertTrue(dao.pendingExport(Destination.ANKI).isEmpty())
        assertEquals(2, dao.pendingExport(Destination.CARDS).size)

        cards.next = null
        assertEquals(mapOf(Destination.CARDS to 2), store.exportPending(setOf(Destination.CARDS)))
        assertTrue(dao.pendingExport(Destination.CARDS).isEmpty())
    }

    @Test
    fun wordsFromBeforeCurlCardsAreOnlySentWhenSavedAgain() {
        val dao = FakeDao()
        val cards = FakeExporter(destination = Destination.CARDS)
        dao.insertSaved(term("old").copy(ankiNoteId = 1, cardsId = SavedTerm.NOT_QUEUED))
        val store = LearningStore(dao, listOf(FakeExporter(), cards))
        store.exportPending()
        assertTrue(cards.exported.isEmpty())
        val outcome = store.save(term("old"))
        assertNull(outcome.exports[Destination.ANKI])
        assertTrue(outcome.exports[Destination.CARDS] is ExportResult.Added)
    }
}
