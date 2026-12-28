package app.mpvnova.player.lingo.youtube

/**
 * YouTube's list of a video's qualities and sound tracks. The player gets one of each as separate
 * links: given the whole list, FFmpeg opens every quality first and takes 8-12 seconds to start.
 */
internal data class HlsManifest(val videos: List<Video>, val sounds: List<Sound>) {

    data class Video(val url: String, val height: Int, val codecs: String, val bandwidth: Long, val soundGroup: String?)

    data class Sound(val url: String, val group: String, val name: String, val isDefault: Boolean)

    /**
     * The best quality up to [maxHeight], or the lowest there is. Among equals H.264 wins: every
     * phone decodes it in hardware.
     */
    fun video(maxHeight: Int): Video? =
        videos.filter { it.height <= maxHeight }
            .maxWithOrNull(compareBy<Video> { it.height }.thenBy { codecRank(it.codecs) }.thenBy { it.bandwidth })
            ?: videos.minByOrNull { it.height }

    /** The video's own sound: dubbed videos have a track per language, the original marked in its name. */
    fun sound(video: Video): Sound? {
        val group = sounds.filter { it.group == video.soundGroup }
        return group.firstOrNull { it.name.endsWith(ORIGINAL, ignoreCase = true) }
            ?: group.firstOrNull { it.isDefault }
            ?: group.firstOrNull()
    }

    companion object {
        private const val ORIGINAL = "original"
        private const val STREAM = "#EXT-X-STREAM-INF:"
        private const val MEDIA = "#EXT-X-MEDIA:"
        private val attribute = Regex("""([A-Z0-9-]+)=("[^"]*"|[^",]*)""")

        fun parse(text: String): HlsManifest {
            val videos = mutableListOf<Video>()
            val sounds = mutableListOf<Sound>()
            var stream: Map<String, String>? = null
            for (line in text.lineSequence().map(String::trim).filter(String::isNotEmpty)) {
                when {
                    line.startsWith(MEDIA) -> attributes(line)?.let(::sound)?.let(sounds::add)
                    line.startsWith(STREAM) -> stream = attributes(line)
                    !line.startsWith("#") -> {
                        stream?.let { video(line, it) }?.let(videos::add)
                        stream = null
                    }
                }
            }
            return HlsManifest(videos, sounds)
        }

        private fun sound(values: Map<String, String>): Sound? {
            val url = values["URI"]
            val group = values["GROUP-ID"]
            if (values["TYPE"] != "AUDIO" || url == null || group == null) return null
            return Sound(url, group, values["NAME"].orEmpty(), values["DEFAULT"] == "YES")
        }

        private fun video(url: String, values: Map<String, String>): Video? {
            val height = values["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: return null
            val bandwidth = values["BANDWIDTH"]?.toLongOrNull() ?: 0
            return Video(url, height, values["CODECS"].orEmpty(), bandwidth, values["AUDIO"])
        }

        private fun attributes(line: String): Map<String, String>? =
            attribute.findAll(line.substringAfter(':'))
                .associate { it.groupValues[1] to it.groupValues[2].trim('"') }
                .takeIf { it.isNotEmpty() }

        private fun codecRank(codecs: String): Int = listOf("av01", "vp09", "avc1").indexOfFirst(codecs::startsWith)
    }
}
