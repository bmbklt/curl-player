package app.mpvnova.player.lingo.youtube

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class CaptionPauseTest {
    private val values = HashMap<String, Any?>()
    private var network = "home"
    private var minute = 1_000L
    private val pause = CaptionPause(preferences(), { network }, { minute * 60_000 })

    private fun preferences(): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        editor = proxy { name, args ->
            if (name.startsWith("put")) values[args[0] as String] = args[1]
            if (name == "remove") values.remove(args[0])
            if (name == "apply") null else editor
        }
        return proxy { name, args ->
            when (name) {
                "edit" -> editor
                "contains" -> args[0] in values
                else -> values[args[0] as String] ?: args[1]
            }
        }
    }

    private inline fun <reified T> proxy(crossinline call: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T

    private fun remaining() = pause.remainingMs() / 60_000

    @Test
    fun `waits longer after every refusal, an hour at most`() {
        assertEquals(0, remaining())
        val waits = List(7) {
            pause.refused()
            remaining().also { minute += it }
        }
        assertEquals(listOf(5L, 10L, 20L, 40L, 60L, 60L, 60L), waits)
        assertEquals(0, remaining())
    }

    @Test
    fun `counts down and starts over once captions came`() {
        pause.refused()
        minute += 2
        assertEquals(3, remaining())
        minute += 3
        pause.refused()
        assertEquals(10, remaining())
        pause.worked()
        assertEquals(0, remaining())
        pause.refused()
        assertEquals(5, remaining())
    }

    @Test
    fun `another network has its own limit`() {
        pause.refused()
        pause.refused()
        network = "mobile"
        assertEquals(0, remaining())
        pause.refused()
        assertEquals(5, remaining())
    }

    @Test
    fun `a clock moved back doesn't make the pause longer`() {
        pause.refused()
        minute -= 500
        assertEquals(5, remaining())
    }
}
