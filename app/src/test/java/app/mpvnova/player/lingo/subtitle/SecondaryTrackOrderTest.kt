package app.mpvnova.player.lingo.subtitle

import app.mpvnova.player.MPVView
import org.junit.Assert.assertEquals
import org.junit.Test

class SecondaryTrackOrderTest {
    private fun entry(id: Int, title: String, forced: Boolean = false) =
        MPVView.TrackSnapshotEntry("sub", id, title, "ru", forced, "subrip", false, null, false)

    @Test
    fun forcedTracksComeLast() {
        val tracks = (1..4).map { MPVView.Track(it, "#$it") }
        val snapshot = listOf(entry(1, "Russian (Forced)"), entry(2, "Russian"), entry(3, "", forced = true), entry(4, "English"))
        assertEquals(listOf(2, 4, 1, 3), tracks.forcedLast(snapshot).map { it.mpvId })
    }
}
