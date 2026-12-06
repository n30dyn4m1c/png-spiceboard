@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.components

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.ui.LocalAppContainer
import java.io.File

/** Small, memory-friendly preview decoded off the main thread at display size. */
@Composable
fun PhotoThumbnail(name: String, size: Dp, modifier: Modifier = Modifier) {
    val store = LocalAppContainer.current.photos
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, name, px) {
        value = store.thumbnail(name, px)?.asImageBitmap()
    }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Photo capture with the phone's camera app. The pending file path is kept in saved state:
 * on 2 GB phones Android often kills this app while the camera is open, and the result must
 * still find its way back into the (restored) form.
 */
@Composable
fun PhotoField(
    label: String,
    photos: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    max: Int = 4,
    required: Boolean = false,
    error: ValidationError? = null,
) {
    val store = LocalAppContainer.current.photos
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = pendingPath
        pendingPath = null
        if (path == null) return@rememberLauncherForActivityResult
        if (!ok) {
            File(path).delete()
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            val name = store.importCapture(File(path))
            busy = false
            if (name != null) onAdd(name) else Toast.makeText(context, R.string.photo_failed, Toast.LENGTH_LONG).show()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(label, required)
        if (photos.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                photos.forEach { name ->
                    Box {
                        PhotoThumbnail(name, 96.dp)
                        FilledTonalIconButton(
                            onClick = { onRemove(name) },
                            modifier = Modifier.align(Alignment.TopEnd).size(36.dp),
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.photo_remove))
                        }
                    }
                }
            }
        }
        if (photos.size < max) {
            OutlinedButton(
                onClick = {
                    val (file, uri) = store.newCaptureTarget()
                    pendingPath = file.path
                    try {
                        launcher.launch(uri)
                    } catch (e: ActivityNotFoundException) {
                        pendingPath = null
                        Toast.makeText(context, R.string.photo_no_camera, Toast.LENGTH_LONG).show()
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget),
            ) {
                Icon(painterResource(R.drawable.ic_camera), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(if (busy) R.string.photo_processing else R.string.photo_take),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        ErrorLine(error)
    }
}
