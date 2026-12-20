package app.mpvnova.player.lingo.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleLanguageTest {
    @Test
    fun normalizesTwoAndThreeLetterTags() {
        assertEquals("en", SubtitleLanguage.normalize("eng"))
        assertEquals("en", SubtitleLanguage.normalize("en"))
        assertEquals("ru", SubtitleLanguage.normalize("rus"))
        assertEquals("es", SubtitleLanguage.normalize("spa"))
        assertEquals("ja", SubtitleLanguage.normalize("jpn"))
    }

    @Test
    fun mapsBibliographicCodes() {
        assertEquals("fr", SubtitleLanguage.normalize("fre"))
        assertEquals("fr", SubtitleLanguage.normalize("fra"))
        assertEquals("de", SubtitleLanguage.normalize("ger"))
        assertEquals("zh", SubtitleLanguage.normalize("chi"))
        assertEquals("nl", SubtitleLanguage.normalize("dut"))
    }

    @Test
    fun dropsRegionAndScriptAndIgnoresCase() {
        assertEquals("pt", SubtitleLanguage.normalize("pt-BR"))
        assertEquals("pt", SubtitleLanguage.normalize("pt_br"))
        assertEquals("zh", SubtitleLanguage.normalize("zh-Hant"))
        assertEquals("en", SubtitleLanguage.normalize(" ENG "))
    }

    @Test
    fun modernizesLegacyCodes() {
        assertEquals("he", SubtitleLanguage.normalize("iw"))
        assertEquals("he", SubtitleLanguage.normalize("heb"))
        assertEquals("id", SubtitleLanguage.normalize("ind"))
    }

    @Test
    fun keepsThreeLetterCodesWithoutTwoLetterForm() {
        assertEquals("fil", SubtitleLanguage.normalize("fil"))
    }

    @Test
    fun unknownOrInvalidIsNull() {
        assertNull(SubtitleLanguage.normalize(null))
        assertNull(SubtitleLanguage.normalize(""))
        assertNull(SubtitleLanguage.normalize("und"))
        assertNull(SubtitleLanguage.normalize("unknown"))
        assertNull(SubtitleLanguage.normalize("e1"))
        assertNull(SubtitleLanguage.normalize("english"))
    }

    @Test
    fun guessesFromTrackTitles() {
        assertEquals("en", SubtitleLanguage.guessFromTitle("English (SDH)"))
        assertEquals("fr", SubtitleLanguage.guessFromTitle("Forced - French"))
        assertEquals("ru", SubtitleLanguage.guessFromTitle("Русский"))
        assertEquals("es", SubtitleLanguage.guessFromTitle("Spanish [Full]"))
        assertEquals("en", SubtitleLanguage.guessFromTitle("eng.srt"))
    }

    @Test
    fun titleGuessIgnoresAmbiguousShortWords() {
        assertNull(SubtitleLanguage.guessFromTitle("Full"))
        assertNull(SubtitleLanguage.guessFromTitle("SDH"))
        assertNull(SubtitleLanguage.guessFromTitle("it"))
        assertNull(SubtitleLanguage.guessFromTitle(null))
    }

    @Test
    fun resolvePrefersTagOverTitle() {
        assertEquals("de", SubtitleLanguage.resolve("ger", "English"))
        assertEquals("en", SubtitleLanguage.resolve(null, "English"))
        assertEquals("en", SubtitleLanguage.resolve("und", "English"))
        assertNull(SubtitleLanguage.resolve(null, "Track 3"))
    }
}
