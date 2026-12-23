package app.mpvnova.player.lingo.anki

import org.junit.Assert.assertEquals
import org.junit.Test

class PronunciationAudioTest {
    @Test
    fun fileNamesAreSafeAndStable() {
        assertEquals("lingo_en_blow.mp3", PronunciationAudio.fileName("Blow", "en"))
        assertEquals("lingo_en_get_away_with.mp3", PronunciationAudio.fileName("get away with!", "en"))
        assertEquals("lingo_fr_ça_va.mp3", PronunciationAudio.fileName("Ça va", "fr"))
        assertEquals("lingo_en_term.mp3", PronunciationAudio.fileName("?!", "en"))
    }
}
