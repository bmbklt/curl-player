package app.mpvnova.player.lingo.youtube

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Loads the previews of the list; the last ones stay in memory. */
internal class Thumbnails {
    private val worker = Executors.newFixedThreadPool(THREADS)
    private val main = Handler(Looper.getMainLooper())
    private val memory = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun show(url: String?, view: ImageView) {
        view.tag = url
        val ready = url?.let(memory::get)
        view.setImageBitmap(ready)
        if (url == null || ready != null) return
        worker.execute {
            // The row may show another video by now.
            if (view.tag != url) return@execute
            val bitmap = runCatching { load(url) }.getOrNull() ?: return@execute
            memory.put(url, bitmap)
            main.post { if (view.tag == url) view.setImageBitmap(bitmap) }
        }
    }

    fun close() {
        worker.shutdownNow()
    }

    private fun load(url: String): Bitmap? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            return connection.inputStream.use(BitmapFactory::decodeStream)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val THREADS = 4
        const val TIMEOUT_MS = 10_000
        const val CACHE_BYTES = 12 * 1024 * 1024
    }
}
