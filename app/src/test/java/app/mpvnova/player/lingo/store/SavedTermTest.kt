package app.mpvnova.player.lingo.store

import app.mpvnova.player.lingo.translate.DictionaryEntry
import app.mpvnova.player.lingo.translate.LanguagePair
import app.mpvnova.player.lingo.translate.LookupRequest
import app.mpvnova.player.lingo.translate.LookupResult
import app.mpvnova.player.lingo.translate.LookupState
import app.mpvnova.player.lingo.translate.Sense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedTermTest {
    private val pair = LanguagePair("en", "ru")

    private fun result(
        selection: String,
        entry: DictionaryEntry?,
        isPhrase: Boolean = false,
        forms: List<String>? = null,
        line: String = "Don't blow it now.",
        lineState: LookupState = LookupState.DONE,
    ) = LookupResult(
        request = LookupRequest(selection, isPhrase, line, pair),
        entry = entry,
        forms = forms,
        entryState = if (entry == null) LookupState.LOADING else LookupState.DONE,
        lineTranslation = "Не упусти это сейчас.",
        lineProvider = "google",
        lineState = lineState,
    )

    private val verb = listOf(Sense("verb", listOf("дуть", "взрывать")))

    @Test
    fun savesDictionaryFormOfInflectedWord() {
        val entry = DictionaryEntry("blew", "взорвал", baseForm = "blow", senses = verb, provider = "google")
        val term = SavedTerm.from(result("blew", entry, forms = listOf("blow", "blew", "blown")), "Shetland", 925_000, 1)!!
        assertEquals("blow", term.term)
        assertEquals("blew", term.selection)
        assertEquals("взорвал", term.translation)
        assertEquals(listOf("blow", "blew", "blown"), term.forms)
        assertEquals("Не упусти это сейчас.", term.sentenceTranslation)
        assertEquals("en", term.sourceLanguage)
        assertEquals("ru", term.targetLanguage)
        assertEquals("Shetland", term.mediaTitle)
        assertEquals(925_000L, term.mediaPositionMs)
    }

    @Test
    fun irregularFormIsTheFallbackForTheDictionaryForm() {
        val entry = DictionaryEntry("went", "пошел", senses = verb, provider = "mlkit")
        assertEquals("go", SavedTerm.from(result("went", entry, forms = listOf("go", "went", "gone")), null, null, 1)!!.term)
    }

    @Test
    fun capitalOnlyFromSentenceStartIsDropped() {
        val sorry = DictionaryEntry("Sorry", "Извини", senses = listOf(Sense("interjection", listOf("Простите!"))), provider = "g")
        assertEquals("sorry", SavedTerm.from(result("Sorry", sorry), null, null, 1)!!.term)

        val name = DictionaryEntry("Abbie", "Эбби", provider = "g")
        assertEquals("names without dictionary entry keep the capital", "Abbie",
            SavedTerm.from(result("Abbie", name), null, null, 1)!!.term)

        val tv = DictionaryEntry("TV", "телевизор", senses = listOf(Sense("noun", listOf("ТВ"))), provider = "g")
        assertEquals("TV", SavedTerm.from(result("TV", tv), null, null, 1)!!.term)
    }

    @Test
    fun phraseIsSavedAsSelected() {
        val entry = DictionaryEntry("supposed to", "должен был", provider = "google")
        val term = SavedTerm.from(result("supposed to", entry, isPhrase = true), null, null, 1)!!
        assertEquals("supposed to", term.term)
        assertEquals("должен был", term.translation)
    }

    @Test
    fun translationFallsBackToFirstSense() {
        val entry = DictionaryEntry("blow", senses = verb, provider = "google")
        assertEquals("дуть", SavedTerm.from(result("blow", entry), null, null, 1)!!.translation)
    }

    @Test
    fun nothingToSaveWhileLoadingOrEmpty() {
        assertNull(SavedTerm.from(result("blow", null), null, null, 1))
        assertNull(SavedTerm.from(result("blow", DictionaryEntry("blow", provider = "g")), null, null, 1))
    }

    @Test
    fun lineTranslationOnlyWhenFinished() {
        val entry = DictionaryEntry("blow", "дуть", provider = "g")
        assertNull(SavedTerm.from(result("blow", entry, lineState = LookupState.LOADING), null, null, 1)!!.sentenceTranslation)
    }

    @Test
    fun keyIgnoresCaseAndSpaces() {
        assertEquals("get away with", SavedTerm.keyOf(" Get Away With "))
    }
}
