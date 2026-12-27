package app.mpvnova.player.lingo.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamQualitiesTest {
    private val json = """[{"name":"4K","url":"http://e.org/4"},{"name":"2K","url":"http://e.org/2"},
        {"name":"1080p Ultra","url":"http://e.org/1"},{"name":"720p","url":"http://e.org/7"},
        {"name":"Auto","url":"http://e.org/a"},{"name":"480p","url":"file:///x"}]"""
    private val qualities = StreamQualities.parse(json)

    @Test
    fun readsTheListFromTheHeaders() {
        assertEquals(json, StreamQualities.json(arrayOf("User-Agent", "X-DDD-Quality", "x-ddd-quality", json)))
        assertNull(StreamQualities.json(arrayOf("User-Agent", "A")))
        assertNull(StreamQualities.json(null))
        assertEquals(listOf(2160, 1440, 1080, 720, null), qualities.map { it.height })
        assertTrue(StreamQualities.parse("no json").isEmpty())
    }

    @Test
    fun picksTheBestLowerOne() {
        assertEquals("http://e.org/1", StreamQualities.lower(qualities, "http://e.org/4", 1080)?.url)
        assertEquals("http://e.org/1", StreamQualities.lower(qualities, "http://e.org/other", 1080)?.url)
        assertEquals("http://e.org/7", StreamQualities.lower(qualities, "http://e.org/1", 1080)?.url)
        assertNull(StreamQualities.lower(qualities, "http://e.org/7", 1080))
    }
}
