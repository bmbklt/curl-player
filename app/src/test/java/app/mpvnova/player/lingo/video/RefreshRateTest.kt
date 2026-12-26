package app.mpvnova.player.lingo.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshRateTest {
    /** What the Mi Box S reports. */
    private val modes = listOf(60.000004, 59.94006, 50.0, 30.0, 29.97003, 25.0, 24.0, 23.976025)
        .mapIndexed { index, rate -> RefreshMode(index, rate) }

    private fun rateFor(fps: Double) = RefreshRate.pick(modes, fps)?.rate

    @Test
    fun picksTheFastestModeWithEvenFrames() {
        assertEquals(23.976025, rateFor(24000.0 / 1001)!!, 0.0)
        assertEquals(23.976025, rateFor(23.976)!!, 0.0)
        assertEquals(24.0, rateFor(24.0)!!, 0.0)
        assertEquals(50.0, rateFor(25.0)!!, 0.0)
        assertEquals(59.94006, rateFor(30000.0 / 1001)!!, 0.0)
        assertEquals(60.000004, rateFor(60.0)!!, 0.0)
    }

    @Test
    fun leavesTheTvAloneWhenNothingFits() {
        assertNull(rateFor(18.0))
        assertNull(rateFor(0.0))
        assertNull(rateFor(Double.NaN))
        assertNull(RefreshRate.pick(modes.filter { it.rate > 59.99 }, 23.976))
    }
}
