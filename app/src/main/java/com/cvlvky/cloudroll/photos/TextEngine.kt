package com.cvlvky.cloudroll.photos

import android.graphics.Bitmap
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What a photo shows, in words: the text in it and a few things seen (food, car, building…). */
data class PhotoWords(val text: String, val labels: List<String>)

/** Thrown while Google Play services is still fetching the reading tools (first use only). */
class ToolsNotReady : Exception("Getting the photo reading tools from Google Play services")

/**
 * Reads photos on the phone with ML Kit (from Google Play services): Latin-script text, and labels
 * for what is in the picture. Nothing leaves the phone.
 */
class TextEngine : AutoCloseable {
    private val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.72f).build())

    suspend fun read(bitmap: Bitmap): PhotoWords {
        val image = InputImage.fromBitmap(bitmap, 0)
        val text = try {
            suspendCancellableCoroutine<String> { cont ->
                reader.process(image)
                    .addOnSuccessListener { cont.resume(it.text) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } catch (e: MlKitException) {
            if (e.errorCode == MlKitException.UNAVAILABLE) throw ToolsNotReady()
            throw e
        }
        val labels = try {
            suspendCancellableCoroutine<List<String>> { cont ->
                labeler.process(image)
                    .addOnSuccessListener { list -> cont.resume(list.sortedByDescending { it.confidence }.take(6).map { it.text }) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } catch (e: MlKitException) {
            if (e.errorCode == MlKitException.UNAVAILABLE) throw ToolsNotReady()
            emptyList()
        }
        return PhotoWords(text, labels)
    }

    override fun close() {
        runCatching { reader.close() }
        runCatching { labeler.close() }
    }
}
