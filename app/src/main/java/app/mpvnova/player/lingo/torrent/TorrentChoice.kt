package app.mpvnova.player.lingo.torrent

/** A file inside a torrent, as TorrServe numbers them. */
internal data class TorrentFile(val id: Int, val path: String, val length: Long) {
    val name: String get() = path.substringAfterLast('/')
}

internal data class Episode(val season: Int, val number: Int)

/** Finds the video to play in a torrent; no match means the viewer has to choose. */
internal object TorrentChoice {
    private val VIDEO_EXTENSIONS = setOf(
        "3gp", "asf", "avi", "divx", "flv", "m2ts", "m4v", "mk3d", "mkv", "mov", "mp4", "mpeg", "mpg",
        "mts", "ogm", "ogv", "rmvb", "ts", "vob", "webm", "wmv",
    )

    /** Samples and trailers are far shorter than the film or episodes next to them. */
    private const val EXTRA_SHARE = 20

    private val marks = listOf(
        // S01E02, s1.e2, S01E01-E03, S01E01-03
        Regex(
            """(?<![\p{L}\d])s(\d{1,2})[\s._-]*e(\d{1,4})(?:-?e(\d{1,4})|-(\d{1,2})(?!\d))?""",
            RegexOption.IGNORE_CASE,
        ),
        // 1x02
        Regex("""(?<![\p{L}\d])(\d{1,2})x(\d{2,3})(?![\p{L}\d])""", RegexOption.IGNORE_CASE),
    )
    private val checksum = Regex("""\[[0-9A-Fa-f]{8}]""")
    private val number = Regex("""\d+""")

    fun videos(files: List<TorrentFile>): List<TorrentFile> {
        val videos = files.filter { it.name.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS }
        val largest = videos.maxOfOrNull { it.length } ?: 0
        return videos.filter { it.length * EXTRA_SHARE >= largest }
    }

    /** [name]: the file (or release) the other app named, [episode]: the one it wants. */
    fun pick(videos: List<TorrentFile>, name: String?, episode: Episode?): TorrentFile? {
        val leaf = name?.substringAfterLast('/')
        return videos.singleOrNull()
            ?: videos.singleOrNull { it.name.equals(leaf, ignoreCase = true) }
            ?: if (episode != null) episode(videos, episode) else film(videos)
    }

    private fun film(videos: List<TorrentFile>): TorrentFile? =
        videos.maxByOrNull { it.length }?.takeIf { it.length * 2 > videos.sumOf(TorrentFile::length) }

    private fun episode(videos: List<TorrentFile>, wanted: Episode): TorrentFile? {
        if (videos.any { episodes(it.name) != null }) {
            return videos.singleOrNull { file ->
                val (season, numbers) = episodes(file.name) ?: return@singleOrNull false
                season == wanted.season && wanted.number in numbers
            }
        }
        val folders = videos.groupBy { it.path.substringBeforeLast('/', "") }
        val season = if (folders.size == 1) {
            videos
        } else {
            folders.entries.singleOrNull { (path, _) -> wanted.season in numbers(path.substringAfterLast('/')) }?.value
        }
        return season?.let { byNumber(it, wanted.number) }
    }

    /** "S01E02-E03" is season 1 with episodes 2..3. */
    private fun episodes(name: String): Pair<Int, IntRange>? = marks.firstNotNullOfOrNull { mark ->
        mark.find(name)?.groupValues?.let { found ->
            val first = found[2].toInt()
            val last = found.drop(3).firstOrNull(String::isNotEmpty)?.toInt() ?: first
            found[1].toInt() to first..maxOf(first, last)
        }
    }

    /**
     * Names without season marks, in any language: "Show - 05 [1080p]", "Серия 5". The episode is
     * the number that is different in every file; the others (1080, x264) repeat.
     */
    private fun byNumber(videos: List<TorrentFile>, wanted: Int): TorrentFile? {
        val rows = videos.map { numbers(it.name.substringBeforeLast('.')) }
        val columns = (0 until rows.minOf { it.size })
            .filter { column -> rows.map { it[column] }.distinct().size == rows.size }
        return columns.mapNotNull { column -> videos.getOrNull(rows.indexOfFirst { it[column] == wanted }) }
            .distinct().singleOrNull()
    }

    private fun numbers(name: String): List<Int> =
        number.findAll(name.replace(checksum, "")).mapNotNull { it.value.toIntOrNull() }.toList()
}
