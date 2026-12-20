package app.mpvnova.player.lingo.subtitle

import app.mpvnova.player.MpvEvent
import app.mpvnova.player.MpvEventObserver
import app.mpvnova.player.MpvFormat.MPV_FORMAT_DOUBLE
import app.mpvnova.player.MpvFormat.MPV_FORMAT_STRING
import app.mpvnova.player.addMpvObserver
import app.mpvnova.player.mpvGetPropertyDouble
import app.mpvnova.player.mpvGetPropertyString
import app.mpvnova.player.mpvObserveProperty
import app.mpvnova.player.removeMpvObserver

/** The line currently shown for one subtitle track, plus that track's language. */
data class SubtitleTrackLine(
    val text: String = "",
    val startSec: Double? = null,
    val endSec: Double? = null,
    /** ISO 639-1 code when known (see [SubtitleLanguage]), null if unknown or no track. */
    val language: String? = null,
) {
    val isEmpty: Boolean get() = text.isEmpty()
}

/** What is on screen right now: the primary track and mpv's secondary track. */
data class SubtitleSnapshot(
    val primary: SubtitleTrackLine = SubtitleTrackLine(),
    val secondary: SubtitleTrackLine = SubtitleTrackLine(),
) {
    companion object {
        val EMPTY = SubtitleSnapshot()
    }
}

/**
 * Follows the current subtitle lines from mpv.
 *
 * Registers its own property observations, so upstream's observed-property list stays
 * untouched. mpv delivers events on its event thread; [snapshot] is an immutable value
 * that the UI thread can read at any time (e.g. when the user pauses to pick a word).
 */
