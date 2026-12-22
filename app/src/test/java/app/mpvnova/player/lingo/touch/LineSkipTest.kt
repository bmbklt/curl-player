package app.mpvnova.player.lingo.touch

import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine
import org.junit.Assert.assertEquals
import org.junit.Test

class LineSkipTest {
    private val line = SubtitleTrackLine("Don't blow it now.", startSec = 10.0, endSec = 14.0)
    private val none = SubtitleTrackLine()

    @Test
    fun forwardGoesToTheNextLine() {
        assertEquals(SkipAction.SubSeek(1), LineSkip.decide(SkipDirection.FORWARD, 12.0, line, hasSubtitles = true))
        assertEquals(SkipAction.SubSeek(1), LineSkip.decide(SkipDirection.FORWARD, 20.0, none, hasSubtitles = true))
    }

    @Test
    fun backWellIntoALineReplaysIt() {
        assertEquals(SkipAction.SubSeek(0), LineSkip.decide(SkipDirection.BACK, 12.5, line, hasSubtitles = true))
    }

    @Test
    fun backAtTheStartOfALineGoesToThePreviousOne() {
        assertEquals(SkipAction.SubSeek(-1), LineSkip.decide(SkipDirection.BACK, 10.4, line, hasSubtitles = true))
        // Start reported a hair after the position.
        assertEquals(SkipAction.SubSeek(-1), LineSkip.decide(SkipDirection.BACK, 9.95, line, hasSubtitles = true))
    }

    @Test
    fun backBetweenLinesGoesToThePreviousOne() {
        assertEquals(SkipAction.SubSeek(-1), LineSkip.decide(SkipDirection.BACK, 16.0, none, hasSubtitles = true))
        // A line whose end has passed but is still in the snapshot.
        assertEquals(SkipAction.SubSeek(-1), LineSkip.decide(SkipDirection.BACK, 15.0, line, hasSubtitles = true))
    }

    @Test
    fun repeatedBackTapsKeepGoingBack() {
        val action = LineSkip.decide(SkipDirection.BACK, 12.5, line, hasSubtitles = true, continuingBack = true)
        assertEquals(SkipAction.SubSeek(-1), action)
    }

    @Test
    fun withoutSubtitlesItSeeksTenSeconds() {
        assertEquals(SkipAction.Seek(-10.0), LineSkip.decide(SkipDirection.BACK, 30.0, none, hasSubtitles = false))
        assertEquals(SkipAction.Seek(10.0), LineSkip.decide(SkipDirection.FORWARD, 30.0, none, hasSubtitles = false))
    }

    @Test
    fun unknownPositionGoesToThePreviousLine() {
        assertEquals(SkipAction.SubSeek(-1), LineSkip.decide(SkipDirection.BACK, null, line, hasSubtitles = true))
    }
}
