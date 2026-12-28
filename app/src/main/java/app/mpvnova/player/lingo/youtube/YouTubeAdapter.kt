package app.mpvnova.player.lingo.youtube

import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.mpvnova.player.R
import app.mpvnova.player.UiFont
import app.mpvnova.player.databinding.LingoItemYoutubeTextBinding
import app.mpvnova.player.databinding.LingoItemYoutubeVideoBinding
import java.util.Calendar

internal sealed interface YouTubeRow {
    data class Header(val text: String) : YouTubeRow
    data class Search(val query: String) : YouTubeRow

    /** Loading, an error or an empty list; [retry]: a tap tries again. */
    data class Note(val text: String, val retry: Boolean = false) : YouTubeRow

    data class Video(
        val video: YouTubeVideo,
        val positionMs: Long,
        val removable: Boolean,
        val opening: Boolean,
    ) : YouTubeRow
}

internal class YouTubeActions(
    val search: (String) -> Unit,
    val removeSearch: (String) -> Unit,
    val open: (YouTubeVideo) -> Unit,
    val removeVideo: (YouTubeVideo) -> Unit,
    val retry: () -> Unit,
)

internal class YouTubeAdapter(
    private val thumbnails: Thumbnails,
    private val actions: YouTubeActions,
) : ListAdapter<YouTubeRow, RecyclerView.ViewHolder>(Difference) {

    override fun getItemViewType(position: Int): Int = if (getItem(position) is YouTubeRow.Video) VIDEO else TEXT

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIDEO) {
            VideoHolder(LingoItemYoutubeVideoBinding.inflate(inflater, parent, false))
        } else {
            TextHolder(LingoItemYoutubeTextBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = getItem(position)
        if (row is YouTubeRow.Video) (holder as VideoHolder).bind(row) else (holder as TextHolder).bind(row)
    }

    private inner class VideoHolder(private val views: LingoItemYoutubeVideoBinding) :
        RecyclerView.ViewHolder(views.root) {
        init {
            views.youtubeVideoPictureFrame.clipToOutline = true
            listOf(views.youtubeVideoTitle, views.youtubeVideoDetail).forEach(UiFont::applyToTextView)
        }

        fun bind(row: YouTubeRow.Video) {
            val video = row.video
            thumbnails.show(video.thumbnail, views.youtubeVideoPicture)
            views.youtubeVideoTitle.text = video.title
            views.youtubeVideoDetail.text = if (row.opening) text(R.string.lingo_youtube_opening) else detail(video)
            views.youtubeVideoDuration.text =
                if (video.durationSec > 0) DateUtils.formatElapsedTime(video.durationSec)
                else text(R.string.lingo_youtube_live)
            val seen = if (video.durationSec > 0) row.positionMs / PER_MILLE_TO_PERCENT / video.durationSec else 0
            views.youtubeVideoProgress.isVisible = seen > 0
            views.youtubeVideoProgress.progress = seen.toInt()
            views.youtubeVideoRow.setOnClickListener { actions.open(video) }
            views.youtubeVideoRemove.isVisible = row.removable
            views.youtubeVideoRemove.setOnClickListener { actions.removeVideo(video) }
        }

        private fun detail(video: YouTubeVideo): String {
            return listOfNotNull(video.publishedAtMs?.let(::date), video.channel.ifEmpty { null }).joinToString(" · ")
        }

        /** Only as exact as YouTube is: it says "3 weeks ago" or "8 years ago". */
        private fun date(ms: Long): CharSequence {
            val now = System.currentTimeMillis()
            val year = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_NO_MONTH_DAY
            val age = now - ms
            return when {
                age < DateUtils.WEEK_IN_MILLIS -> DateUtils.getRelativeTimeSpanString(ms, now, DateUtils.DAY_IN_MILLIS)
                age < DateUtils.YEAR_IN_MILLIS -> DateUtils.formatDateTime(views.root.context, ms, year)
                else -> Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR).toString()
            }
        }

        private fun text(id: Int): String = views.root.context.getString(id)
    }

    private inner class TextHolder(private val views: LingoItemYoutubeTextBinding) :
        RecyclerView.ViewHolder(views.root) {
        private val label: TextView = views.youtubeText

        init {
            UiFont.applyToTextView(label)
        }

        fun bind(row: YouTubeRow) {
            label.text = when (row) {
                is YouTubeRow.Header -> row.text
                is YouTubeRow.Search -> row.query
                is YouTubeRow.Note -> row.text
                is YouTubeRow.Video -> row.video.title
            }
            label.alpha = if (row is YouTubeRow.Search) 1f else QUIET
            val query = (row as? YouTubeRow.Search)?.query
            val tap: View.OnClickListener? = when {
                query != null -> View.OnClickListener { actions.search(query) }
                (row as? YouTubeRow.Note)?.retry == true -> View.OnClickListener { actions.retry() }
                else -> null
            }
            views.root.setOnClickListener(tap)
            views.root.isClickable = tap != null
            views.root.isFocusable = tap != null
            views.youtubeTextRemove.isVisible = query != null
            views.youtubeTextRemove.setOnClickListener { query?.let(actions.removeSearch) }
        }
    }

    private object Difference : DiffUtil.ItemCallback<YouTubeRow>() {
        override fun areItemsTheSame(oldItem: YouTubeRow, newItem: YouTubeRow): Boolean =
            if (oldItem is YouTubeRow.Video && newItem is YouTubeRow.Video) oldItem.video.id == newItem.video.id
            else oldItem == newItem

        override fun areContentsTheSame(oldItem: YouTubeRow, newItem: YouTubeRow): Boolean = oldItem == newItem
    }

    private companion object {
        const val VIDEO = 0
        const val TEXT = 1
        const val QUIET = 0.7f

        /** ms / (s * 1000) * 100 */
        const val PER_MILLE_TO_PERCENT = 10
    }
}
