package app.mpvnova.player.lingo.youtube

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.mpvnova.player.MainActivity
import app.mpvnova.player.R
import app.mpvnova.player.ShellFocusablePane
import app.mpvnova.player.UiFont
import app.mpvnova.player.databinding.LingoPaneYoutubeBinding
import app.mpvnova.player.dpToPx
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.preferences.SettingsChoiceItem
import app.mpvnova.player.preferences.showSettingsChoiceDialog
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** The YouTube tab is for devices in the hand: searching with a TV remote is no fun. */
internal object YouTubeTab {
    var isAvailable = false
        private set

    /** Before the first screen: the list of tabs is built once. */
    fun install(context: Context) {
        isAvailable = !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
}

/** The "YouTube" tab: search, results, history. Videos open in the player like any other. */
internal class YouTubeFragment : Fragment(R.layout.lingo_pane_youtube), ShellFocusablePane {

    /** What the list shows; null: the history. */
    private class Results(val query: String) {
        val videos = mutableListOf<YouTubeVideo>()
        var more: (() -> SearchPage)? = null
        var loading = true
        var error: Int? = null
    }

    private var views: LingoPaneYoutubeBinding? = null
    private lateinit var history: YouTubeHistory
    private lateinit var youTube: Lazy<YouTube>
    private lateinit var adapter: YouTubeAdapter
    private lateinit var thumbnails: Thumbnails
    private lateinit var worker: ExecutorService
    private var results: Results? = null

    /** Being opened or playing. */
    private var current: YouTubeVideo? = null
    private var opening = false

