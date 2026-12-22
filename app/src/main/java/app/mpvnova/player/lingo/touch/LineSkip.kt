package app.mpvnova.player.lingo.touch

import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine

enum class SkipDirection { BACK, FORWARD }

/** What a double tap on the side of the video does. */
sealed interface SkipAction {
    /** mpv `sub-seek`: 0 = start of the current line, -1 = previous line, 1 = next line. */
    data class SubSeek(val lines: Int) : SkipAction

    /** Plain relative seek, for videos without subtitles. */
    data class Seek(val seconds: Double) : SkipAction
}

/**
 * Double tap left / right, as in language-learning players: step by subtitle lines instead
 * of a fixed number of seconds.
 *
 * Back works like "previous track" in a music player: well into a line it first replays
 * that line from its start; at the start of a line (or between lines, or on a repeated
 * tap) it goes to the previous line. Without subtitles it falls back to 10 s seeks, the
 * usual double-tap behaviour of video players.
 */
object LineSkip {
    /** Seconds into a line after which Back replays it instead of going to the previous one. */
    const val REPLAY_AFTER_SEC = 1.0

    /** Seek step when there are no subtitles. */
    const val SEEK_SEC = 10.0

    /** Tolerance for a line whose start is reported just after the playback position. */
    private const val START_SLACK_SEC = 0.1

    fun decide(
        direction: SkipDirection,
        positionSec: Double?,
        line: SubtitleTrackLine,
        hasSubtitles: Boolean,
        /** True when the previous tap of this streak already went back. */
        continuingBack: Boolean = false,
    ): SkipAction {
        if (!hasSubtitles) return SkipAction.Seek(if (direction == SkipDirection.BACK) -SEEK_SEC else SEEK_SEC)
        if (direction == SkipDirection.FORWARD) return SkipAction.SubSeek(1)
        if (continuingBack) return SkipAction.SubSeek(-1)
        val start = line.startSec
        val end = line.endSec
        val onLine = !line.isEmpty && start != null && positionSec != null &&
            positionSec >= start - START_SLACK_SEC && (end == null || positionSec <= end)
        val intoLine = if (onLine) positionSec!! - start!! else 0.0
        return SkipAction.SubSeek(if (intoLine > REPLAY_AFTER_SEC) 0 else -1)
    }
}
