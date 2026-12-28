package app.mpvnova.player.lingo

import android.content.pm.PackageManager
import android.util.Log
import android.view.KeyEvent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.MpvEvent
import app.mpvnova.player.MpvEventObserver
import app.mpvnova.player.addMpvObserver
import app.mpvnova.player.applyPlayerUiCustomization
import app.mpvnova.player.lingo.anki.AnkiDroidExporter
import app.mpvnova.player.lingo.anki.AnkiInstallPrompt
import app.mpvnova.player.lingo.cast.CastDialog
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.lingo.speech.Pronouncer
import app.mpvnova.player.lingo.store.LingoDb
import app.mpvnova.player.lingo.launch.StreamLaunch
import app.mpvnova.player.lingo.subtitle.SubtitleLineSource
import app.mpvnova.player.lingo.subtitle.SubtitleSnapshot
import app.mpvnova.player.lingo.subtitle.SubtitleText
import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine
import app.mpvnova.player.lingo.text.BreakIteratorTokenizer
import app.mpvnova.player.lingo.translate.Cancellable
import app.mpvnova.player.lingo.translate.LanguagePair
import app.mpvnova.player.lingo.translate.LookupRequest
import app.mpvnova.player.lingo.translate.LookupService
import app.mpvnova.player.lingo.translate.providers.GoogleWebTranslator
import app.mpvnova.player.lingo.translate.providers.OfflineTranslation
import app.mpvnova.player.lingo.ui.WordSelection
import app.mpvnova.player.lingo.video.DirectVideo
import app.mpvnova.player.lingo.video.RefreshRate
import app.mpvnova.player.lingo.youtube.EXTRA_LINGO_SOUND
import app.mpvnova.player.lingo.youtube.LateSubtitles
import app.mpvnova.player.mpvSetPropertyAsync
import app.mpvnova.player.removeMpvObserver
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Entry point of the Lingo features inside the player.
 *
 * Upstream hooks (keep them one line each):
 *  - MPVActivity: `internal val lingo = LingoController(this)`
 *  - MPVActivity.dispatchKeyEvent: `lingo.handleKey(ev)` before mpvNova's own key handling
 *  - MPVActivityLifecycle.startPlayerForFile: `lingo.onPlayerInitialized()` once libmpv is up
 *  - applyNewIntentReplacement: `lingo.streamLaunch.applyHeaders(intent)` before another link opens
 *  - handleMpvEndFile: `lingo.streamLaunch.onPlaybackEnded(...)` before the player closes itself
 *  - MPVActivity.onDestroy: `lingo.onDestroy()` before libmpv is destroyed
 *
 * Touch needs no hook: [PlayerTouch] listens on the player's full-screen container.
 */
internal class LingoController(private val activity: MPVActivity) {

    val subtitles = SubtitleLineSource(::onSubtitleChanged)

    private val wordMode: WordMode = WordMode(
        activity,
        subtitles,
        BreakIteratorTokenizer(),
        onSelected = ::onWordSelected,
        onSelectionChanged = ::cancelLookup,
        onSave = { result, line -> saveFlow.save(result, line) },
        onPronounce = { text, language -> pronouncer.speak(text, language) },
    )

    private val settings by lazy { LingoSettings(activity) }
    private val dbLazy = lazy { LingoDb(activity) }
    private val db by dbLazy
    private val saveFlow: SaveFlow =
        SaveFlow(activity, dbLazy, lazy { settings }, ::offerAnkiInstall) { wordMode.showNote(it) }
    /** Null in published builds. */
    private val offlineTranslator by lazy { OfflineTranslation.create() }
    private val pronouncerLazy = lazy { Pronouncer(activity) }
    private val pronouncer by pronouncerLazy
    private val worker: ExecutorService by lazy { Executors.newFixedThreadPool(LOOKUP_THREADS) }

    /** Providers in order of preference; adding one (DeepL, official Google, ...) is a list entry. */
    private val lookupService by lazy {
        val google = GoogleWebTranslator()
        LookupService(
            dictionaries = listOf(google),
            translators = listOfNotNull(google, offlineTranslator.takeIf { settings.offlineFallback }),
            cache = db,
            worker = worker,
            deliver = { activity.runOnUiThread(it) },
            onProviderError = { provider, error -> Log.w(TAG, "$provider failed: ${error.message}") },
        )
    }

    private var currentLookup: Cancellable? = null

    private val playerTouch = PlayerTouch(
        activity,
        lookupEnabled = { settings.enabled },
        openWordMode = { wordMode.enterByTouch() },
        currentLine = { subtitles.snapshot.primary },
    )

    /** 4K without the GPU on old TV boxes. */
    private val directVideo = DirectVideo(
        activity,
        enabled = { settings.directVideo },
        currentSubtitles = { subtitles.snapshot },
    )

    /** Headers and qualities from the app that opened the video. */
    val streamLaunch = StreamLaunch(activity)

    private val refreshRate = RefreshRate(activity, enabled = { settings.matchFrameRate })

    private val lateSubtitles = LateSubtitles(activity)

