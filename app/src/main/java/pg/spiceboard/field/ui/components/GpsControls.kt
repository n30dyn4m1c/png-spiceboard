@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.components

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.Geo
import pg.spiceboard.field.domain.GeoPoint
import pg.spiceboard.field.domain.GpsFix
import pg.spiceboard.field.domain.GpsQuality
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.ui.LocalAppContainer
import pg.spiceboard.field.ui.formatCoord
import pg.spiceboard.field.ui.formatHa
import pg.spiceboard.field.ui.theme.PendingAmber
import pg.spiceboard.field.ui.theme.PoorRed
import pg.spiceboard.field.ui.theme.SyncedGreen
import kotlin.math.roundToInt

/** Permission + "location switched on" checks, re-checked whenever the screen resumes. */
private class GpsReadiness(hasPermission: Boolean, gpsOn: Boolean) {
    var hasPermission by mutableStateOf(hasPermission)
    var gpsOn by mutableStateOf(gpsOn)
    val ready: Boolean get() = hasPermission && gpsOn
}

@Composable
private fun rememberGpsReadiness(): GpsReadiness {
    val location = LocalAppContainer.current.location
    val state = remember { GpsReadiness(location.hasPermission(), location.isGpsEnabled()) }
    LifecycleResumeEffect(Unit) {
        state.hasPermission = location.hasPermission()
        state.gpsOn = location.isGpsEnabled()
        onPauseOrDispose { }
    }
    return state
}

/** Shows the button that fixes whichever precondition is missing. */
@Composable
private fun GpsPrerequisitePrompt(state: GpsReadiness, onGranted: () -> Unit) {
    val context = LocalContext.current
    val location = LocalAppContainer.current.location
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        state.hasPermission = location.hasPermission()
        if (state.hasPermission) onGranted()
    }
    if (!state.hasPermission) {
        Text(stringResource(R.string.gps_permission_needed), style = MaterialTheme.typography.bodyMedium)
        BigButton(
            text = stringResource(R.string.gps_allow),
            onClick = {
                launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
            modifier = Modifier.fillMaxWidth(),
        )
    } else if (!state.gpsOn) {
        Text(stringResource(R.string.gps_turn_on_hint), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget),
        ) { Text(stringResource(R.string.gps_open_settings)) }
    }
}

/** Collects live GPS readings only while [active]; stops (and saves battery) otherwise. */
@Composable
private fun liveFix(active: Boolean): GpsFix? {
    val location = LocalAppContainer.current.location
    var live by remember { mutableStateOf<GpsFix?>(null) }
    if (active) {
        LaunchedEffect(Unit) {
            live = null
            location.fixes().collect { live = it }
        }
    }
    return live
}

@Composable
private fun AccuracyLine(fix: GpsFix) {
    val quality = Geo.quality(fix.accuracyM)
    val (color, label) = when (quality) {
        GpsQuality.GOOD -> SyncedGreen to R.string.gps_quality_good
        GpsQuality.FAIR -> PendingAmber to R.string.gps_quality_fair
        GpsQuality.POOR -> PoorRed to R.string.gps_quality_poor
    }
    Text(
        stringResource(R.string.gps_accuracy, fix.accuracyM.roundToInt(), stringResource(label)),
        color = color,
        style = MaterialTheme.typography.titleMedium,
    )
    if (!Geo.isInsidePng(fix.lat, fix.lng)) {
        Text(stringResource(R.string.gps_outside_png), color = PoorRed, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun GpsCardHeader(title: String, required: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_gps), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(if (required) "$title *" else title, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Captures one GPS point. The officer sees live accuracy and decides when to accept it:
 * waiting 30 s for 8 m is usually worth it, but under heavy shade 25 m may be the best on offer.
 */
@Composable
fun GpsPointField(
    label: String,
    captured: GpsFix?,
    onCapture: (GpsFix) -> Unit,
    onClear: () -> Unit,
    required: Boolean = false,
    error: ValidationError? = null,
) {
    val readiness = rememberGpsReadiness()
    var tracking by rememberSaveable { mutableStateOf(false) }
    val live = liveFix(active = tracking && readiness.ready && captured == null)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GpsCardHeader(label, required)
            when {
                captured != null -> {
                    Text(
                        stringResource(R.string.gps_saved, formatCoord(captured.lat), formatCoord(captured.lng), captured.accuracyM.roundToInt()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = SyncedGreen,
                    )
                    TextButton(onClick = { onClear(); tracking = true }) { Text(stringResource(R.string.gps_retake)) }
                }
                !readiness.ready -> GpsPrerequisitePrompt(readiness, onGranted = { tracking = true })
                !tracking -> BigButton(
                    text = stringResource(R.string.gps_start),
                    onClick = { tracking = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                live == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.gps_searching), style = MaterialTheme.typography.bodyMedium)
                }
                else -> {
                    AccuracyLine(live)
                    BigButton(
                        text = stringResource(R.string.gps_use_this),
                        onClick = { onCapture(live); tracking = false },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            ErrorLine(error)
        }
    }
}

/**
 * "Walk the boundary": the officer walks round the plot and taps at each corner.
 * Good enough for smallholder plots; proper polygon editing on a map is a later phase.
 */
@Composable
fun BoundaryWalkField(
    points: List<GeoPoint>,
    onAddPoint: (GeoPoint) -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onUseArea: (Double) -> Unit,
    error: ValidationError? = null,
) {
    val readiness = rememberGpsReadiness()
    var walking by rememberSaveable { mutableStateOf(false) }
    val live = liveFix(active = walking && readiness.ready)
    val area = Geo.polygonAreaHa(points)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GpsCardHeader(stringResource(R.string.boundary_title), required = false)
            Text(stringResource(R.string.boundary_hint), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.boundary_points, points.size), style = MaterialTheme.typography.bodyLarge)
            if (points.size >= 3) {
                Text(stringResource(R.string.boundary_area, formatHa(area)), style = MaterialTheme.typography.titleMedium)
            }
            when {
                !readiness.ready -> GpsPrerequisitePrompt(readiness, onGranted = { walking = true })
                !walking -> OutlinedButton(
                    onClick = { walking = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget),
                ) { Text(stringResource(R.string.boundary_start)) }
                live == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.gps_searching))
                }
                else -> {
                    AccuracyLine(live)
                    BigButton(
                        text = stringResource(R.string.boundary_add_corner),
                        onClick = { onAddPoint(GeoPoint(live.lat, live.lng)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (points.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onUndo) { Text(stringResource(R.string.boundary_undo)) }
                    TextButton(onClick = { onClear(); walking = false }) { Text(stringResource(R.string.boundary_clear)) }
                    if (points.size >= 3) {
                        TextButton(onClick = { onUseArea(area); walking = false }) { Text(stringResource(R.string.boundary_use_area)) }
                    }
                }
            }
            ErrorLine(error)
        }
    }
}
