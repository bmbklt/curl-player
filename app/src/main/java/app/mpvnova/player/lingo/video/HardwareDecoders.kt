package app.mpvnova.player.lingo.video

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

/** Which video codecs this device decodes with its chip rather than its processor. */
internal object HardwareDecoders {
    /** mpv's codec names and Android's types. */
    private val TYPES = mapOf(
        "av1" to "video/av01",
        "h264" to "video/avc",
        "hevc" to "video/hevc",
        "mpeg2video" to "video/mpeg2",
        "mpeg4" to "video/mp4v-es",
        "vp8" to "video/x-vnd.on2.vp8",
        "vp9" to "video/x-vnd.on2.vp9",
    )
    private val SOFTWARE_NAMES = listOf("omx.google.", "c2.android.", "c2.google.")

    private val types: Set<String> by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && isHardware(it) }
            .flatMapTo(HashSet()) { info -> info.supportedTypes.map { it.lowercase() } }
    }

    fun supports(codec: String): Boolean = TYPES[codec] in types

    private fun isHardware(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isHardwareAccelerated else isHardwareName(info.name)

    /** Before Android 10 only the name tells. */
    fun isHardwareName(name: String): Boolean {
        val lower = name.lowercase()
        return SOFTWARE_NAMES.none(lower::startsWith) && ".sw." !in lower
    }
}