    private val player = registerForActivityResult(ActivityResultContracts.StartActivityForResult(), ::onPlayed)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = requireContext().applicationContext
        history = YouTubeHistory(context.getSharedPreferences(YouTubeHistory.FILE, Context.MODE_PRIVATE))
        youTube = lazy {
            YouTube(LingoSettings(context).fallbackSourceLanguage, CaptionFiles.of(context))
        }
        worker = Executors.newCachedThreadPool()
        // Android may have closed this screen during the video.
        val playing = savedInstanceState?.getString(STATE_PLAYING)
        current = history.watched().firstOrNull { it.video.id == playing }?.video
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!opening) outState.putString(STATE_PLAYING, current?.id)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val pane = LingoPaneYoutubeBinding.bind(view)
        views = pane
        thumbnails = Thumbnails()
        adapter = YouTubeAdapter(
            thumbnails,
            YouTubeActions(
                search = ::search,
                removeSearch = { history.removeSearch(it); render() },
                open = ::open,
                removeVideo = { history.removeWatched(it.id); render() },
                retry = { results?.let { if (it.videos.isEmpty()) search(it.query) else loadMore() } },
            ),
        )
        pane.youtubeList.itemAnimator = null
        pane.youtubeList.adapter = adapter
        pane.youtubeList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val last = (recyclerView.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
                if (dy > 0 && results?.error == null && last >= adapter.itemCount - LOAD_AHEAD) loadMore()
            }
        })
        UiFont.applyToTextView(pane.youtubeQuery)
        UiFont.applyToTextView(pane.youtubeQuality)
        pane.youtubeQuery.setOnEditorActionListener { field, action, _ ->
            val search = action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_NULL
            if (search) search(field.text.toString())
            search
        }
        pane.youtubeQuery.doAfterTextChanged { pane.youtubeClear.isVisible = !it.isNullOrEmpty() }
        pane.youtubeClear.setOnClickListener { showHistory() }
        pane.youtubeQuality.setOnClickListener { chooseQuality() }
        onCompactModeChanged((activity as? MainActivity)?.isCompactLayout() == true)
        render()
    }

    override fun onDestroyView() {
        thumbnails.close()
        views = null
        super.onDestroyView()
    }

    override fun focusFirstPaneTarget(): Boolean = views?.youtubeQuery?.requestFocus() == true

    override fun onCompactModeChanged(compact: Boolean) {
        val root = views?.youtubeRoot ?: return
        val side = (if (compact) COMPACT_PADDING_DP else SIDE_PADDING_DP).dpToPx(root.context)
        val top = (if (compact) COMPACT_PADDING_DP else TOP_PADDING_DP).dpToPx(root.context)
        root.setPadding(side, top, side, 0)
    }

    /** Hook in MainActivity's Back: from the results to the history. */
    fun goBack(): Boolean = (results != null).also { if (it) showHistory() }

    private fun showHistory() {
        results = null
        opening = false
        views?.youtubeQuery?.text = null
        render()
    }

    private fun search(text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        views?.youtubeQuery?.let { field ->
            field.setText(query)
            views?.youtubeList?.requestFocus() // or Android gives the focus to the first tab
            requireContext().getSystemService(InputMethodManager::class.java)
                .hideSoftInputFromWindow(field.windowToken, 0)
        }
        val link = YouTube.videoId(query)
        if (link != null) {
            open(YouTubeVideo(id = link, title = "", channel = "", durationSec = 0))
            return
        }
        history.addSearch(query)
        val started = Results(query)
        results = started
        render()
        views?.youtubeList?.scrollToPosition(0)
        load(started) { youTube.value.search(query) }
    }

    private fun loadMore() {
        val shown = results ?: return
        val more = shown.more ?: return
        if (shown.loading) return
        shown.loading = true
        shown.error = null
        render()
        load(shown, more)
    }

    private fun load(shown: Results, page: () -> SearchPage) = work(page) { loaded ->
        shown.loading = false
        loaded.onSuccess { next ->
            // YouTube repeats videos on later pages.
            val known = shown.videos.mapTo(HashSet()) { it.id }
            shown.videos += next.videos.filter { known.add(it.id) }
            shown.more = next.more
        }.onFailure { shown.error = message(it) }
        if (results === shown) render()
    }

    private fun open(video: YouTubeVideo) {
        if (opening && current?.id == video.id) return
        current = video
        opening = true
        render()
        val maxHeight = quality()
        work({ youTube.value.open(video, maxHeight) }) { opened ->
            // Another video was tapped meanwhile, or the viewer went away.
            if (!opening || current !== video) return@work
            opening = false
            if (isHidden || !isResumed) current = null else opened.onSuccess(::play).onFailure { fail(it) }
            render()
        }
    }

    private fun play(playable: PlayableVideo) {
        val position = history.position(playable.video.id)
        current = playable.video
        history.save(playable.video, position)
        when (val subtitles = playable.subtitles) {
            is SubtitleResult.Ready -> Unit
            SubtitleResult.Missing -> toast(getString(R.string.lingo_youtube_no_subtitles))
            is SubtitleResult.Later -> toast(laterMessage(subtitles.waitMs))
        }
        player.launch(YouTubePlayback.intent(requireContext(), playable, position))
    }

    private fun onPlayed(result: ActivityResult) {
        val video = current ?: return
        current = null
        val position = YouTubePlayback.stoppedAt(result.data)
        if (result.resultCode == Activity.RESULT_OK && position != null) history.save(video, position)
        render()
    }

    private fun fail(error: Throwable) {
        current = null
        toast(getString(message(error)))
    }

    private fun chooseQuality() {
        val chosen = quality()
        showSettingsChoiceDialog(
            title = getString(R.string.lingo_youtube_quality),
            items = QUALITIES.map { height ->
                SettingsChoiceItem(
                    title = getString(R.string.lingo_youtube_quality_value, height),
                    checked = height == chosen,
                ) {
                    preferences().edit { putInt(KEY_QUALITY, height) }
                    render()
                }
            },
        )
    }

    private fun quality(): Int = preferences().getInt(KEY_QUALITY, DEFAULT_QUALITY)

    private fun preferences() = requireContext().getSharedPreferences(LingoSettings.FILE, Context.MODE_PRIVATE)

    private fun render() {
        val pane = views ?: return
        pane.youtubeQuality.text = getString(R.string.lingo_youtube_quality_value, quality())
        adapter.submitList(results?.let(::resultRows) ?: historyRows())
    }

    private fun resultRows(shown: Results): List<YouTubeRow> = buildList {
        val positions = history.watched().associate { it.video.id to it.positionMs }
        shown.videos.forEach { add(row(it, positions[it.id] ?: 0, removable = false)) }
        val error = shown.error
        when {
            error != null -> add(YouTubeRow.Note(getString(error), retry = true))
            shown.loading -> add(YouTubeRow.Note(getString(R.string.lingo_youtube_loading)))
            shown.videos.isEmpty() -> add(YouTubeRow.Note(getString(R.string.lingo_youtube_nothing)))
        }
    }

    private fun historyRows(): List<YouTubeRow> = buildList {
        val searches = history.searches()
        val watched = history.watched()
        val openingLink = opening && current?.title?.isEmpty() == true
        if (openingLink) add(YouTubeRow.Note(getString(R.string.lingo_youtube_opening)))
        if (searches.isEmpty() && watched.isEmpty()) add(YouTubeRow.Note(getString(R.string.lingo_youtube_empty)))
        if (searches.isNotEmpty()) add(YouTubeRow.Header(getString(R.string.lingo_youtube_searches)))
        searches.forEach { add(YouTubeRow.Search(it)) }
        if (watched.isNotEmpty()) add(YouTubeRow.Header(getString(R.string.lingo_youtube_watched)))
        watched.forEach { add(row(it.video, it.positionMs, removable = true)) }
    }

    private fun row(video: YouTubeVideo, positionMs: Long, removable: Boolean) =
        YouTubeRow.Video(video, positionMs, removable, opening = opening && current?.id == video.id)

    private fun message(error: Throwable): Int {
        Log.w(TAG, "YouTube failed", error)
        return when (error) {
            is ReCaptchaException, is SignInConfirmNotBotException -> R.string.lingo_youtube_error_blocked
            is AgeRestrictedContentException -> R.string.lingo_youtube_error_age
            is ContentNotAvailableException -> R.string.lingo_youtube_error_unavailable
            is IOException -> R.string.lingo_youtube_error_network
            else -> R.string.lingo_youtube_error_changed
        }
    }

    private fun laterMessage(waitMs: Long): String {
        if (waitMs == 0L) return getString(R.string.lingo_youtube_subtitles_failed)
        val minutes = (waitMs + MINUTE_MS - 1) / MINUTE_MS
        return getString(R.string.lingo_youtube_subtitles_limited, minutes.toInt())
    }

    private fun toast(text: String) = Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()

    /** [job] in the background, then [done] here unless the screen is gone. */
    private fun <T> work(job: () -> T, done: (Result<T>) -> Unit) {
        worker.execute {
            val result = runCatching(job)
            activity?.runOnUiThread { if (isAdded) done(result) }
        }
    }

    private companion object {
        const val TAG = "LingoYouTube"
        const val STATE_PLAYING = "youtube_playing"
        const val KEY_QUALITY = "youtube_quality"
        const val DEFAULT_QUALITY = 1080
        const val LOAD_AHEAD = 4
        const val MINUTE_MS = 60_000L
        const val COMPACT_PADDING_DP = 12
        const val SIDE_PADDING_DP = 24
        const val TOP_PADDING_DP = 22
        val QUALITIES = listOf(2160, 1440, 1080, 720, 480, 360)
    }
}
