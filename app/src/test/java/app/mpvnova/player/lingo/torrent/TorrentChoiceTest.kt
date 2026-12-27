package app.mpvnova.player.lingo.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentChoiceTest {
    private fun files(vararg paths: String, length: Long = 1_000) =
        paths.mapIndexed { index, path -> TorrentFile(index + 1, path, length) }

    private fun episode(paths: List<TorrentFile>, season: Int, number: Int, name: String? = null) =
        TorrentChoice.pick(TorrentChoice.videos(paths), name, Episode(season, number))?.id

    @Test
    fun onlyRealVideosCount() {
        val files = listOf(
            TorrentFile(1, "Film/Film.mkv", 9_000),
            TorrentFile(2, "Film/Sample/film-sample.mkv", 60),
            TorrentFile(3, "Film/Film.srt", 5),
            TorrentFile(4, "Film/cover.jpg", 5),
        )
        assertEquals(listOf(1), TorrentChoice.videos(files).map { it.id })
        assertEquals(1, TorrentChoice.pick(TorrentChoice.videos(files), "Another Name", null)?.id)
    }

    @Test
    fun theNamedFileWins() {
        val files = files("S/a.mkv", "S/b.mkv", "S/c.mkv")
        assertEquals(2, TorrentChoice.pick(files, "B.mkv", null)?.id)
        assertEquals(3, TorrentChoice.pick(files, "Pack/c.mkv", Episode(1, 1))?.id)
    }

    @Test
    fun aFilmIsTheFileMostOfTheTorrentIsMadeOf() {
        val film = listOf(TorrentFile(1, "extras.mkv", 2_000), TorrentFile(2, "film.mkv", 9_000))
        assertEquals(2, TorrentChoice.pick(film, null, null)?.id)
        assertNull(TorrentChoice.pick(files("one.mkv", "two.mkv"), null, null))
    }

    @Test
    fun marksOfSeasonAndEpisode() {
        val files = files(
            "Show/Show.S01E01-E02.1080p.mkv", "Show/Show.S01E03.1080p.mkv",
            "Show/Show.S02E03.x264.mkv", "Show/show s2 e12.mkv",
        )
        assertEquals(1, episode(files, 1, 2))
        assertEquals(2, episode(files, 1, 3, name = "Show.COMPLETE.1080p"))
        assertEquals(3, episode(files, 2, 3))
        assertEquals(4, episode(files, 2, 12))
        assertNull(episode(files, 3, 1))
        assertEquals(2, episode(files("Show 1x01.avi", "Show 1x02.avi"), 1, 2))
    }

    @Test
    fun aResolutionAfterTheEpisodeIsNotARange() {
        assertEquals(1, episode(files("Show.S01E01-1080p.mkv", "Show.S01E02-1080p.mkv"), 1, 1))
        assertEquals(2, episode(files("Show.S01E01-720.mkv", "Show.S01E02-720.mkv"), 1, 2))
        assertEquals(1, episode(files("Show.S01E01-03.mkv", "Show.S01E04-06.mkv"), 1, 3))
    }

    @Test
    fun plainNumbersInAnyLanguage() {
        val anime = files("[Group] Show 2 - 01 [1080p][A1B2C3D4].mkv", "[Group] Show 2 - 02 [1080p][11223344].mkv")
        assertEquals(2, episode(anime, 1, 2))
        assertEquals(1, episode(files("Серия 1.mp4", "Серия 2.mp4"), 1, 1))
        assertNull(episode(anime, 1, 14))
    }

    @Test
    fun seasonsInFolders() {
        val files = files("Show/Season 1/01.mkv", "Show/Season 1/02.mkv", "Show/Season 2/01.mkv", "Show/Season 2/02.mkv")
        assertEquals(4, episode(files, 2, 2))
        assertNull(episode(files, 3, 2))
    }
}
