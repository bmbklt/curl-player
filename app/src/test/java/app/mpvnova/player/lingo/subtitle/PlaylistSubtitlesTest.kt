package app.mpvnova.player.lingo.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistSubtitlesTest {
    private val episodes = listOf(
        "http://127.0.0.1:38249/play.m3u8?k=a&q=1080",
        "http://127.0.0.1:38249/play.m3u8?k=b&q=1080",
        "http://127.0.0.1:38249/play.m3u8?k=c&q=1080",
    )

    @Test
    fun findsThePlayingEpisode() {
        assertEquals(1, PlaylistSubtitles.currentIndex(episodes, "http://127.0.0.1:38249/play.m3u8?k=b&q=1080"))
    }

    @Test
    fun nothingWhenTheLinkIsNotInThePlaylist() {
        assertNull(PlaylistSubtitles.currentIndex(episodes, "http://127.0.0.1:38249/play.m3u8?k=z"))
        assertNull(PlaylistSubtitles.currentIndex(episodes, null))
    }
}
