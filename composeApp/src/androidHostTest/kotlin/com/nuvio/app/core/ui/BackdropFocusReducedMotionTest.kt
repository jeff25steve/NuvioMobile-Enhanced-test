package com.nuvio.app.core.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import coil3.asImage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackdropFocusReducedMotionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun reducedMotionImmediatelyUsesTheSameSalientCropWithoutTheDefaultPan() {
        // Use the real Android sampler on a local synthetic raster, no network,
        // new image loader, or mock saliency calculation.
        val pixels = IntArray(96 * 54) { 0xFF202830.toInt() }
        for (y in 10 until 40) {
            for (x in 70 until 90) {
                pixels[y * 96 + x] = if ((x + y) % 2 == 0) 0xFFE0A080.toInt() else 0xFF802010.toInt()
            }
        }
        val bitmap = Bitmap.createBitmap(pixels, 96, 54, Bitmap.Config.ARGB_8888)
        val state = BackdropFocusState("test-static-focus-raster", null)
        try {
            state.onImageLoaded(bitmap.asImage())
            runBlocking { state.process() }
        } finally {
            bitmap.recycle()
        }
        assertFalse(state.wasCached)
        assertTrue(requireNotNull(state.profile).horizontalBias(0.5f) > 0.82f)
        var reducedX = 0
        var defaultX = 0
        val image = IntSize(160, 90)
        val viewport = IntSize(80, 90)

        compose.mainClock.autoAdvance = false
        compose.setContent {
            val reduced = state.focusedAlignment(Alignment.Center, animate = false)
            val animated = state.focusedAlignment(Alignment.Center)
            SideEffect {
                reducedX = reduced.align(image, viewport, LayoutDirection.Ltr).x
                defaultX = animated.align(image, viewport, LayoutDirection.Ltr).x
            }
        }
        var initialReducedX = 0
        compose.runOnIdle {
            assertTrue(reducedX < -70, "Reduced-motion framing must immediately show the salient right region.")
            assertTrue(defaultX > reducedX, "Existing default mode must still begin its focus transition.")
            initialReducedX = reducedX
        }
        compose.mainClock.advanceTimeBy(600L)
        compose.runOnIdle {
            assertEquals(initialReducedX, reducedX)
            assertEquals(reducedX, defaultX, "The existing default pan must end at the same crop.")
        }
    }

    @Test
    fun unavailableProfileRetainsOriginalAlignmentForBothMotionModes() {
        val noProfile = BackdropFocusState(null, null)
        compose.setContent {
            val reduced = noProfile.focusedAlignment(Alignment.TopCenter, animate = false)
            val animated = noProfile.focusedAlignment(Alignment.TopCenter)
            SideEffect {
                assertEquals(Alignment.TopCenter, reduced)
                assertEquals(Alignment.TopCenter, animated)
            }
        }
    }
}
