package app.mpvnova.player.lingo.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectVideoPolicyTest {
    private val uhdOnOldBox = DirectVideoCandidate(
        "hevc", 3840, 2160, 0, hasVideoFilters = false, glEsVersion = 0x20000, hasHardwareDecoder = true,
    )

    @Test
    fun onlyLargeVideoOnOldGpus() {
        assertTrue(DirectVideoPolicy.shouldUse(uhdOnOldBox))
        assertTrue(DirectVideoPolicy.shouldUse(uhdOnOldBox.copy(height = 1600)))
        assertFalse(DirectVideoPolicy.shouldUse(uhdOnOldBox.copy(width = 1920, height = 1080)))
        assertFalse(DirectVideoPolicy.shouldUse(uhdOnOldBox.copy(glEsVersion = 0x30001)))
    }

    @Test
    fun notWhenTheGpuIsNeeded() {
        assertFalse(DirectVideoPolicy.shouldUse(uhdOnOldBox.copy(rotation = 90)))
        assertFalse(DirectVideoPolicy.shouldUse(uhdOnOldBox.copy(hasVideoFilters = true)))
        assertFalse(DirectVideoPolicy.shouldUse(uhdOnOldBox.copy(codec = "mpeg2video")))
        assertFalse(DirectVideoPolicy.shouldUse(uhdOnOldBox.copy(codec = "av1", hasHardwareDecoder = false)))
    }

    @Test
    fun softwareDecodersAreToldByName() {
        assertTrue(HardwareDecoders.isHardwareName("OMX.amlogic.hevc.decoder.awesome"))
        assertFalse(HardwareDecoders.isHardwareName("OMX.google.h264.decoder"))
        assertFalse(HardwareDecoders.isHardwareName("c2.android.av1.decoder"))
    }

    @Test
    fun surfaceKeepsTheAspectRatio() {
        assertEquals(1920 to 1080, DirectVideoPolicy.fit(1920, 1080, 16.0 / 9))
        assertEquals(1920 to 800, DirectVideoPolicy.fit(1920, 1080, 2.4))
        assertEquals(1440 to 1080, DirectVideoPolicy.fit(1920, 1080, 4.0 / 3))
        assertEquals(1920 to 1080, DirectVideoPolicy.fit(1920, 1080, 0.0))
    }
}
