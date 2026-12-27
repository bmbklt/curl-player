package app.mpvnova.player.lingo

import android.content.Context
import android.os.Build
import android.provider.Settings

/** The name the user gave this device ("Redmi Pad"), for lists on other devices. */
internal fun Context.lingoDeviceName(): String =
    Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)
        ?.takeIf { it.isNotBlank() } ?: Build.MODEL
