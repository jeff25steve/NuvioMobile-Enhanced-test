package com.nuvio.app.core.ui

import android.app.Application
import android.graphics.Bitmap
import coil3.asImage
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidFocusSamplingTest {
    @Test
    fun sampledPixelsMatchFullReadbackWithoutRecyclingTheImage() {
        val pixels = IntArray(301 * 169) { 0xff000000.toInt() or it }
        val bitmap = Bitmap.createBitmap(pixels, 301, 169, Bitmap.Config.ARGB_8888)
        val actual = requireNotNull(sampleBackdropPixels(bitmap.asImage(), 96))
        val expected = requireNotNull(downsampleArgb(pixels, 301, 169, 96))
        assertContentEquals(expected.pixels, actual.pixels)
        assertFalse(bitmap.isRecycled)
    }
}
