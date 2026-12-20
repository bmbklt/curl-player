package app.mpvnova.player.lingo.translate

import app.mpvnova.player.lingo.translate.providers.GoogleWebResponse
import app.mpvnova.player.lingo.translate.providers.GoogleWebTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Samples are trimmed copies of real responses from the endpoint. */
class GoogleWebTranslatorTest {
    private val blow = """{"sentences": [{"trans": "дуть", "orig": "blow", "backend": 10},
        {"translit": "dut'", "src_translit": "blō"}],
        "dict": [{"pos": "noun", "terms": ["удар", "дуновение", "продувка", "дутье"], "base_form": "blow", "pos_enum": 1},
        {"pos": "verb", "terms": ["дуть", "взрывать", "дунуть", "подуть"], "base_form": "blow", "pos_enum": 2}],
        "src": "en", "confidence": 1.0}"""

    private val blew = """{"sentences": [{"trans": "взорвал", "orig": "blew", "backend": 3}, {"translit": "vzorval"}],
        "dict": [{"pos": "verb", "terms": ["дуть", "взрывать", "дунуть"], "base_form": "blow", "pos_enum": 2}],
        "src": "en"}"""

    private val phrase = """{"sentences": [{"trans": "уйти с рук", "orig": "get away with", "backend": 3},
        {"translit": "uyti s ruk"}], "src": "en"}"""

    private val twoSentences = """{"sentences": [{"trans": "Стой! ", "orig": "Stop! "},
        {"trans": "Кто там?", "orig": "Who is there?"}, {"translit": "Stoy! Kto tam?"}]}"""

    @Test
    fun parsesMeaningsByPartOfSpeech() {
        val entry = GoogleWebResponse.parseEntry("blow", blow)!!
        assertEquals("дуть", entry.translation)
        assertEquals("blō", entry.pronunciation)
        assertNull("base form equal to the term is dropped", entry.baseForm)
        assertEquals(listOf("noun", "verb"), entry.senses.map { it.partOfSpeech })
        assertEquals(listOf("удар", "дуновение", "продувка", "дутье"), entry.senses[0].terms)
        assertEquals("google", entry.provider)
    }

    @Test
    fun keepsBaseFormOfInflectedWord() {
        val entry = GoogleWebResponse.parseEntry("blew", blew)!!
        assertEquals("blow", entry.baseForm)
        assertEquals("взорвал", entry.translation)
        assertNull(entry.pronunciation)
    }

    @Test
    fun baseFormDifferingOnlyByPunctuationIsDropped() {
        val sorry = """{"sentences": [{"trans": "Извини", "orig": "Sorry"}],
            "dict": [{"pos": "interjection", "terms": ["Извините!", "Простите!"], "base_form": "Sorry!"}]}"""
        assertNull(GoogleWebResponse.parseEntry("Sorry", sorry)!!.baseForm)
    }

    @Test
    fun phraseHasTranslationButNoSenses() {
        val entry = GoogleWebResponse.parseEntry("get away with", phrase)!!
        assertEquals("уйти с рук", entry.translation)
        assertTrue(entry.senses.isEmpty())
    }

    @Test
    fun joinsMultipleSentences() {
        assertEquals("Стой! Кто там?", GoogleWebResponse.parseTranslation(twoSentences))
    }

    @Test
    fun emptyResponseMeansNotFound() {
        assertNull(GoogleWebResponse.parseEntry("zzz", """{"sentences": []}"""))
        assertNull(GoogleWebResponse.parseTranslation("{}"))
    }

    @Test
    fun brokenResponseIsUnavailable() {
        try {
            GoogleWebResponse.parseTranslation("<html>blocked</html>")
            fail("expected TranslationUnavailableException")
        } catch (_: TranslationUnavailableException) {
            // expected
        }
    }

    @Test
    fun buildsRequestUrlsAndMapsNetworkErrors() {
        val urls = ArrayList<String>()
        val google = GoogleWebTranslator { url -> urls += url; phrase }
        google.translate("get away with", LanguagePair("en", "ru"))
        google.lookup("blow", LanguagePair(null, "ru"))
        assertTrue(urls[0].contains("sl=en&tl=ru&dt=t&dj=1&q=get+away+with"))
        assertTrue(urls[1].contains("sl=auto&tl=ru&dt=t&dt=bd&dt=rm&dj=1&q=blow"))

        val offline = GoogleWebTranslator { throw IOException("no route") }
        try {
            offline.translate("x", LanguagePair("en", "ru"))
            fail("expected TranslationUnavailableException")
        } catch (_: TranslationUnavailableException) {
            // expected
        }
    }

    @Test
    fun entryJsonRoundTrip() {
        val entry = GoogleWebResponse.parseEntry("blew", blew)!!
        assertEquals(entry, DictionaryEntry.fromJson(entry.toJson()))
    }
}
