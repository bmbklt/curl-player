package app.mpvnova.player.lingo.cast

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import app.mpvnova.player.R
import app.mpvnova.player.lingo.lingoDeviceName

/** Waits for streams from phones in the background, see [CastReceiver]. */
internal class CastReceiverService : Service() {
    private val pairings by lazy { CastPairings(this) }
    private val server = CastServer(CastServer.PORT, { lingoDeviceName() }, ::play)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showNotification()
        // Taken if another build of the app is on the TV too; tried again when a screen opens.
        if (server.start() == null) {
            Log.w(TAG, "Port ${CastServer.PORT} is taken, no streams from phones")
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        server.stop()
        super.onDestroy()
    }

    /** On a server thread. */
    private fun play(request: CastRequest): CastReply {
        val allowed = pairings.isAllowed(request.token)
        val refused = if (allowed) null else CastApproval.ask(this, request.sender, request.stream.title)
        val reply = refused ?: run {
            if (!allowed) pairings.allow(request.token, request.sender)
            CastPlayback.play(this, request.stream, request.sender)
        }
        Log.i(TAG, "stream from a phone: $reply")
        return reply
    }

    private fun showNotification() {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_MIN)
                .setName(getString(R.string.lingo_pref_category_cast))
                .build(),
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.lingo_ic_cast_24)
            .setContentTitle(getString(R.string.lingo_cast_waiting))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        private const val TAG = "LingoCast"
        private const val CHANNEL = "lingo_cast"
        private const val NOTIFICATION_ID = 45871

        @Volatile
        var running = false
            private set
    }
}
