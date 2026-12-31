package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadFailureMessageTest {
    @Test
    fun rejectsArbitraryTransportMessagesEvenWhenTheyContainKnownWords() {
        for (raw in listOf(
            "Unexpected char 0x01 in X-Nuvio-Fixture value: fixture-secret-only",
            "Download failed: https://example.invalid/path?token=fixture-only",
            "Download failed: HTTP 401 token=fixture-only",
            "Could not open /local/fixture-only.mp4",
            "Server returned an invalid download range: fixture-only",
            "Download connection failed\nfixture-only",
            "x".repeat(4_000),
            "",
        )) assertNull(safeDownloadFailureMessage(raw))
        assertNull(safeDownloadFailureMessage(null))
        assertEquals(DownloadFailureKind.Generic.message, downloadFailureForCallback("fixture-only secret"))
        assertEquals("Download failed: HTTP 403", downloadFailureForCallback("Download failed: HTTP 403"))
    }

    @Test
    fun acceptsOnlyExactKnownActionableMessagesAndCanonicalHttpStatus() {
        for (kind in DownloadFailureKind.entries) {
            assertEquals(kind.message, safeDownloadFailureMessage(kind.message))
        }
        for (code in listOf(401, 403, 404, 408, 429, 500, 503)) {
            val value = "Download failed: HTTP $code"
            assertEquals(value, safeDownloadFailureMessage(value))
        }
        for (bad in listOf("099", "600", "0503", "４０１", "401 ", "401\n")) {
            assertNull(safeDownloadFailureMessage("Download failed: HTTP $bad"))
        }
    }

    @Test
    fun legacyKnownRangeErrorsRemainUsefulWithoutRetainingArbitraryText() {
        assertEquals(
            DownloadFailureKind.InvalidRange.message,
            safeDownloadFailureMessage("Server returned partial content without a requested byte range"),
        )
        assertEquals(
            DownloadFailureKind.MissingSource.message,
            safeDownloadFailureMessage("Download source unavailable. Resume to retry."),
        )
    }
}
