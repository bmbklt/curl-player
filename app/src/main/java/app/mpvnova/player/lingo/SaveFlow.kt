package app.mpvnova.player.lingo

import android.database.SQLException
import android.util.Log
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.R
import app.mpvnova.player.lingo.anki.AnkiDroidExporter
import app.mpvnova.player.lingo.anki.ExportResult
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.lingo.store.LearningStore
import app.mpvnova.player.lingo.store.LingoDb
import app.mpvnova.player.lingo.store.SaveOutcome
import app.mpvnova.player.lingo.store.SavedTerm
import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine
import app.mpvnova.player.lingo.translate.LookupResult
import app.mpvnova.player.mpvGetPropertyString
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToLong

/**
 * Save: store the shown lookup on the device, then add it to AnkiDroid. Asks once per
 * session for AnkiDroid access; words saved without it are added on the next [exportPending]
 * (run whenever the player resumes, e.g. right after the permission dialog).
 */
internal class SaveFlow(
    private val activity: MPVActivity,
    private val db: Lazy<LingoDb>,
    private val settings: Lazy<LingoSettings>,
    /** Offers to install AnkiDroid (once per player session, see [onSaved]). */
    private val offerAnkiInstall: () -> Unit,
    /** Shows a short status under the shown lookup. */
    private val showNote: (CharSequence) -> Unit,
) {
    private val exporter by lazy { AnkiDroidExporter(activity, settings.value) }
    private val store by lazy { LearningStore(db.value, exporter) }

    /** One thread: saves and exports run in order and never race each other. */
    private val worker: Lazy<ExecutorService> = lazy { Executors.newSingleThreadExecutor() }

    private var askedForPermission = false
    private var offeredInstall = false

    /** A card went to AnkiDroid while this player was open (main thread only). */
    private var addedToAnki = false

    fun save(result: LookupResult, line: SubtitleTrackLine) {
        val positionMs = line.startSec?.let { (it * MS_PER_SECOND).roundToLong() }
        val term = SavedTerm.from(result, mediaTitle(), positionMs, System.currentTimeMillis()) ?: return
        showNote(activity.getString(R.string.lingo_saving))
        worker.value.execute {
            val outcome = try {
                store.save(term)
            } catch (e: SQLException) {
                Log.w(TAG, "saving \"${term.term}\" failed", e)
                null
            }
            if (BuildConfig.DEBUG) Log.d(TAG, "saved \"${term.term}\" (${term.selection}): $outcome")
            activity.runOnUiThread { onSaved(outcome) }
        }
    }

    /** Sends words saved while AnkiDroid was unreachable. Cheap when there is nothing to do. */
    fun exportPending() {
        if (!settings.value.ankiEnabled || !exporter.isInstalled() || !exporter.hasPermission()) return
        worker.value.execute {
            val added = try {
                store.exportPending()
            } catch (e: SQLException) {
                Log.w(TAG, "exporting pending words failed", e)
                0
            }
            if (BuildConfig.DEBUG) Log.d(TAG, "exported $added pending word(s)")
            if (added > 0) {
                activity.runOnUiThread {
                    addedToAnki = true
                    showNote(activity.getString(R.string.lingo_pending_exported, added))
                }
            }
        }
    }

    /** Leaving the player: let AnkiDroid sync the new cards if the setting asks for it. */
    fun syncIfWanted() {
        if (addedToAnki && settings.value.ankiEnabled && settings.value.ankiSyncOnExit) {
            AnkiDroidExporter.requestSync(activity.applicationContext)
        }
    }

    fun onDestroy() {
        if (worker.isInitialized()) worker.value.shutdown()
    }

    private fun onSaved(outcome: SaveOutcome?) {
        val export = outcome?.export
        val text = when {
            outcome == null -> activity.getString(R.string.lingo_save_failed)
            export == null -> activity.getString(R.string.lingo_already_saved_in_anki)
            export is ExportResult.Added -> {
                addedToAnki = true
                activity.getString(R.string.lingo_saved_to_anki, export.deck)
            }
            export is ExportResult.Disabled -> activity.getString(R.string.lingo_saved_on_device)
            export is ExportResult.NotInstalled -> {
                if (!offeredInstall) {
                    offeredInstall = true
                    offerAnkiInstall()
                }
                activity.getString(R.string.lingo_saved_no_ankidroid)
            }
            export is ExportResult.NoPermission -> {
                requestAnkiPermission()
                activity.getString(R.string.lingo_saved_no_permission)
            }
            export is ExportResult.Failed -> activity.getString(R.string.lingo_saved_anki_failed, export.reason)
            else -> activity.getString(R.string.lingo_save_failed)
        }
        showNote(text)
    }

    private fun requestAnkiPermission() {
        if (askedForPermission) return
        askedForPermission = true
        activity.requestPermissions(arrayOf(AnkiDroidExporter.PERMISSION), REQUEST_ANKI_PERMISSION)
    }

    private fun mediaTitle(): String? =
        activity.currentVideoTitle?.takeIf { it.isNotBlank() } ?: mpvGetPropertyString("media-title")

    private companion object {
        const val TAG = "Lingo"
        const val MS_PER_SECOND = 1000.0

        /** Not handled by MPVActivity: the result arrives as onResume -> [exportPending]. */
        const val REQUEST_ANKI_PERMISSION = 0x4C49 // "LI"
    }
}
