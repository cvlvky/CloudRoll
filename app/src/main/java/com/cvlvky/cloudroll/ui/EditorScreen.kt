package com.cvlvky.cloudroll.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.TgSend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/** The changes made in the editor, applied the same way to the preview and the saved photo. */
data class Edits(
    /** Quarter turns clockwise, 0 to 3, done before [flip]. */
    val turns: Int = 0,
    /** Mirrored left to right, after turning. */
    val flip: Boolean = false,
    /** The part kept, in parts (0 to 1) of the turned photo's width and height. */
    val crop: CropBox = CropBox(),
    /** -1 to 1. */
    val brightness: Float = 0f,
    /** -1 to 1. */
    val contrast: Float = 0f,
    /** -1 (grey) to 1. */
    val saturation: Float = 0f,
    /** -1 (cooler) to 1 (warmer). */
    val warmth: Float = 0f,
) {
    val changed: Boolean get() = this != Edits()
}

data class CropBox(val l: Float = 0f, val t: Float = 0f, val r: Float = 1f, val b: Float = 1f) {
    val w: Float get() = r - l
    val h: Float get() = b - t

    /** The largest box of [ratio] (width / height, in pixels) centred in a photo of [imageRatio]. */
    companion object {
        fun ofRatio(ratio: Float, imageRatio: Float): CropBox {
            if (ratio <= 0f) return CropBox()
            return if (ratio > imageRatio) {
                val h = imageRatio / ratio
                CropBox(0f, (1f - h) / 2f, 1f, (1f + h) / 2f)
            } else {
                val w = ratio / imageRatio
                CropBox((1f - w) / 2f, 0f, (1f + w) / 2f, 1f)
            }
        }
    }
}

/** The colour changes as a 4×5 colour matrix (Android's layout), for the preview and the saved photo. */
fun colourMatrix(e: Edits): FloatArray {
    val c = 1f + e.contrast * 0.6f
    val b = e.brightness * 80f
    val t = (1f - c) * 128f + b
    val s = (1f + e.saturation).coerceIn(0f, 2f)
    // Saturation around the eye's weights for red, green and blue.
    val lr = 0.2126f * (1 - s)
    val lg = 0.7152f * (1 - s)
    val lb = 0.0722f * (1 - s)
    val warm = e.warmth * 18f
    return floatArrayOf(
        c * (lr + s), c * lg, c * lb, 0f, t + warm,
        c * lr, c * (lg + s), c * lb, 0f, t,
        c * lr, c * lg, c * (lb + s), 0f, t - warm,
        0f, 0f, 0f, 1f, 0f,
    )
}

/** Applies [e] to [src]: turn, flip, crop, colours. */
fun applyEdits(src: Bitmap, e: Edits): Bitmap {
    val m = Matrix()
    m.postRotate(90f * e.turns)
    if (e.flip) m.postScale(-1f, 1f)
    val turned = if (e.turns % 4 == 0 && !e.flip) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    val x = (e.crop.l * turned.width).toInt().coerceIn(0, turned.width - 1)
    val y = (e.crop.t * turned.height).toInt().coerceIn(0, turned.height - 1)
    val w = (e.crop.w * turned.width).toInt().coerceIn(1, turned.width - x)
    val h = (e.crop.h * turned.height).toInt().coerceIn(1, turned.height - y)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    if (e.brightness != 0f || e.contrast != 0f || e.saturation != 0f || e.warmth != 0f) {
        paint.colorFilter = ColorMatrixColorFilter(android.graphics.ColorMatrix(colourMatrix(e)))
    }
    canvas.drawBitmap(turned, -x.toFloat(), -y.toFloat(), paint)
    if (turned !== src) turned.recycle()
    return out
}

/** Decodes a photo no bigger than [max] pixels across, the right way up. */
private fun decodeUpright(path: String, max: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
    val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val turn = runCatching {
        when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)
    if (turn == 0f) return bmp
    val m = Matrix().apply { postRotate(turn) }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also { if (it !== bmp) bmp.recycle() }
}

