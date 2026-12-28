package app.mpvnova.player.lingo.youtube

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class YouTubeHistoryTest {
    private val values = HashMap<String, String?>()
    private val history = YouTubeHistory(preferences())

    private fun preferences(): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        editor = proxy { name, args ->
            if (name == "putString") values[args[0] as String] = args[1] as String?
            if (name == "putString") editor else null
        }
        return proxy { name, args -> if (name == "edit") editor else values[args[0] as String] }
    }

    private inline fun <reified T> proxy(crossinline call: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T

    private fun video(id: String) = YouTubeVideo(id, "Title $id", "Channel", 60, 1_000, "https://i/$id")

    @Test
    fun `keeps the last searches once each, newest first`() {
        listOf("cats", "dogs", "Cats").forEach(history::addSearch)
        assertEquals(listOf("Cats", "dogs"), history.searches())
        history.removeSearch("dogs")
        assertEquals(listOf("Cats"), history.searches())
        repeat(20) { history.addSearch("q$it") }
        assertEquals(10, history.searches().size)
    }

    @Test
    fun `keeps watched videos with their position`() {
        history.save(video("a"), 5_000)
        history.save(video("b").copy(publishedAtMs = null, thumbnail = null), 0)
        history.save(video("a"), 9_000)
        assertEquals(
            listOf(WatchedVideo(video("a"), 9_000), WatchedVideo(YouTubeVideo("b", "Title b", "Channel", 60), 0)),
            history.watched(),
        )
        assertEquals(9_000, history.position("a"))
        assertEquals(0, history.position("unknown"))
        history.removeWatched("a")
        assertEquals(listOf("b"), history.watched().map { it.video.id })
    }

    @Test
    fun `broken data counts as empty`() {
        values["watched"] = "{"
        assertEquals(emptyList<WatchedVideo>(), history.watched())
    }
}
