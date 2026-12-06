package pg.spiceboard.field.device

import android.content.SharedPreferences
import java.util.UUID

/**
 * A random per-install ID stamped on every record. We avoid IMEI/ANDROID_ID: they need
 * extra permissions or change on reset, and a random ID is all the server needs to tell
 * phones apart.
 */
class DeviceIdentity(prefs: SharedPreferences) {
    val deviceId: String = prefs.getString(KEY, null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString(KEY, it).apply()
    }

    private companion object {
        const val KEY = "device_id"
    }
}
