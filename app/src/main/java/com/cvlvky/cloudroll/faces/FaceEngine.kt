package com.cvlvky.cloudroll.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.suspendCancellableCoroutine
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A face found in a photo: where it is (0 to 1 of the photo), its 192 numbers, and a small picture of it. */
class FoundFace(val box: FloatArray, val emb: FloatArray, val quality: Float, val picture: Bitmap)

/**
 * Finds faces in a photo with ML Kit (its model is inside the app) and turns each into 192 numbers
 * with MobileFaceNet, so faces of one person can be grouped. Everything runs on the phone.
 */
class FaceEngine(context: Context) : AutoCloseable {
    private val detector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.06f)
            .build(),
    )
    private val model: Interpreter = Interpreter(loadModel(context), Interpreter.Options().setNumThreads(2))

    // The model compares two faces at a time: input [2, 112, 112, 3], output [2, 192].
    private val input = ByteBuffer.allocateDirect(2 * SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
    private val output = Array(2) { FloatArray(FaceMath.DIM) }
    private val pixels = IntArray(SIZE * SIZE)

    private fun loadModel(context: Context): MappedByteBuffer {
        val fd = context.assets.openFd(MODEL)
        FileInputStream(fd.fileDescriptor).use { stream ->
            return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }

    private suspend fun detect(bitmap: Bitmap): List<Face> = suspendCancellableCoroutine { cont ->
        detector.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** The faces in [bitmap] worth comparing (big and frontal enough), each with its numbers. */
    suspend fun analyze(bitmap: Bitmap): List<FoundFace> {
        val faces = detect(bitmap).filter { f ->
            FaceMath.usable(f.boundingBox.width(), f.boundingBox.height(), f.headEulerAngleY, f.headEulerAngleX)
        }
        if (faces.isEmpty()) return emptyList()
        val crops = faces.map { crop(bitmap, it) }
        val embs = embed(crops)
        return faces.mapIndexed { i, f ->
            val b = f.boundingBox
            FoundFace(
                floatArrayOf(
                    (b.left.toFloat() / bitmap.width).coerceIn(0f, 1f),
                    (b.top.toFloat() / bitmap.height).coerceIn(0f, 1f),
                    (b.right.toFloat() / bitmap.width).coerceIn(0f, 1f),
                    (b.bottom.toFloat() / bitmap.height).coerceIn(0f, 1f),
                ),
                embs[i],
                FaceMath.quality(minOf(b.width(), b.height()), f.headEulerAngleY, f.headEulerAngleX),
                crops[i],
            )
        }
    }

    /** The face cut out, turned so the eyes are level, as a 112 × 112 picture. */
    private fun crop(src: Bitmap, f: Face): Bitmap {
        val box = f.boundingBox
        val left = f.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val right = f.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val roll = if (left != null && right != null) FaceMath.rollDegrees(left.x, left.y, right.x, right.y) else f.headEulerAngleZ
        val side = FaceMath.cropSide(box.width().toFloat(), box.height().toFloat())
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply {
            postTranslate(-box.exactCenterX(), -box.exactCenterY())
            postRotate(-roll)
            postScale(SIZE / side, SIZE / side)
            postTranslate(SIZE / 2f, SIZE / 2f)
        }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /** 192 numbers per face, normalized (length 1). */
    private fun embed(crops: List<Bitmap>): List<FloatArray> {
        val out = ArrayList<FloatArray>(crops.size)
        var i = 0
        while (i < crops.size) {
            input.rewind()
            // The second slot repeats the first when there is an odd face out.
            fill(crops[i])
            fill(crops.getOrElse(i + 1) { crops[i] })
            input.rewind()
            model.run(input, output)
            out += FaceMath.normalize(output[0].copyOf())
            if (i + 1 < crops.size) out += FaceMath.normalize(output[1].copyOf())
            i += 2
        }
        return out
    }

    /** RGB, each value turned into (x − 127.5) / 128, as MobileFaceNet was trained. */
    private fun fill(b: Bitmap) {
        b.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        for (p in pixels) {
            input.putFloat(((p shr 16 and 0xFF) - 127.5f) / 128f)
            input.putFloat(((p shr 8 and 0xFF) - 127.5f) / 128f)
            input.putFloat(((p and 0xFF) - 127.5f) / 128f)
        }
    }

    override fun close() {
        runCatching { detector.close() }
        runCatching { model.close() }
    }

    companion object {
        const val SIZE = 112
        const val MODEL = "MobileFaceNet.tflite"
    }
}
