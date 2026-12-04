package com.cvlvky.cloudroll.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The editor's turn, flip and crop on a small made-up picture. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class EditorBitmapTest {
    /** 40×20: the left half red, the right half blue. */
    private fun picture(): Bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until 20) for (x in 0 until 40) setPixel(x, y, if (x < 20) Color.RED else Color.BLUE)
    }

    @Test
    fun cropKeepsTheChosenPart() {
        val out = applyEdits(picture(), Edits(crop = CropBox(0.5f, 0f, 1f, 1f)))
        assertEquals(20, out.width)
        assertEquals(20, out.height)
        assertEquals(Color.BLUE, out.getPixel(10, 10))
    }

    @Test
    fun turningSwapsWidthAndHeight() {
        val out = applyEdits(picture(), Edits(turns = 1))
        assertEquals(20, out.width)
        assertEquals(40, out.height)
        // Turned clockwise: what was on the left is now on top.
        assertEquals(Color.RED, out.getPixel(10, 5))
        assertEquals(Color.BLUE, out.getPixel(10, 35))
    }

    @Test
    fun flipMirrors() {
        val out = applyEdits(picture(), Edits(flip = true))
        assertEquals(Color.BLUE, out.getPixel(5, 10))
        assertEquals(Color.RED, out.getPixel(35, 10))
    }
}