/** Saves a JPEG into Pictures/CloudRoll. True when it worked. */
private fun saveToPhotos(ctx: Context, file: File, name: String): Boolean = try {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CloudRoll")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("No place to save")
    resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
    values.clear()
    values.put(MediaStore.Images.Media.IS_PENDING, 0)
    resolver.update(uri, values, null, null)
    true
} catch (e: Exception) {
    false
}

enum class EditTool { CROP, ADJUST }

/** Quick edit: crop, turn, flip, brightness, contrast, colour and warmth; save or send the result. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(chatId: Long, msgId: Long) {
    val ctx = LocalContext.current
    var media by remember { mutableStateOf<TgMedia?>(null) }
    var path by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var edits by remember { mutableStateOf(Edits()) }
    var tool by remember { mutableStateOf(EditTool.CROP) }
    var aspect by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(chatId, msgId) {
        val m = Repo.media(chatId, msgId)
        media = m
        val p = m?.let { Tg.localPath(it.file, 24) }
        path = p
        preview = p?.let { withContext(Dispatchers.IO) { runCatching { decodeUpright(it, 1600) }.getOrNull() } }
        failed = preview == null
    }
    val turnedPreview: ImageBitmap? = remember(preview, edits.turns, edits.flip) {
        preview?.let { b ->
            if (edits.turns == 0 && !edits.flip) {
                b.asImageBitmap()
            } else {
                val m = Matrix()
                m.postRotate(90f * edits.turns)
                if (edits.flip) m.postScale(-1f, 1f)
                Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true).asImageBitmap()
            }
        }
    }

    /** Makes the edited photo at full size, as a JPEG in the app's cache. */
    suspend fun render(): File? = withContext(Dispatchers.Default) {
        val p = path ?: return@withContext null
        runCatching {
            val full = decodeUpright(p, 4096) ?: return@runCatching null
            val out = applyEdits(full, edits)
            if (out !== full) full.recycle()
            val dir = File(ctx.cacheDir, "edits").apply { mkdirs() }
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000L }?.forEach { it.delete() }
            val f = File(dir, "CloudRoll-edit-${System.currentTimeMillis()}.jpg")
            FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            out.recycle()
            f
        }.getOrNull()
    }

    EditorContent(
        img = turnedPreview,
        failed = failed,
        edits = edits,
        tool = tool,
        aspect = aspect,
        busy = busy,
        canAct = preview != null && !busy,
        onBack = { Nav.back() },
        onReset = {
            edits = Edits()
            aspect = 0
        },
        onSave = {
            busy = true
            UiScope.launch {
                val f = render()
                val ok = f != null && withContext(Dispatchers.IO) { saveToPhotos(ctx, f, f.name) }
                busy = false
                toast(ctx, if (ok) "Saved to Pictures/CloudRoll" else "Couldn't save the photo")
            }
        },
        onSend = { sending = true },
        onEdits = { edits = it },
        onTool = { tool = it },
        onAspect = { aspect = it },
    )
    if (sending) {
        ChatPickerSheet(title = "Send the edited photo to", copyOption = false, onDismiss = { sending = false }) { chat, _ ->
            sending = false
            busy = true
            UiScope.launch {
                val f = render()
                val size = f?.let { BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { o -> BitmapFactory.decodeFile(it.path, o) } }
                val r = if (f != null && size != null) TgSend.sendPhoto(chat, f.path, size.outWidth, size.outHeight) else null
                busy = false
                toast(ctx, if (r != null && r.sent == 1) "Sent to ${Tg.chatTitle(chat)}" else r?.error ?: "Couldn't send the photo")
            }
        }
    }
}

