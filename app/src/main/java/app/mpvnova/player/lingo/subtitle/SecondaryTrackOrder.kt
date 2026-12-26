package app.mpvnova.player.lingo.subtitle

import app.mpvnova.player.MPVView

/**
 * Order in which the second subtitle is offered: forced tracks last. They only translate signs
 * and the odd foreign line, so as a second subtitle they look as if nothing were shown.
 */
internal fun List<MPVView.Track>.forcedLast(snapshot: List<MPVView.TrackSnapshotEntry>): List<MPVView.Track> {
    val forced = snapshot.filter { it.type == "sub" && it.isForced() }.mapTo(HashSet()) { it.id }
    return sortedBy { it.mpvId in forced }
}

private fun MPVView.TrackSnapshotEntry.isForced() = forced || title.contains("forced", ignoreCase = true)
