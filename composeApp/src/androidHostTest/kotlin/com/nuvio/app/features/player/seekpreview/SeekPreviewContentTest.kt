package com.nuvio.app.features.player.seekpreview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeekPreviewContentTest {
    @Test
    fun rejectsBlackTransparentAndNearBlackCompressionNoise() {
        for (color in listOf(0xff000000.toInt(), 0x00ffffff, 0xff020301.toInt())) {
            assertFalse(hasSeekPreviewContent(320, 180) { pixels, _, _ -> pixels.fill(color) })
        }
    }

    @Test
    fun preservesDarkScenesAndSmallDetailsOutsideTheCenter() {
        for (row in 0 until 19) {
            assertTrue(hasSeekPreviewContent(11, 19) { pixels, start, count ->
                pixels.fill(0xff000000.toInt())
                if (row in start until start + count) pixels[(row - start) * 11 + 10] = 0xff000008.toInt()
            })
        }
    }

    @Test
    fun ordinaryFrameNeedsOnlyOneSmallRead() {
        var calls = 0
        assertTrue(hasSeekPreviewContent(320, 180) { pixels, start, count ->
            assertTrue(90 in start until start + count)
            assertTrue(pixels.size <= 320 * 4)
            calls++
            pixels.fill(-1)
        })
        assertEquals(1, calls)
    }
}

class SeekPreviewDecodeTest {
    @Test
    fun cacheHitsNeverNeedAnotherConnection() {
        assertFalse(shouldDecodeSeekPreview(cached = true, scrubbing = true, buffering = false, speculationAllowed = true))
        assertFalse(shouldDecodeSeekPreview(cached = true, scrubbing = false, buffering = false, speculationAllowed = true))
    }

    @Test
    fun delayedWarmupMustStillBeAllowedWhenItRuns() {
        assertFalse(shouldDecodeSeekPreview(false, false, true, true))
        assertFalse(shouldDecodeSeekPreview(false, false, false, false))
        assertTrue(shouldDecodeSeekPreview(false, false, false, true))
        assertTrue(shouldDecodeSeekPreview(false, true, true, false))
    }
}
