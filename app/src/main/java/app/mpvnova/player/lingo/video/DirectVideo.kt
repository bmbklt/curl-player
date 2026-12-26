package app.mpvnova.player.lingo.video

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.MPVView
import app.mpvnova.player.MPV_VIEW_HWDEC_MEDIACODEC
import app.mpvnova.player.MpvEvent
import app.mpvnova.player.MpvEventObserver
import app.mpvnova.player.MpvFormat.MPV_FORMAT_DOUBLE
import app.mpvnova.player.MpvFormat.MPV_FORMAT_FLAG
import app.mpvnova.player.R
import app.mpvnova.player.addMpvObserver
import app.mpvnova.player.applyDefaultDecoderForFileLoad
import app.mpvnova.player.lingo.subtitle.SubtitleSnapshot
import app.mpvnova.player.mpvGetPropertyBoolean
import app.mpvnova.player.mpvGetPropertyDouble
import app.mpvnova.player.mpvGetPropertyInt
import app.mpvnova.player.mpvGetPropertyString
import app.mpvnova.player.mpvObserveProperty
import app.mpvnova.player.mpvSetPropertyString
import app.mpvnova.player.removeMpvObserver
import app.mpvnova.player.requestedVideoOutput
import app.mpvnova.player.setRuntimeOption
import app.mpvnova.player.setRuntimeVo
import app.mpvnova.player.showToast

/**
 * Direct 4K video: the hardware decoder draws straight to the screen (mpv's mediacodec_embed
 * output) instead of through the GPU.
 *
 * mpv normally renders every frame with OpenGL. Old TV boxes (Mi Box S: Mali-450, OpenGL ES 2)
 * manage about 6 frames per second of 4K that way, while their decoder and display hardware
 * play it easily. [DirectVideoPolicy] decides per file. In this mode mpv can't draw anything
 * itself, so the app does the subtitles ([DirectSubtitles]) and the aspect ratio (surface size).
 * The TV also follows the film's frame rate ([RefreshRate]).
 *
 * Picking a decoder by hand always wins, and a file the decoder refuses goes back to mpv's
 * renderer. mpv events arrive on its event thread; views are only touched on the UI thread.
 */
