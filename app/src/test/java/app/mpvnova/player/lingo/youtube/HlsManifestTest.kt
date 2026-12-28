package app.mpvnova.player.lingo.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsManifestTest {
    private val manifest = HlsManifest.parse(
        """
        #EXTM3U
        #EXT-X-MEDIA:URI="https://v/low-de",TYPE=AUDIO,GROUP-ID="233",NAME="Deutsch - dubbed",DEFAULT=NO
        #EXT-X-MEDIA:URI="https://v/de",TYPE=AUDIO,GROUP-ID="234",LANGUAGE="de",NAME="Deutsch - dubbed",DEFAULT=NO
        #EXT-X-MEDIA:URI="https://v/en?a=1,2",TYPE=AUDIO,GROUP-ID="234",NAME="English - original",DEFAULT=NO
        #EXT-X-MEDIA:URI="https://v/subs",TYPE=SUBTITLES,GROUP-ID="vtt",LANGUAGE="en",NAME="English"
        #EXT-X-STREAM-INF:BANDWIDTH=100,CODECS="avc1.4D4015,mp4a.40.5",RESOLUTION=426x240,AUDIO="233"
        https://v/240
        #EXT-X-STREAM-INF:BANDWIDTH=900,CODECS="vp09.00.40.08,mp4a.40.2",RESOLUTION=1920x1080,AUDIO="234"
        https://v/1080-vp9
        #EXT-X-STREAM-INF:BANDWIDTH=800,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080,AUDIO="234"
        https://v/1080-avc
        #EXT-X-STREAM-INF:BANDWIDTH=9000,CODECS="vp09.00.50.08,mp4a.40.2",RESOLUTION=3840x2160,AUDIO="234"
        https://v/2160
        """.trimIndent(),
    )

    @Test
    fun `takes the best quality up to the limit, H264 first`() {
        assertEquals("https://v/1080-avc", manifest.video(1080)?.url)
        assertEquals("https://v/1080-avc", manifest.video(1440)?.url)
        assertEquals("https://v/2160", manifest.video(2160)?.url)
        assertEquals("https://v/240", manifest.video(720)?.url)
    }

    @Test
    fun `takes the lowest quality when all are above the limit`() {
        assertEquals("https://v/240", manifest.video(144)?.url)
    }

    @Test
    fun `takes the original sound, not a dubbed one`() {
        assertEquals("https://v/en?a=1,2", manifest.sound(manifest.video(1080)!!)?.url)
    }

    @Test
    fun `takes the default sound when none is marked as original`() {
        val video = HlsManifest.Video("v", 720, "avc1", 1, "a")
        val sounds = listOf(HlsManifest.Sound("1", "a", "One", false), HlsManifest.Sound("2", "a", "Two", true))
        assertEquals("2", HlsManifest(listOf(video), sounds).sound(video)?.url)
    }

    @Test
    fun `anything else gives nothing`() {
        assertNull(HlsManifest.parse("<html>Too many requests</html>").video(1080))
    }
}
