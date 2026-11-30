package uk.tomlowndes.capture

import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.label.ImageLabeling
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import uk.tomlowndes.capture.InventoryIdentify.Label

/** On-phone labels for an Inventory photo (ML Kit, bundled model, no network). */
object InventoryLabeler {
    suspend fun labels(jpeg: ByteArray): List<Label> {
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return emptyList()
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
        return try {
            suspendCancellableCoroutine { cont ->
                labeler.process(InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener { list -> cont.resume(list.map { Label(it.text, it.confidence) }) }
                    .addOnFailureListener { cont.resume(emptyList()) }
            }
        } finally {
            labeler.close()
        }
    }
}
