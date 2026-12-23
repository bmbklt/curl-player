package app.mpvnova.player.lingo.anki

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaTagsTest {
    @Test
    fun seriesTitlesGiveShowAndEpisode() {
        assertEquals(listOf("Друзья", "Друзья::S01E01"), MediaTags.tags("Друзья · S1 E1"))
        assertEquals(listOf("Shetland", "Shetland::S07E01"), MediaTags.tags("Shetland S07E01"))
        assertEquals(listOf("Friends", "Friends::S02E14"), MediaTags.tags("Friends.S02E14.1080p.WEB.mkv"))
        assertEquals(listOf("The_Office", "The_Office::S03E10"), MediaTags.tags("The Office - 3x10 - A Benihana Christmas"))
    }

    @Test
    fun filmsGiveTheirTitle() {
        assertEquals(listOf("Человек-паук:_Новый_день"), MediaTags.tags("Человек-паук: Новый день"))
        assertEquals(listOf("Inception"), MediaTags.tags("Inception.mkv"))
    }

    @Test
    fun nothingUsable() {
        assertEquals(emptyList<String>(), MediaTags.tags(null))
        assertEquals(emptyList<String>(), MediaTags.tags("  "))
        assertEquals(emptyList<String>(), MediaTags.tags("S01E02"))
    }

    @Test
    fun tagsHaveNoSpacesQuotesOrSubTagMarkers() {
        assertEquals(listOf("Doctor_Who:_Flux"), MediaTags.tags("Doctor Who:: \"Flux\""))
    }
}
