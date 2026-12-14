package com.nuvio.app.features.player

import androidx.media3.common.util.UnstableApi
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(UnstableApi::class)
class HlsInitMapLineEndingTest {
    @Test
    fun raisesOlderVersionAndPreservesCrLfWhenInsertingInitMap() {
        val playlist = listOf(
            "#EXTM3U",
            "#EXT-X-VERSION:4",
            "#EXTINF:6.0,",
            "seg_000.ts",
            "#EXTINF:6.0,",
            "seg_001.ts",
            "#EXT-X-ENDLIST",
        ).joinToString("\r\n", postfix = "\r\n")

        val rewritten = assertNotNull(
            HlsParameterSetInit.insertInitSegment(playlist, "data:video/mp2t;base64,AA==")
        )

        assertTrue(rewritten.contains("#EXT-X-VERSION:6\r\n"))
        assertTrue(rewritten.contains("#EXT-X-MAP:URI=\"data:video/mp2t;base64,AA==\"\r\n#EXTINF"))
        assertFalse(Regex("(?<!\\r)\\n").containsMatchIn(rewritten))
    }
}