internal class DirectVideo(
    private val activity: MPVActivity,
    private val enabled: () -> Boolean,
    private val currentSubtitles: () -> SubtitleSnapshot,
) : MpvEventObserver {

    @Volatile
    private var active = false

    /** Picture subtitle track the user was already told about. */
    private var reportedTrack: String? = null

    private val subtitles by lazy { DirectSubtitles(activity) }
    private val refreshRate = RefreshRate(activity)
    private var previousBackground: Drawable? = null
    private val refit = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (r - l != oldR - oldL || b - t != oldB - oldT) activity.binding.player.post { fitSurface() }
    }

    fun attach() {
        addMpvObserver(this)
        mpvObserveProperty("sub-visibility", MPV_FORMAT_FLAG)
        mpvObserveProperty("secondary-sub-visibility", MPV_FORMAT_FLAG)
        for (name in SUBTITLE_LOOK) mpvObserveProperty(name, MPV_FORMAT_DOUBLE)
    }

    fun detach() {
        removeMpvObserver(this)
        active = false
    }

    override fun event(eventId: Int) {
        when (eventId) {
            MpvEvent.MPV_EVENT_START_FILE -> if (active) leave(restoreDecoder = true)
            MpvEvent.MPV_EVENT_FILE_LOADED -> if (!active) {
                if (isWanted()) enter() else activity.runOnUiThread { refreshRate.reset() }
            }
            MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> if (active) checkDecoder()
        }
    }

    override fun eventProperty(property: String) = Unit
    override fun eventProperty(property: String, value: Long) = Unit

    override fun eventProperty(property: String, value: Double) {
        if (!active) return
        if (property == "video-params/aspect") activity.runOnUiThread { fitSurface() }
        if (property in SUBTITLE_LOOK) onSubtitlesChanged()
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (active && property.endsWith("sub-visibility")) onSubtitlesChanged()
    }

    override fun eventProperty(property: String, value: String) {
        if (!active) return
        when (property) {
            // Another decoder was picked in the player. ("null" only means the surface is gone.)
            "current-vo" -> if (value.startsWith("gpu")) {
                leave(restoreDecoder = false)
                activity.runOnUiThread { refreshRate.reset() }
            }
            "sid" -> reportPictureSubtitles()
        }
    }

    /** The subtitle line, its look or its visibility changed. */
    fun onSubtitlesChanged() {
        if (!active) return
        val style = DirectSubtitleStyle.read()
        val showPrimary = mpvGetPropertyBoolean("sub-visibility") != false
        val showSecondary = mpvGetPropertyBoolean("secondary-sub-visibility") != false
        activity.runOnUiThread {
            if (active) subtitles.show(currentSubtitles(), style, showPrimary, showSecondary)
        }
    }

    private fun isWanted(): Boolean {
        val fallback = activity.decoderFallback
        val chosenByHand = fallback.sessionDecoderMode != null ||
            (!fallback.autoDecoderFallback && fallback.preferredDecoderMode == MPVView.DECODER_MODE_MPV_CONF)
        return enabled() && !chosenByHand && activity.activityIsForeground &&
            candidate()?.let(DirectVideoPolicy::shouldUse) == true
    }

    private fun candidate(): DirectVideoCandidate? {
        val track = "current-tracks/video"
        if (mpvGetPropertyBoolean("$track/image") == true) return null
        return DirectVideoCandidate(
            codec = mpvGetPropertyString("$track/codec") ?: "",
            width = mpvGetPropertyInt("$track/demux-w") ?: 0,
            height = mpvGetPropertyInt("$track/demux-h") ?: 0,
            rotation = mpvGetPropertyInt("$track/demux-rotation") ?: 0,
            hasVideoFilters = !mpvGetPropertyString("vf").isNullOrBlank(),
            glEsVersion = (activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
                .deviceConfigurationInfo.reqGlEsVersion,
        )
    }

    private fun enter() {
        Log.i(TAG, "direct video on")
        active = true
        reportedTrack = null
        val fps = mpvGetPropertyDouble("container-fps")
        setRuntimeOption("hwdec", MPV_VIEW_HWDEC_MEDIACODEC)
        activity.player.setRuntimeVo(VO_DIRECT)
        activity.runOnUiThread {
            if (!active) return@runOnUiThread
            val container = activity.binding.player.parent as View
            previousBackground = container.background
            // The surface no longer covers the bars above and below wide films.
            container.setBackgroundColor(Color.BLACK)
            container.addOnLayoutChangeListener(refit)
            subtitles.attach(activity.binding.player)
            fitSurface()
            if (fps != null) refreshRate.match(fps)
        }
        onSubtitlesChanged()
        reportPictureSubtitles()
    }

    private fun leave(restoreDecoder: Boolean) {
        Log.i(TAG, "direct video off")
        active = false
        if (restoreDecoder && activity.player.requestedVideoOutput.trim() == VO_DIRECT) {
            activity.player.applyDefaultDecoderForFileLoad()
        }
        activity.runOnUiThread {
            if (active) return@runOnUiThread
            val container = activity.binding.player.parent as View
            container.removeOnLayoutChangeListener(refit)
            container.background = previousBackground
            subtitles.detach()
            setSurfaceSize(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
    }

    /** Only frames from the hardware decoder can go this way; for anything else use the GPU. */
    private fun checkDecoder() {
        // In the background there is no surface and so no decoder: that is not a refusal.
        if (mpvGetPropertyString("current-vo") != VO_DIRECT) return
        val decoder = mpvGetPropertyString("hwdec-current")
        if (decoder == MPV_VIEW_HWDEC_MEDIACODEC) return
        Log.w(TAG, "direct video: decoder is $decoder, going back to the GPU")
        leave(restoreDecoder = true)
        activity.runOnUiThread { refreshRate.reset() }
        // mpv drops the video track when its output can't take the frames.
        if (mpvGetPropertyString("vid") == "no") mpvSetPropertyString("vid", "auto")
    }

    private fun reportPictureSubtitles() {
        val track = mpvGetPropertyString("sid")
        if (track == reportedTrack || mpvGetPropertyString("current-tracks/sub/codec") !in PICTURE_SUBTITLES) return
        reportedTrack = track
        activity.runOnUiThread {
            activity.showToast(activity.getString(R.string.lingo_direct_video_picture_subtitles))
        }
    }

    private fun fitSurface() {
        if (!active) return
        val container = activity.binding.player.parent as View
        val aspect = mpvGetPropertyDouble("video-params/aspect") ?: return
        val (width, height) = DirectVideoPolicy.fit(container.width, container.height, aspect)
        setSurfaceSize(width, height)
    }

    private fun setSurfaceSize(width: Int, height: Int) {
        val player = activity.binding.player
        val params = player.layoutParams as FrameLayout.LayoutParams
        if (params.width == width && params.height == height) return
        params.width = width
        params.height = height
        params.gravity = Gravity.CENTER
        player.layoutParams = params
    }

    private companion object {
        const val TAG = "Lingo"
        const val VO_DIRECT = "mediacodec_embed"
        val SUBTITLE_LOOK = setOf("sub-pos", "secondary-sub-pos", "sub-scale", "sub-font-size")
        val PICTURE_SUBTITLES = setOf("hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle", "xsub")
    }
}
