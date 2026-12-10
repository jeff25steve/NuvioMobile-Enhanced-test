package com.nuvio.app

import android.content.ComponentCallbacks2
import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidImageMemoryTrimTest {
    @Test
    fun `ui hidden trims image caches but does not clear them`() {
        assertEquals(
            ImageMemoryTrimAction.TRIM_UI,
            imageMemoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN),
        )
        assertEquals(
            ImageMemoryTrimAction.TRIM_UI,
            imageMemoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND - 1),
        )
    }

    @Test
    fun `background pressure clears image caches`() {
        assertEquals(
            ImageMemoryTrimAction.CLEAR_ALL,
            imageMemoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND),
        )
        assertEquals(
            ImageMemoryTrimAction.CLEAR_ALL,
            imageMemoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND + 20),
        )
    }

    @Test
    fun `ordinary foreground levels do not trim image caches`() {
        assertEquals(
            ImageMemoryTrimAction.NONE,
            imageMemoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN - 1),
        )
    }
}
