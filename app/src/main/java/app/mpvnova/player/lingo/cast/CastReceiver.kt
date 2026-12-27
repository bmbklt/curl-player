package app.mpvnova.player.lingo.cast

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.lingo.settings.LingoSettings

/**
 * The TV's side of "Play on TV" as a whole: keeps [CastReceiverService] running while streams from
 * phones are wanted, and knows the app's open screens.
 *
 * Upstream hook: `CastReceiver.install(this)` in MpvNovaApplication.onCreate.
 */
internal object CastReceiver : Application.ActivityLifecycleCallbacks {
    private const val TAG = "LingoCast"

    /** Main thread only. */
    val players = LinkedHashSet<MPVActivity>()

    @Volatile
    private var startedScreens = 0

    /** Android 10 and later drop screens opened by an app that has none on the display. */
    val canOpenScreens: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || startedScreens > 0

    fun install(app: Application) = app.registerActivityLifecycleCallbacks(this)

    /** Starts or stops the service to match the setting. */
    fun update(context: Context) {
        val service = Intent(context, CastReceiverService::class.java)
        if (!LingoSettings(context).receiveStreams) {
            context.stopService(service)
            return
        }
        try {
            ContextCompat.startForegroundService(context, service)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Android doesn't allow starting the receiver now", e)
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity is MPVActivity) players += activity
    }

    override fun onActivityStarted(activity: Activity) {
        startedScreens++
    }

    override fun onActivityResumed(activity: Activity) {
        if (!CastReceiverService.running) update(activity)
    }

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) {
        startedScreens--
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        if (activity is MPVActivity) players -= activity
    }
}

/** After the TV starts or the app is updated, streams must arrive without opening the app first. */
internal class CastBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            CastReceiver.update(context)
        }
    }
}
