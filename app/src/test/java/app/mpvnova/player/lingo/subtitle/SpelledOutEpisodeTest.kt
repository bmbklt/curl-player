package app.mpvnova.player.lingo.subtitle

import app.mpvnova.player.OpenSubtitlesQuery
import app.mpvnova.player.lingo.subtitle.SpelledOutEpisode.Parts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpelledOutEpisodeTest {
    @Test
    fun readsTheEpisodeInAnyLanguage() {
        assertEquals(Parts("Гарри Поттер", 1, 1), SpelledOutEpisode.parse("Гарри Поттер - Сезон 1 - Серия 1"))
        assertEquals(Parts("Friends", 10, 17), SpelledOutEpisode.parse("Friends, Season 10, Episode 17"))
        assertEquals(Parts("Dark", 2, 8), SpelledOutEpisode.parse("Dark (Staffel 2 Folge 8)"))
        assertEquals(Parts("9-1-1", 3, 4), SpelledOutEpisode.parse("9-1-1 - Сезон 3 - Серия 4"))
    }

    @Test
    fun filmsStayFilms() {
        for (title in listOf("Дюна: Часть 2", "Шрэк 2", "Гарри Поттер и Дары Смерти: Часть 1", "Люди Икс: Начало. Росомаха", "1917", "")) {
            assertNull(title, SpelledOutEpisode.parse(title))
        }
    }

    @Test
    fun knownEpisodeIsKept() {
        val known = OpenSubtitlesQuery("Friends", "en", 2, 3)
        assertEquals(known, known.withSpelledOutEpisode())
        assertEquals(
            OpenSubtitlesQuery("Друзья", "en", 1, 2),
            OpenSubtitlesQuery("Друзья - Сезон 1 - Серия 2", "en", null, null).withSpelledOutEpisode(),
        )
    }
}
