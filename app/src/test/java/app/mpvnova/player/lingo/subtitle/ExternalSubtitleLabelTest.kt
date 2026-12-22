package app.mpvnova.player.lingo.subtitle

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalSubtitleLabelTest {
    private val tokenUrl = "https://host.example/sub/?token=xxrfdre,label=English SDH"

    @Test
    fun usesTheNameTheLaunchingAppGave() {
        assertEquals("English SDH", ExternalSubtitleLabel.title("English SDH", tokenUrl))
        assertEquals("Русские", ExternalSubtitleLabel.title("  Русские ", "https://host.example/a.srt"))
    }

    @Test
    fun takesTheLabelOutOfALinkLikeName() {
        assertEquals("English SDH", ExternalSubtitleLabel.title("?token=xxrfdre,label=English SDH", tokenUrl))
        assertEquals("Russian", ExternalSubtitleLabel.title("https://h.example/s?label=Russian&token=1", tokenUrl))
    }

    @Test
    fun withoutANameTakesTheLabelFromTheUrl() {
        assertEquals("English SDH", ExternalSubtitleLabel.title(null, tokenUrl))
        assertEquals("English SDH", ExternalSubtitleLabel.title("", tokenUrl))
        assertEquals("Forced", ExternalSubtitleLabel.title(null, "https://h.example/s.vtt?label=Forced%20"))
    }

    @Test
    fun otherwiseUsesTheFileNameWithoutQueryOrExtension() {
        assertEquals("Movie.en", ExternalSubtitleLabel.title(null, "https://h.example/subs/Movie.en.srt?token=abc"))
        assertEquals("English SDH", ExternalSubtitleLabel.title(null, "https://h.example/subs/English%20SDH.vtt"))
    }

    @Test
    fun leavesTitleToMpvWhenNothingUsableIsThere() {
        assertNull(ExternalSubtitleLabel.title(null, "https://h.example/subs/?token=abc"))
        assertNull(ExternalSubtitleLabel.title(null, "/storage/emulated/0/Movies/a.srt"))
    }

    @Test
    fun languageComesFromTheTitle() {
        assertEquals("en", ExternalSubtitleLabel.language("English SDH"))
        assertEquals("ru", ExternalSubtitleLabel.language("Русский"))
        assertNull(ExternalSubtitleLabel.language("Forced"))
    }

    @Test
    fun subAddCommandCarriesTitleAndLanguage() {
        assertArrayEquals(
            arrayOf("sub-add", tokenUrl, "select", "English SDH", "en"),
            lingoSubAddCommand(tokenUrl, "select", "?token=xxrfdre,label=English SDH"),
        )
        assertArrayEquals(
            arrayOf("sub-add", "https://h.example/subs/?t=1", "auto"),
            lingoSubAddCommand("https://h.example/subs/?t=1", "auto", null),
        )
    }
}