    private val playerEvents = object : MpvEventObserver {
        override fun eventProperty(property: String) = Unit
        override fun eventProperty(property: String, value: Long) = Unit
        override fun eventProperty(property: String, value: String) = Unit
        override fun eventProperty(property: String, value: Double) = Unit
        override fun eventProperty(property: String, value: Boolean) {
            if (property == "pause") wordMode.onPauseChanged(value)
        }
        override fun event(eventId: Int) {
            // A new file replaces the line being picked from.
            if (eventId == MpvEvent.MPV_EVENT_START_FILE) activity.runOnUiThread { wordMode.cancel() }
            if (eventId == MpvEvent.MPV_EVENT_FILE_LOADED && BuildConfig.DEBUG) {
                PlaybackDebugLog.launch(activity.intent)
                PlaybackDebugLog.tracks()
            }
        }
    }

    private val lifecycleObserver = object : DefaultLifecycleObserver {
        // Also runs when the AnkiDroid permission dialog closes.
        override fun onResume(owner: LifecycleOwner) {
            wordMode.onResumed()
            saveFlow.exportPending()
        }

        override fun onStop(owner: LifecycleOwner) = wordMode.cancel()
    }

    private var initialized = false

    fun onPlayerInitialized() {
        if (initialized) return
        initialized = true
        subtitles.attach()
        wordMode.attach()
        playerTouch.attach()
        directVideo.attach()
        refreshRate.attach()
        streamLaunch.attach()
        lateSubtitles.attach()
        addMpvObserver(playerEvents)
        activity.lifecycle.addObserver(lifecycleObserver)
    }

    fun onDestroy() {
        wordMode.cancel()
        if (!initialized) return
        initialized = false
        cancelLookup()
        playerTouch.detach()
        directVideo.detach()
        refreshRate.detach()
        streamLaunch.detach()
        lateSubtitles.detach()
        worker.shutdownNow()
        if (activity.isFinishing) saveFlow.syncIfWanted()
        saveFlow.onDestroy { if (dbLazy.isInitialized()) db.close() }
        offlineTranslator?.close()
        if (pronouncerLazy.isInitialized()) pronouncer.shutdown()
        activity.lifecycle.removeObserver(lifecycleObserver)
        removeMpvObserver(playerEvents)
        subtitles.detach()
    }

    /**
     * Returns true if Lingo consumed the key. Must run before mpvNova's own key handling.
     * With word lookup turned off nothing is consumed and OK behaves exactly as upstream.
     */
    fun handleKey(ev: KeyEvent): Boolean =
        initialized && (wordMode.isActive || settings.enabled) && wordMode.handleKey(ev)

    /**
     * Whether the player bar shows the AnkiDroid button. It shows without AnkiDroid too and
     * then offers to install it; "Don't add words to Anki" there hides it.
     */
    fun isAnkiButtonAvailable(): Boolean = settings.ankiButton && settings.ankiEnabled

    /** AnkiDroid button: pause, then open AnkiDroid on top of the player (or offer to install it). */
    fun openAnkiDroid() {
        wordMode.cancel()
        mpvSetPropertyAsync("pause", true)
        if (!AnkiDroidExporter.open(activity)) offerAnkiInstall()
    }

    /**
     * "Play on TV" is for devices in the hand; a TV is where streams go. It sends one link, and
     * YouTube's sound has its own.
     */
    fun isCastButtonAvailable(): Boolean =
        !activity.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            !activity.intent.hasExtra(EXTRA_LINGO_SOUND)

    fun openCast() {
        wordMode.cancel()
        CastDialog(activity).show()
    }

    private fun offerAnkiInstall() {
        AnkiInstallPrompt.show(activity, settings) { activity.applyPlayerUiCustomization(force = true) }
    }

    private fun onWordSelected(selection: WordSelection, line: SubtitleTrackLine) {
        cancelLookup()
        val pair = LanguagePair(line.language ?: settings.fallbackSourceLanguage, settings.targetLanguage)
        val request = LookupRequest(
            selection = selection.selectedText,
            isPhrase = selection.isPhrase,
            line = SubtitleText.sentence(line.text),
            pair = pair,
            translateLine = settings.translateLine,
            atSentenceStart = selection.startsSentence,
        )
        if (BuildConfig.DEBUG) Log.d(TAG, "lookup ${pair.key} \"${request.selection}\" in \"${request.line}\"")
        // Keep the offline fallback ready for this pair (no-op once downloaded).
        if (settings.offlineFallback) worker.execute { offlineTranslator?.prefetch(pair) }
        currentLookup = lookupService.lookup(request) { result ->
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "result entry=${result.entryState} ${result.entry} line=${result.lineState} " +
                    "${result.lineProvider}: ${result.lineTranslation} forms=${result.forms}")
            }
            wordMode.showLookup(result)
        }
    }

    private fun cancelLookup() {
        currentLookup?.cancel()
        currentLookup = null
    }

    private fun onSubtitleChanged(old: SubtitleSnapshot, new: SubtitleSnapshot) {
        directVideo.onSubtitlesChanged()
        if (!BuildConfig.DEBUG) return
        logIfChanged("primary", old.primary, new.primary)
        logIfChanged("secondary", old.secondary, new.secondary)
    }

    // Timing-only updates are skipped: they arrive right after each text change.
    private fun logIfChanged(slot: String, old: SubtitleTrackLine, new: SubtitleTrackLine) {
        if (old.text == new.text && old.language == new.language) return
        val text = if (new.isEmpty) "<none>" else "\"${SubtitleText.singleLine(new.text)}\""
        Log.d(TAG, "$slot [${new.language ?: "?"}] ${new.startSec ?: "-"}..${new.endSec ?: "-"} $text")
    }

    private companion object {
        const val TAG = "Lingo"

        /** Word and line lookups run in parallel. */
        const val LOOKUP_THREADS = 2
    }
}
