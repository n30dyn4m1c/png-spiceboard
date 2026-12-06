package pg.spiceboard.field.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import pg.spiceboard.field.domain.GpsFix

/**
 * Live GPS readings. Works fully offline: satellite GPS needs no signal or data.
 *
 * Uses the Fused Location Provider when Google Play services is present (as the plan
 * recommends), and falls back to the raw GPS provider otherwise, which covers phones
 * without Play services. The screen shows each reading's accuracy and the officer decides
 * when it is good enough, because a cold start under vanilla shade can take minutes.
 */
class LocationService(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun isGpsEnabled(): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
    }

    private fun hasPlayServices(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    /** Readings every ~2 s while collected. Stop collecting to save battery. */
    @SuppressLint("MissingPermission") // callers check hasPermission() first
    fun fixes(): Flow<GpsFix> = callbackFlow {
        if (!hasPermission()) {
            close()
            return@callbackFlow
        }
        if (hasPlayServices()) {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_000L)
                .setMinUpdateIntervalMillis(1_000L)
                .build()
            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    result.lastLocation?.let { trySend(it.toFix()) }
                }
            }
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            awaitClose { client.removeLocationUpdates(callback) }
        } else {
            val lm = context.getSystemService(LocationManager::class.java)
            val listener = LocationListener { location -> trySend(location.toFix()) }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, listener, Looper.getMainLooper())
            awaitClose { lm.removeUpdates(listener) }
        }
    }

    private fun Location.toFix() = GpsFix(
        lat = latitude,
        lng = longitude,
        accuracyM = if (hasAccuracy()) accuracy else 999f,
        timeMillis = time,
    )
}
