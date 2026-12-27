package app.mpvnova.player.lingo.launch

import android.content.Intent

/** What Curl Player takes from the app that opens a video, beyond what mpvNova reads itself. */
internal object LaunchExtras {
    const val EXTRA_QUALITIES = "app.mpvnova.player.lingo.QUALITIES"

    /** DDD Player's contract (LampaX): the answer's position and duration are Long, not Int. */
    private const val DDD_PROGRESS = "return_progress"

    /** From the launching app's intent to the player's: only what is used, checked. */
    fun copy(source: Intent, target: Intent) {
        val sent = runCatching { source.getStringArrayExtra(StreamHeaders.EXTRA) }.getOrNull() ?: return
        val headers = StreamHeaders.parse(sent)
        if (headers.isNotEmpty()) target.putExtra(StreamHeaders.EXTRA, StreamHeaders.flatten(headers))
        StreamQualities.json(sent)?.let { target.putExtra(EXTRA_QUALITIES, it) }
    }

    /** Rewrites the player's answer for launchers that read it the DDD way. */
    fun adaptResult(launch: Intent, result: Intent) {
        if (!launch.hasExtra(DDD_PROGRESS)) return
        for (key in listOf("position", "duration")) {
            if (result.hasExtra("extra_$key")) result.putExtra(key, result.getLongExtra("extra_$key", 0))
        }
    }
}