class SubtitleLineSource(
    /** Called on the mpv event thread after each change, with the previous and new snapshot. */
    private val onChange: ((old: SubtitleSnapshot, new: SubtitleSnapshot) -> Unit)? = null,
) : MpvEventObserver {

    @Volatile
    var snapshot: SubtitleSnapshot = SubtitleSnapshot.EMPTY
        private set

    /** Most recent non-empty primary line, so a lookup still works just after it disappeared. */
    @Volatile
    var lastPrimaryLine: SubtitleTrackLine? = null
        private set

    private val lock = Any()
    private var attached = false

    /**
     * The primary line to pick words from at playback position [positionSec]: the one on
     * screen, or the one that just ended (people often pause right after a line is gone).
     */
    fun lineForLookup(positionSec: Double?): SubtitleTrackLine? {
        val current = snapshot.primary
        if (!current.isEmpty) return current
        return lastPrimaryLine?.takeIf { it.isNear(positionSec) }
    }

    private fun SubtitleTrackLine.isNear(positionSec: Double?): Boolean {
        val start = startSec
        val end = endSec
        if (positionSec == null || start == null || end == null) return false
        return positionSec >= start - LOOKUP_SLACK_SEC && positionSec <= end + LOOKUP_GRACE_SEC
    }

    /** Call once libmpv is initialized. */
    fun attach() {
        synchronized(lock) {
            if (attached) return
            attached = true
        }
        addMpvObserver(this)
        for ((name, format) in OBSERVED_PROPERTIES) mpvObserveProperty(name, format)
        refreshLanguages()
    }

    /** Call before libmpv is destroyed. mpv drops its observations together with the instance. */
    fun detach() {
        synchronized(lock) {
            if (!attached) return
            attached = false
        }
        removeMpvObserver(this)
        snapshot = SubtitleSnapshot.EMPTY
        lastPrimaryLine = null
    }

    // A property became unavailable (e.g. no subtitle track, or no line at this moment).
    override fun eventProperty(property: String) {
        when (property) {
            SUB_TEXT -> updatePrimary { it.copy(text = "", startSec = null, endSec = null) }
            SECONDARY_SUB_TEXT -> updateSecondary { it.copy(text = "", startSec = null, endSec = null) }
            SUB_START -> updatePrimary { it.copy(startSec = null) }
            SUB_END -> updatePrimary { it.copy(endSec = null) }
            SECONDARY_SUB_START -> updateSecondary { it.copy(startSec = null) }
            SECONDARY_SUB_END -> updateSecondary { it.copy(endSec = null) }
            in TRACK_CHANGE_PROPERTIES -> refreshLanguages()
        }
    }

    // mpv reports the text before the matching sub-start/sub-end updates, so read the timing
    // right away; otherwise a new line would briefly carry the previous line's times.
    override fun eventProperty(property: String, value: String) {
        when (property) {
            SUB_TEXT -> {
                val line = lineWithTiming(value, SUB_START, SUB_END)
                updatePrimary { it.copy(text = line.text, startSec = line.startSec, endSec = line.endSec) }
            }
            SECONDARY_SUB_TEXT -> {
                val line = lineWithTiming(value, SECONDARY_SUB_START, SECONDARY_SUB_END)
                updateSecondary { it.copy(text = line.text, startSec = line.startSec, endSec = line.endSec) }
            }
            in TRACK_CHANGE_PROPERTIES -> refreshLanguages()
        }
    }

    private fun lineWithTiming(raw: String, startProperty: String, endProperty: String): SubtitleTrackLine {
        val text = SubtitleText.clean(raw)
        if (text.isEmpty()) return SubtitleTrackLine()
        return SubtitleTrackLine(
            text = text,
            startSec = mpvGetPropertyDouble(startProperty),
            endSec = mpvGetPropertyDouble(endProperty),
        )
    }

    override fun eventProperty(property: String, value: Double) {
        when (property) {
            SUB_START -> updatePrimary { it.copy(startSec = value) }
            SUB_END -> updatePrimary { it.copy(endSec = value) }
            SECONDARY_SUB_START -> updateSecondary { it.copy(startSec = value) }
            SECONDARY_SUB_END -> updateSecondary { it.copy(endSec = value) }
        }
    }

    override fun eventProperty(property: String, value: Long) = Unit

    override fun eventProperty(property: String, value: Boolean) = Unit

    override fun event(eventId: Int) {
        if (eventId == MpvEvent.MPV_EVENT_FILE_LOADED) refreshLanguages()
    }

    /** Re-reads the selected tracks' languages (track switch, new file, track list change). */
    fun refreshLanguages() {
        val primaryLanguage = trackLanguage("sub")
        val secondaryLanguage = trackLanguage("sub2")
        update {
            it.copy(
                primary = it.primary.copy(language = primaryLanguage),
                secondary = it.secondary.copy(language = secondaryLanguage),
            )
        }
    }

    private fun trackLanguage(slot: String): String? = SubtitleLanguage.resolve(
        tag = mpvGetPropertyString("current-tracks/$slot/lang"),
        title = mpvGetPropertyString("current-tracks/$slot/title"),
    )

    private inline fun updatePrimary(crossinline change: (SubtitleTrackLine) -> SubtitleTrackLine) =
        update { it.copy(primary = change(it.primary)) }

    private inline fun updateSecondary(crossinline change: (SubtitleTrackLine) -> SubtitleTrackLine) =
        update { it.copy(secondary = change(it.secondary)) }

    private inline fun update(change: (SubtitleSnapshot) -> SubtitleSnapshot) {
        val old: SubtitleSnapshot
        val new: SubtitleSnapshot
        synchronized(lock) {
            if (!attached) return
            old = snapshot
            new = change(old)
            if (new == old) return
            snapshot = new
            if (!new.primary.isEmpty) lastPrimaryLine = new.primary
        }
        onChange?.invoke(old, new)
    }

    private companion object {
        /** How long after a line ended it can still be picked. */
        const val LOOKUP_GRACE_SEC = 5.0

        /** Tolerance for positions slightly before the line's start (seek rounding). */
        const val LOOKUP_SLACK_SEC = 0.5

        const val SUB_TEXT = "sub-text"
        const val SECONDARY_SUB_TEXT = "secondary-sub-text"
        const val SUB_START = "sub-start"
        const val SUB_END = "sub-end"
        const val SECONDARY_SUB_START = "secondary-sub-start"
        const val SECONDARY_SUB_END = "secondary-sub-end"

        val OBSERVED_PROPERTIES = listOf(
            SUB_TEXT to MPV_FORMAT_STRING,
            SECONDARY_SUB_TEXT to MPV_FORMAT_STRING,
            SUB_START to MPV_FORMAT_DOUBLE,
            SUB_END to MPV_FORMAT_DOUBLE,
            SECONDARY_SUB_START to MPV_FORMAT_DOUBLE,
            SECONDARY_SUB_END to MPV_FORMAT_DOUBLE,
        )

        /** Already observed by upstream MPVView; we only react to them. */
        val TRACK_CHANGE_PROPERTIES = setOf("sid", "secondary-sid", "track-list")
    }
}
