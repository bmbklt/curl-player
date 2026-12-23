package app.mpvnova.player.lingo.transcribe

import app.mpvnova.player.lingo.translate.LanguagePair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnglishRespellingToRussianTest {
    private fun ru(respelling: String) = EnglishRespellingToRussian.transcribe(respelling)

    @Test
    fun commonWords() {
        assertEquals("хэло́у", ru("həˈlō"))
        assertEquals("фи́гьер", ru("ˈfigyər"))
        assertEquals("блоу", ru("blō"))
        assertEquals("сэпо́узд", ru("səˈpōzd"))
        assertEquals("пра́бэбли", ru("ˈpräbəblē"))
        assertEquals("мэйт", ru("māt"))
    }

    @Test
    fun consonantsGoogleWritesInCapitals() {
        assertEquals("синк", ru("THiNGk"))
        assertEquals("зис", ru("T͟His"))
        assertEquals("синг", ru("siNG"))
        assertEquals("чёрч", ru("CHərCH"))
        assertEquals("мэ́жэр", ru("ˈmeZHər"))
        assertEquals("нэ́йчэр", ru("ˈnāCHər"))
    }

    @Test
    fun vowelsAndDiphthongs() {
        assertEquals("кэт", ru("kat"))
        assertEquals("хат", ru("hät"))
        assertEquals("ло", ru("lô"))
        assertEquals("бук", ru("bo͝ok"))
        assertEquals("фуд", ru("fo͞od"))
        assertEquals("хаус", ru("hous"))
        assertEquals("бой", ru("boi"))
        assertEquals("май", ru("mī"))
    }

    @Test
    fun stressedSchwaSoundsLikeA() {
        assertEquals("бат", ru("bət"))
        assertEquals("эна́ф", ru("əˈnəf"))
        assertEquals("батн", ru("ˈbətn")) // one written vowel: no accent
        assertEquals("бёрд", ru("bərd"))
    }

    @Test
    fun yBeforeAVowel() {
        assertEquals("ю", ru("yo͞o"))
        assertEquals("кьют", ru("kyo͞ot"))
        assertEquals("йир", ru("yir"))
    }

    @Test
    fun phrasesAndBrackets() {
        assertEquals("гэт эуэ́й", ru("[get əˈwā]"))
    }

    @Test
    fun unknownInputGivesNothing() {
        assertNull(ru("Привет"))
        assertNull(ru(""))
    }

    @Test
    fun onlyForEnglishToRussian() {
        assertEquals("хэло́у", Transcribers.native("həˈlō", LanguagePair("en", "ru")))
        assertNull(Transcribers.native("həˈlō", LanguagePair("en", "de")))
        assertNull(Transcribers.native("həˈlō", LanguagePair(null, "ru")))
        assertNull(Transcribers.native(null, LanguagePair("en", "ru")))
    }
}
