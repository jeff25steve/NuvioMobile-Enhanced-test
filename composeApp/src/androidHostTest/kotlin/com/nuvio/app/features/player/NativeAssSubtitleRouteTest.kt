package com.nuvio.app.features.player

import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeAssSubtitleRouteTest {
    @Test
    fun replacingNativeAssWithSidecarClearsOldNativeExternalFirst() {
        val events = mutableListOf<String>()
        var externalAssVisible = true
        val useNative = useNativeAssAddonSubtitleRoute(MimeTypes.APPLICATION_SUBRIP) {
            externalAssVisible = false
            events += "native-clear"
        }
        assertFalse(useNative)
        assertFalse(externalAssVisible)
        events += "sidecar-attach"
        assertEquals(listOf("native-clear", "sidecar-attach"), events)
    }

    @Test
    fun replacingNativeAssWithOtherMedia3RoutesClearsNativeExternal() {
        for (mime in listOf(MimeTypes.TEXT_VTT, MimeTypes.APPLICATION_TTML)) {
            var clears = 0
            assertFalse(useNativeAssAddonSubtitleRoute(mime) { clears++ })
            assertEquals(1, clears)
        }
    }

    @Test
    fun switchingBetweenNativeAssTracksRetainsOldUntilReplacementIsReady() {
        var clears = 0
        assertTrue(useNativeAssAddonSubtitleRoute(MimeTypes.TEXT_SSA) { clears++ })
        assertEquals(0, clears)
    }
}
