package pg.spiceboard.field.device

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Takes full-size camera photos and keeps small JPEGs.
 *
 * Photos come from the phone's own camera app (ActivityResultContracts.TakePicture) rather
 * than an in-app CameraX preview: no CAMERA permission, far less code and RAM, and the
 * user's familiar camera. Each photo is then shrunk to at most [MAX_EDGE_PX] on the long
 * edge at JPEG quality [JPEG_QUALITY] (typically 150-300 KB instead of 3-6 MB), which keeps
 * storage and future upload cost low on prepaid data.
 */
class PhotoStore(private val context: Context) {

    private val photoDir: File get() = File(context.filesDir, "photos").apply { mkdirs() }
    private val captureDir: File get() = File(context.cacheDir, "captures").apply { mkdirs() }

    /** Temp file + content URI to hand to the camera app. */
    fun newCaptureTarget(): Pair<File, Uri> {
        val file = File(captureDir, "${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    fun fileFor(name: String): File = File(photoDir, name)

    /** Compresses the captured photo into app storage and returns its file name, or null. */
    suspend fun importCapture(capture: File): String? = withContext(Dispatchers.IO) {
        try {
            if (!capture.exists() || capture.length() == 0L) return@withContext null
            val bitmap = decodeScaled(capture, MAX_EDGE_PX) ?: return@withContext null
            val rotated = rotateFromExif(bitmap, capture)
            val name = "${UUID.randomUUID()}.jpg"
            FileOutputStream(File(photoDir, name)).use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            rotated.recycle()
            name
        } catch (e: OutOfMemoryError) {
            null
        } finally {
            capture.delete()
        }
    }

    fun delete(name: String) {
        fileFor(name).delete()
    }

    /** Small preview for lists and forms. */
    suspend fun thumbnail(name: String, edgePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val f = fileFor(name)
        if (f.exists()) decodeScaled(f, edgePx) else null
    }

    private fun decodeScaled(file: File, maxEdge: Int): Bitmap? {
        // Read only the size first; decoding a 13 MP photo at full size would need ~50 MB.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565 // half the memory of ARGB_8888; no alpha needed
        }
        val decoded = BitmapFactory.decodeFile(file.path, opts) ?: return null
        val longEdge = maxOf(decoded.width, decoded.height)
        if (longEdge <= maxEdge) return decoded
        val scale = maxEdge.toFloat() / longEdge
        val scaled = Bitmap.createScaledBitmap(
            decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true,
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun rotateFromExif(bitmap: Bitmap, source: File): Bitmap {
        val degrees = when (ExifInterface(source.path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private companion object {
        const val MAX_EDGE_PX = 1280
        const val JPEG_QUALITY = 75
    }
}
