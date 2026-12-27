package app.mpvnova.player.lingo.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamHeadersTest {
    @Test
    fun keepsOnlyWhatServersNeed() {
        val sent = arrayOf(
            "User-Agent", "Mozilla/5.0 (KHTML, like Gecko)",
            "X-DDD-Quality", "[]",
            "Host", "example.org",
            "Bad name", "x",
            "Origin", "https://example.org",
            "X-Broken", "a\r\nInjected: b",
            "Last",
        )
        val expected = mapOf("User-Agent" to "Mozilla/5.0 (KHTML, like Gecko)", "Origin" to "https://example.org")
        assertEquals(expected, StreamHeaders.parse(sent))
        assertEquals(expected, StreamHeaders.parse(StreamHeaders.flatten(expected)))
        assertTrue(StreamHeaders.parse(null).isEmpty())
    }

    @Test
    fun becomesMpvOptions() {
        val options = StreamHeaders.mpvOptions(
            linkedMapOf("user-agent" to "A, b", "Referer" to "https://e.org/", "Accept" to "a,b", "Origin" to "https://e.org"),
        )
        assertEquals("A, b", options["user-agent"])
        assertEquals("https://e.org/", options["referrer"])
        assertEquals("Accept: a\\,b,Origin: https://e.org", options["http-header-fields"])
        assertTrue(options.keys.all { it in StreamHeaders.OPTIONS })
        assertTrue(StreamHeaders.mpvOptions(emptyMap()).isEmpty())
    }
}
