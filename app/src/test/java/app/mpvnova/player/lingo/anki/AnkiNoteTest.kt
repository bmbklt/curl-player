package app.mpvnova.player.lingo.anki

import app.mpvnova.player.lingo.store.SavedTerm
import app.mpvnova.player.lingo.translate.Sense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnkiNoteTest {
    private val blow = SavedTerm(
        sourceLanguage = "en",
        targetLanguage = "ru",
        term = "blow",
        selection = "blew",
        translation = "взорвал",
        senses = listOf(Sense("verb", listOf("дуть", "взрывать")), Sense("noun", listOf("удар"))),
        forms = listOf("blow", "blew", "blown"),
        pronunciation = "blō",
        sentence = "He blew it & left <again>.",
        sentenceTranslation = "Он всё испортил.",
        mediaTitle = "Shetland S07E01",
        mediaPositionMs = 925_400,
        createdAt = 1,
    )

    @Test
    fun fieldsMatchTheNoteType() {
        val fields = AnkiNote.fields(blow)
        assertEquals(AnkiNote.FIELDS.size, fields.size)
        val byName = AnkiNote.FIELDS.zip(fields).toMap()
        assertEquals("blow", byName["Term"])
        assertEquals("взорвал", byName["Translation"])
        assertEquals("<i>verb</i> дуть, взрывать<br><i>noun</i> удар", byName["Meanings"])
        assertEquals("blow · blew · blown", byName["Forms"])
        assertEquals("He <b>blew</b> it &amp; left &lt;again&gt;.", byName["Sentence"])
        assertEquals("Shetland S07E01 · 15:25", byName["Source"])
        assertEquals("en → ru", byName["Languages"])
        assertEquals("блоу", byName["Transcription"])
        assertEquals("", byName["Audio"])
    }

    @Test
    fun audioTagGoesInItsField() {
        val byName = AnkiNote.FIELDS.zip(AnkiNote.fields(blow, "[sound:blow.mp3]")).toMap()
        assertEquals("[sound:blow.mp3]", byName["Audio"])
        assertTrue(AnkiNote.FRONT.contains("{{Audio}}"))
        assertTrue(AnkiNote.BACK.contains("{{Transcription}}"))
    }

    @Test
    fun templatesUseEveryFieldThatMatters() {
        listOf("Term", "Sentence").forEach { assertTrue(it, AnkiNote.FRONT.contains("{{$it}}")) }
        listOf("Translation", "Meanings", "Forms", "Pronunciation", "SentenceTranslation", "Source")
            .forEach { assertTrue(it, AnkiNote.BACK.contains("{{$it}}")) }
    }

    @Test
    fun optionalFieldsAreEmptyNotNull() {
        val bare = blow.copy(forms = null, pronunciation = null, sentenceTranslation = null, mediaTitle = null,
            mediaPositionMs = null, senses = emptyList())
        val byName = AnkiNote.FIELDS.zip(AnkiNote.fields(bare)).toMap()
        listOf("Meanings", "Forms", "Pronunciation", "SentenceTranslation", "Source", "Transcription", "Audio")
            .forEach { assertEquals(it, "", byName[it]) }
    }

    @Test
    fun tagsNameTheAppLanguagesShowAndEpisode() {
        assertEquals(
            "Curl_Player lang::en-ru Shetland Shetland::S07E01",
            AnkiNote.joinTags(AnkiNote.tags(blow)),
        )
        assertEquals("Curl_Player lang::en-ru", AnkiNote.joinTags(AnkiNote.tags(blow.copy(mediaTitle = null))))
    }

    @Test
    fun highlightIgnoresCaseAndMissingSelection() {
        assertEquals("<b>Sorry</b> I missed it.", AnkiNote.highlight("Sorry I missed it.", "sorry"))
        assertEquals("No match here.", AnkiNote.highlight("No match here.", "blew"))
    }

    @Test
    fun joining() {
        assertEquals("a\u001fb\u001f", AnkiNote.joinFields(listOf("a", "b", "")))
        assertEquals("two_words", AnkiNote.joinTags(setOf("two words")))
    }

    @Test
    fun positions() {
        assertEquals("0:05", AnkiNote.formatPosition(5_999))
        assertEquals("15:25", AnkiNote.formatPosition(925_400))
        assertEquals("1:02:03", AnkiNote.formatPosition(3_723_000))
    }
}
