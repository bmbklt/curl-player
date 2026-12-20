package app.mpvnova.player.lingo.subtitle

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTextTest {
    @Test
    fun emptyOrNullBecomesEmpty() {
        assertEquals("", SubtitleText.clean(null))
        assertEquals("", SubtitleText.clean(""))
        assertEquals("", SubtitleText.clean(" \n \r\n "))
    }

    @Test
    fun keepsLineBreaksButTrimsAndCollapsesSpaces() {
        assertEquals(
            "I don't know.\n- Where were you?",
            SubtitleText.clean("  I don't   know. \r\n\r\n - Where were\u00A0you?  "),
        )
    }

    @Test
    fun stripsLeftoverAssAndHtmlFormatting() {
        assertEquals(
            "Get away with it\nnow",
            SubtitleText.clean("{\\an8}{\\i1}Get away{\\i0} with <i>it</i>\\Nnow"),
        )
        assertEquals("hard space", SubtitleText.clean("hard\\hspace"))
    }

    @Test
    fun keepsAngleBracketsThatAreNotTags() {
        assertEquals("3 < 5 and 7 > 2", SubtitleText.clean("3 < 5 and 7 > 2"))
    }

    @Test
    fun singleLineJoinsWithSpaces() {
        assertEquals("one two", SubtitleText.singleLine("one\ntwo"))
    }
}