/** The editor's screen from plain values (also drawn in tests). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorContent(
    img: ImageBitmap?,
    failed: Boolean,
    edits: Edits,
    tool: EditTool,
    aspect: Int,
    busy: Boolean,
    canAct: Boolean,
    onBack: () -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit,
    onSend: () -> Unit,
    onEdits: (Edits) -> Unit,
    onTool: (EditTool) -> Unit,
    onAspect: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("Edit") },
            actions = {
                IconButton(enabled = edits.changed && !busy, onClick = onReset) { Icon(Icons.Filled.RestartAlt, "Undo all") }
                IconButton(enabled = canAct, onClick = onSave) { Icon(Icons.Filled.Download, "Save to phone") }
                IconButton(enabled = canAct, onClick = onSend) { Icon(Icons.AutoMirrored.Filled.Send, "Send to a chat") }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            when {
                failed -> Text("This picture can't be edited here.", color = Color.White)
                img == null -> Loading()
                else -> CropCanvas(img, edits, editing = tool == EditTool.CROP) { onEdits(edits.copy(crop = it)) }
            }
            if (busy) Loading()
        }
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding().padding(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ToolButton(Icons.Filled.Crop, "Crop", tool == EditTool.CROP) { onTool(EditTool.CROP) }
                ToolButton(Icons.Filled.Tune, "Adjust", tool == EditTool.ADJUST) { onTool(EditTool.ADJUST) }
                ToolButton(Icons.Filled.RotateRight, "Turn", false) {
                    // Turning swaps width and height: the crop turns with the photo. A flipped photo
                    // still turns clockwise on screen.
                    val c = edits.crop
                    val turns = if (edits.flip) (edits.turns + 3) % 4 else (edits.turns + 1) % 4
                    onEdits(edits.copy(turns = turns, crop = CropBox(1f - c.b, c.l, 1f - c.t, c.r)))
                }
                ToolButton(Icons.Filled.Flip, "Flip", edits.flip) {
                    val c = edits.crop
                    onEdits(edits.copy(flip = !edits.flip, crop = CropBox(1f - c.r, c.t, 1f - c.l, c.b)))
                }
            }
            Spacer(Modifier.height(6.dp))
            when (tool) {
                EditTool.CROP -> Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val ratios = listOf("Free" to 0f, "Square" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f, "16:9" to 16f / 9f, "9:16" to 9f / 16f)
                    ratios.forEachIndexed { i, (label, r) ->
                        FilterChip(selected = aspect == i, onClick = {
                            onAspect(i)
                            if (img != null) onEdits(edits.copy(crop = CropBox.ofRatio(r, img.width.toFloat() / img.height)))
                        }, label = { Text(label) })
                    }
                }
                EditTool.ADJUST -> Column(Modifier.padding(horizontal = 16.dp)) {
                    AdjustSlider("Brightness", edits.brightness) { onEdits(edits.copy(brightness = it)) }
                    AdjustSlider("Contrast", edits.contrast) { onEdits(edits.copy(contrast = it)) }
                    AdjustSlider("Colour", edits.saturation) { onEdits(edits.copy(saturation = it)) }
                    AdjustSlider("Warmth", edits.warmth) { onEdits(edits.copy(warmth = it)) }
                }
            }
        }
    }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) {
            Icon(icon, label, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AdjustSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(92.dp), style = MaterialTheme.typography.bodySmall)
        Slider(value = value, onValueChange = { onChange(if (abs(it) < 0.04f) 0f else it) }, valueRange = -1f..1f, modifier = Modifier.weight(1f))
    }
}

/** The photo with its colours, and a crop box with corners to drag (and the middle to move it). */
@Composable
private fun CropCanvas(img: ImageBitmap, edits: Edits, editing: Boolean, onCrop: (CropBox) -> Unit) {
    val ratio = img.width.toFloat() / img.height
    val handle = with(LocalDensity.current) { 28.dp.toPx() }
    val filter = remember(edits.brightness, edits.contrast, edits.saturation, edits.warmth) {
        ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(colourMatrix(edits)))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(ratio)) {
            Image(img, contentDescription = null, contentScale = ContentScale.Fit, colorFilter = filter, modifier = Modifier.fillMaxSize())
            var box by remember { mutableStateOf(edits.crop) }
            LaunchedEffect(edits.crop) { box = edits.crop }
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(editing) {
                        if (!editing) return@pointerInput
                        var grab = 0 // 1 top-left, 2 top-right, 3 bottom-left, 4 bottom-right, 5 move
                        detectDragGestures(
                            onDragStart = { p ->
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                val c = box
                                fun near(x: Float, y: Float) = abs(p.x - x) < handle && abs(p.y - y) < handle
                                grab = when {
                                    near(c.l * w, c.t * h) -> 1
                                    near(c.r * w, c.t * h) -> 2
                                    near(c.l * w, c.b * h) -> 3
                                    near(c.r * w, c.b * h) -> 4
                                    p.x in c.l * w..c.r * w && p.y in c.t * h..c.b * h -> 5
                                    else -> 0
                                }
                            },
                            onDrag = { change, d ->
                                change.consume()
                                val dx = d.x / size.width
                                val dy = d.y / size.height
                                val c = box
                                val min = 0.08f
                                box = when (grab) {
                                    1 -> c.copy(l = (c.l + dx).coerceIn(0f, c.r - min), t = (c.t + dy).coerceIn(0f, c.b - min))
                                    2 -> c.copy(r = (c.r + dx).coerceIn(c.l + min, 1f), t = (c.t + dy).coerceIn(0f, c.b - min))
                                    3 -> c.copy(l = (c.l + dx).coerceIn(0f, c.r - min), b = (c.b + dy).coerceIn(c.t + min, 1f))
                                    4 -> c.copy(r = (c.r + dx).coerceIn(c.l + min, 1f), b = (c.b + dy).coerceIn(c.t + min, 1f))
                                    5 -> {
                                        val mx = dx.coerceIn(-c.l, 1f - c.r)
                                        val my = dy.coerceIn(-c.t, 1f - c.b)
                                        CropBox(c.l + mx, c.t + my, c.r + mx, c.b + my)
                                    }
                                    else -> c
                                }
                            },
                            onDragEnd = { onCrop(box) },
                            onDragCancel = { onCrop(box) },
                        )
                    },
            ) {
                val w = size.width
                val h = size.height
                val c = box
                val shade = Color.Black.copy(alpha = 0.55f)
                // Everything outside the box is dimmed.
                drawRect(shade, Offset(0f, 0f), Size(w, c.t * h))
                drawRect(shade, Offset(0f, c.b * h), Size(w, h - c.b * h))
                drawRect(shade, Offset(0f, c.t * h), Size(c.l * w, c.h * h))
                drawRect(shade, Offset(c.r * w, c.t * h), Size(w - c.r * w, c.h * h))
                if (editing) {
                    drawRect(Color.White, Offset(c.l * w, c.t * h), Size(c.w * w, c.h * h), style = Stroke(2.dp.toPx()))
                    // Thirds, to help line things up.
                    for (k in 1..2) {
                        val x = (c.l + c.w * k / 3f) * w
                        val y = (c.t + c.h * k / 3f) * h
                        drawLine(Color.White.copy(alpha = 0.4f), Offset(x, c.t * h), Offset(x, c.b * h), 1.dp.toPx())
                        drawLine(Color.White.copy(alpha = 0.4f), Offset(c.l * w, y), Offset(c.r * w, y), 1.dp.toPx())
                    }
                    val r = 7.dp.toPx()
                    listOf(c.l to c.t, c.r to c.t, c.l to c.b, c.r to c.b).forEach { (x, y) ->
                        drawCircle(Color.White, r, Offset(x * w, y * h))
                    }
                }
            }
        }
    }
}
