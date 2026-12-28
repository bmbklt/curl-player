package app.mpvnova.player.lingo.youtube

import android.icu.util.ULocale
import android.os.Build
import android.util.Log
import app.mpvnova.player.lingo.subtitle.SubtitleLanguage
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import java.io.File
import java.io.IOException
import java.util.Locale

/** A video in the search results or in the history. */
internal data class YouTubeVideo(
    val id: String,
    val title: String,
    val channel: String,
    /** 0 for live streams. */
    val durationSec: Long,
    val publishedAtMs: Long? = null,
    val thumbnail: String? = null,
) {
    val url: String get() = "https://www.youtube.com/watch?v=$id"
}

/** One page of results; [more] loads the next one, null at the end. */
internal class SearchPage(val videos: List<YouTubeVideo>, val more: (() -> SearchPage)?)

/** Links that work for a few hours, and only from this network. */
internal data class PlayableVideo(
    val video: YouTubeVideo,
    val url: String,
    val soundUrl: String?,
    val subtitles: SubtitleResult,
)

internal sealed interface SubtitleResult {
    data class Ready(val file: File, val name: String) : SubtitleResult

    /** The video has none in the language being learned. */
    data object Missing : SubtitleResult

    /** YouTube refused or the connection broke; another try later may work. */
    data object Failed : SubtitleResult
}

/**
 * YouTube without its app or an account. Every call uses the network and blocks: not for the main
 * thread. [language] is the one being learned: results and subtitles are wanted in it.
 */
internal class YouTube(private val language: String, private val subtitleCache: File) {

    init {
        val country = likelyCountry(language)
        NewPipe.init(YouTubeHttp, Localization(language, country), ContentCountry(country ?: DEFAULT_COUNTRY))
    }

    fun search(query: String): SearchPage {
        val filter = listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
        val extractor = ServiceList.YouTube.getSearchExtractor(query, filter, "")
        extractor.fetchPage()
        return page(extractor, extractor.initialPage)
    }

    private fun page(extractor: SearchExtractor, page: InfoItemsPage<InfoItem>): SearchPage {
        val next: Page? = page.nextPage
        val more = if (Page.isValid(next)) ({ page(extractor, extractor.getPage(next)) }) else null
        return SearchPage(page.items.filterIsInstance<StreamInfoItem>().mapNotNull(::video), more)
    }

    private fun video(item: StreamInfoItem): YouTubeVideo? {
        val id = videoId(item.url) ?: return null
        return YouTubeVideo(
            id = id,
            title = item.name,
            channel = item.uploaderName.orEmpty(),
            durationSec = item.duration.coerceAtLeast(0),
            publishedAtMs = item.uploadDate?.instant?.toEpochMilli(),
            thumbnail = item.thumbnails.filter { it.width >= THUMBNAIL_WIDTH }.minByOrNull { it.width }?.url
                ?: item.thumbnails.maxByOrNull { it.width }?.url,
        )
    }

    /** [known] is what the list shows already; a pasted link only has the ID. */
    fun open(known: YouTubeVideo, maxHeight: Int): PlayableVideo {
        val extractor = ServiceList.YouTube.getStreamExtractor(known.url)
        extractor.fetchPage()
        val video = known.copy(
            title = known.title.ifEmpty { extractor.name },
            channel = known.channel.ifEmpty { extractor.uploaderName.orEmpty() },
            durationSec = if (known.durationSec > 0) known.durationSec else extractor.length.coerceAtLeast(0),
            thumbnail = known.thumbnail ?: extractor.thumbnails.maxByOrNull { it.width }?.url,
        )
        val (url, sound) = links(extractor, maxHeight)
        return PlayableVideo(video, url, sound, subtitles(extractor, known.id))
    }

    private fun links(extractor: StreamExtractor, maxHeight: Int): Pair<String, String?> {
        val list = extractor.hlsUrl.orEmpty()
        val manifest = if (list.isEmpty()) null else HlsManifest.parse(YouTubeHttp.text(list))
        val video = manifest?.video(maxHeight)
        if (video != null) {
            Log.i(TAG, "stream: ${video.height}p ${video.codecs}")
            return video.url to manifest.sound(video)?.url
        }
        // Plain files: slower to start, YouTube holds them back.
        Log.w(TAG, "no HLS list, trying files")
        val files = extractor.videoOnlyStreams.orEmpty().filter { it.isUrl }
        val file = files.filter { it.height <= maxHeight }.maxByOrNull { it.height } ?: files.minByOrNull { it.height }
        val sound = extractor.audioStreams.orEmpty().filter { it.isUrl }.maxByOrNull { it.averageBitrate }
        return (file?.content ?: throw IOException("No playable streams")) to sound?.content
    }

    /**
     * One track, and kept for good: YouTube soon answers "too many requests" when asked for captions
     * often, for a whole home network at once.
     */
    private fun subtitles(extractor: StreamExtractor, id: String): SubtitleResult {
        val track = extractor.getSubtitles(MediaFormat.TTML)
            .filter { SubtitleLanguage.normalize(it.languageTag) == SubtitleLanguage.normalize(language) }
            .minByOrNull { it.isAutoGenerated }
            ?: return SubtitleResult.Missing
        val kind = if (track.isAutoGenerated) "auto" else "own"
        val file = File(subtitleCache, "$id.$language.$kind.srt")
        val name = Locale(language).getDisplayLanguage(Locale.ENGLISH) + if (track.isAutoGenerated) " (auto)" else ""
        val saved = file.length() > 0 || runCatching { download(track, file) }
            .onFailure { Log.w(TAG, "subtitles failed: $it") }.isSuccess
        return if (saved) SubtitleResult.Ready(file, name) else SubtitleResult.Failed
    }

    private fun download(track: SubtitlesStream, file: File) {
        val json = YouTubeHttp.text(track.content.replace(FORMAT, "&fmt=json3"))
        val srt = Captions.toSrt(json, track.isAutoGenerated)
        if (srt.isEmpty()) throw IOException("Empty subtitles")
        subtitleCache.mkdirs()
        val temporary = File(subtitleCache, "${file.name}.tmp")
        temporary.writeText(srt)
        if (!temporary.renameTo(file)) throw IOException("Can't save ${file.name}")
    }

    companion object {
        private const val TAG = "LingoYouTube"
        private const val DEFAULT_COUNTRY = "US"
        private const val THUMBNAIL_WIDTH = 320
        private val FORMAT = Regex("&fmt=[^&]*")

        /** The ID in a link to a video, null for anything else. */
        fun videoId(link: String): String? = runCatching {
            ServiceList.YouTube.streamLHFactory.takeIf { it.acceptUrl(link) }?.getId(link)
        }.getOrNull()

        /** Where most people speak [language]: YouTube wants a country too. */
        private fun likelyCountry(language: String): String? =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) null
            else ULocale.addLikelySubtags(ULocale(language)).country.ifEmpty { null }
    }
}
