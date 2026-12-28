package app.mpvnova.player.lingo.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionsTest {
    private fun srt(vararg cues: String) = cues.withIndex().joinToString("") { "${it.index + 1}\n${it.value}\n\n" }

    @Test
    fun `keeps the lines people wrote`() {
        val json = """{"events":[
            {"tStartMs":500,"dDurationMs":1500,"segs":[{"utf8":"these questions,\nand you"}]},
            {"tStartMs":3661001,"dDurationMs":1000,"segs":[{"utf8":"Thank you."}]},
            {"tStartMs":3663000,"dDurationMs":1000,"segs":[{"utf8":" \n"}]}]}"""
        assertEquals(
            srt(
                "00:00:00,500 --> 00:00:02,000\nthese questions,\nand you",
                "01:01:01,001 --> 01:01:02,001\nThank you.",
            ),
            Captions.toSrt(json, automatic = false),
        )
    }

    @Test
    fun `joins overlapping automatic captions into sentences`() {
        val json = """{"events":[
            {"tStartMs":0,"dDurationMs":9000,"id":1,"wpWinPosId":1},
            {"tStartMs":1000,"dDurationMs":4000,"segs":[{"utf8":"you"},{"utf8":" might","tOffsetMs":200},{"utf8":" learn","tOffsetMs":500}]},
            {"tStartMs":2000,"dDurationMs":3000,"aAppend":1,"segs":[{"utf8":"\n"}]},
            {"tStartMs":2010,"dDurationMs":4000,"segs":[{"utf8":"something."},{"utf8":" Thank","tOffsetMs":990},{"utf8":" you.","tOffsetMs":1300}]}]}"""
        assertEquals(
            srt(
                "00:00:01,000 --> 00:00:03,000\nyou might learn something.",
                "00:00:03,000 --> 00:00:05,310\nThank you.",
            ),
            Captions.toSrt(json, automatic = true),
        )
    }

    @Test
    fun `splits captions without punctuation by length and wraps long ones`() {
        val words = (0 until 40).joinToString(",") { """{"utf8":" word$it","tOffsetMs":${it * 300}}""" }
        val text = Captions.toSrt("""{"events":[{"tStartMs":0,"segs":[$words]}]}""", automatic = true)
        val cues = text.trim().split("\n\n").map { it.lines().drop(2) }
        assertEquals((0 until 40).map { "word$it" }, cues.flatten().flatMap { it.split(' ') })
        assertEquals(true, cues.all { cue -> cue.size <= 2 && cue.all { it.length <= 48 } })
    }

    @Test
    fun `a new speaker starts a new line`() {
        val json = """{"events":[{"tStartMs":0,"segs":[{"utf8":"yes"},{"utf8":" >> no","tOffsetMs":400}]}]}"""
        assertEquals(
            srt("00:00:00,000 --> 00:00:00,400\nyes", "00:00:00,400 --> 00:00:02,400\nno"),
            Captions.toSrt(json, automatic = true),
        )
    }

    @Test
    fun `no events give no subtitles`() = assertEquals("", Captions.toSrt("{}", automatic = true))
}
