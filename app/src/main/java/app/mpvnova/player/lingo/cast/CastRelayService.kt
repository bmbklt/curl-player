package app.mpvnova.player.lingo.cast

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.mpvnova.player.R
import java.util.concurrent.CopyOnWriteArrayList

/** Keeps the phone awake and connected while a TV plays through it, see [CastRelay]. */
internal class CastRelayService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val power by lazy {
        (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "curl:relay")
    }

    @Suppress("DEPRECATION") // its replacement only works while the screen is on
    private val wifi by lazy {
        (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "curl:relay")
    }
    private val check = object : Runnable {
        override fun run() {
            sessions.filter { it.idleMinutes() >= MAX_IDLE_MINUTES }.forEach(::end)
            if (sessions.isEmpty()) stopSelf() else main.postDelayed(this, CHECK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showNotification()
        if (intent?.action == ACTION_STOP) sessions.forEach(::end)
        if (sessions.isNotEmpty()) {
            power.acquire(LONGEST_MS)
            if (!wifi.isHeld) wifi.acquire()
        }
        main.removeCallbacks(check)
        main.post(check)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(check)
        sessions.forEach(::end)
        if (power.isHeld) power.release()
        if (wifi.isHeld) wifi.release()
        super.onDestroy()
    }

    private fun showNotification() {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.lingo_btn_cast))
                .build(),
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CastRelayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = getString(R.string.lingo_cast_relay_text)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.lingo_ic_cast_24)
            .setContentTitle(getString(R.string.lingo_cast_relay_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .addAction(0, getString(R.string.lingo_cast_relay_stop), stop)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        private const val CHANNEL = "lingo_cast_relay"
        private const val NOTIFICATION_ID = 45872
        private const val ACTION_STOP = "app.mpvnova.player.lingo.STOP_RELAY"
        private const val CHECK_MS = 60_000L
        private const val MAX_IDLE_MINUTES = 30L
        private const val LONGEST_MS = 12 * 60 * 60 * 1_000L

        private val sessions = CopyOnWriteArrayList<CastRelays>()

        /** While the app is on the screen: Android doesn't let it start this from the background. */
        fun start(context: Context, relays: CastRelays) {
            sessions += relays
            ContextCompat.startForegroundService(context, Intent(context, CastRelayService::class.java))
        }

        /** [relays] now plays on the TV (null: a film that needs none), in place of what was there. */
        fun keepOnly(relays: CastRelays?) = sessions.filter { it !== relays }.forEach(::end)

        /** The service notices within a minute that nothing is left to do. */
        fun end(relays: CastRelays) {
            sessions -= relays
            relays.close()
        }
    }
}
