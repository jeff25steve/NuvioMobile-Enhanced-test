package com.nuvio.app.features.player

import androidx.media3.common.MediaLibraryInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** Keep the reviewed Media3 version pinned; the native TextOutput path is tested through BidiUtils. */
class PlayerSubtitleRtlFixMediaVersionTest {

    @Test
    fun media3VersionIsReviewedForBidiBehaviour() {
        assertEquals(
            "Media3 version changed: re-verify SubtitlePainter / BidiUtils.wrapText interaction with PlayerSubtitleRtlFix.",
            "1.11.1",
            MediaLibraryInfo.VERSION
        )
    }
}
