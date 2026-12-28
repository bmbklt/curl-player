package app.mpvnova.player.lingo.youtube

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import androidx.core.content.edit

/**
 * YouTube limits captions for a whole network at once. After a refusal nobody asks again until the
 * pause is over, whichever video is opened: asking during it would only make it last longer.
 */
internal class CaptionPause(
    private val preferences: SharedPreferences,
    private val network: () -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** 0: captions may be asked for. Another network has its own limit. */
    fun remainingMs(): Long {
        if (preferences.getString(KEY_NETWORK, null) != network()) return 0
        val length = length(preferences.getInt(KEY_REFUSALS, 0))
        // The upper bound is for a clock that was moved back.
        return (preferences.getLong(KEY_SINCE, 0) + length - now()).coerceIn(0, length)
    }

    fun refused() {
        val here = network()
        val before = if (preferences.getString(KEY_NETWORK, null) == here) preferences.getInt(KEY_REFUSALS, 0) else 0
        preferences.edit {
            putString(KEY_NETWORK, here)
            putInt(KEY_REFUSALS, before + 1)
            putLong(KEY_SINCE, now())
        }
    }

    fun worked() {
        if (!preferences.contains(KEY_NETWORK)) return
        preferences.edit {
            remove(KEY_NETWORK)
            remove(KEY_REFUSALS)
            remove(KEY_SINCE)
        }
    }

    /** 5, 10, 20, 40 minutes, then an hour each time. */
    private fun length(refusals: Int): Long =
        if (refusals <= 0) 0
        else (FIRST_MS shl (refusals - 1).coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(LONGEST_MS)

    companion object {
        private const val KEY_NETWORK = "captions_refused_network"
        private const val KEY_REFUSALS = "captions_refusals"
        private const val KEY_SINCE = "captions_refused_at"
        private const val FIRST_MS = 5 * 60_000L
        private const val LONGEST_MS = 60 * 60_000L
        private const val MAX_DOUBLINGS = 4

        fun of(context: Context): CaptionPause {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            return CaptionPause(
                context.getSharedPreferences(YouTubeHistory.FILE, Context.MODE_PRIVATE),
                // A new number after every reconnection: then one early try is fine.
                network = { connectivity.activeNetwork?.toString().orEmpty() },
            )
        }
    }
}
