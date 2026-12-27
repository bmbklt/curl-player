package app.mpvnova.player.lingo.video

import kotlin.math.roundToInt

/** What [DirectVideoPolicy] needs to know about the file and the device. */
internal data class DirectVideoCandidate(
    val codec: String,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val hasVideoFilters: Boolean,
    /** OpenGL ES version as Android reports it: 0x00020000 is 2.0. */
    val glEsVersion: Int,
    val hasHardwareDecoder: Boolean,
)

/** When video should skip the GPU ([DirectVideo]), and how big its surface must be then. */
internal object DirectVideoPolicy {
    private const val GL_ES_3 = 0x00030000
    private const val FULL_HD_PIXELS = 1920 * 1088
    private val HARDWARE_CODECS = setOf("hevc", "vp9", "h264", "av1")

    /**
     * Only for video above Full HD on GPUs without OpenGL ES 3 (old TV boxes): those can't draw
     * 4K in time. Everything else keeps mpv's own renderer with all its features.
     */
    fun shouldUse(video: DirectVideoCandidate): Boolean =
        video.glEsVersion < GL_ES_3 &&
            video.width * video.height > FULL_HD_PIXELS &&
            video.codec in HARDWARE_CODECS &&
            video.hasHardwareDecoder &&
            video.rotation == 0 &&
            !video.hasVideoFilters

    /** Largest size with [aspect] inside the container; the decoder stretches video to its surface. */
    fun fit(containerWidth: Int, containerHeight: Int, aspect: Double): Pair<Int, Int> {
        if (containerWidth <= 0 || containerHeight <= 0 || !aspect.isFinite() || aspect <= 0.0) {
            return containerWidth to containerHeight
        }
        val widthForHeight = (containerHeight * aspect).roundToInt()
        return if (widthForHeight <= containerWidth) {
            widthForHeight to containerHeight
        } else {
            containerWidth to (containerWidth / aspect).roundToInt()
        }
    }
}
