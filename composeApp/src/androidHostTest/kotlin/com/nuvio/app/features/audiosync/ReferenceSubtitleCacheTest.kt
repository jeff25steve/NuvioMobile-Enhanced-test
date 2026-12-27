package com.nuvio.app.features.audiosync

import com.nuvio.app.features.audiosync.asr.BridgeFit
import com.nuvio.app.features.audiosync.asr.ReferenceSubtitle
import com.nuvio.app.features.audiosync.asr.SubtitleBridge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReferenceSubtitleCacheTest {
    private val cues = List(12) {
        val start = 10_000L + it * 9_000L
        Triple(start, start + 1_500L, "dialogue")
    }
    private val bridge = BridgeFit(1.0, 7.0, 0.9, 0.8)

    @Test
    fun inconclusiveLocalFitUsesTheSameFallbackWithoutRepeatingCorrelation() {
        val target = SubtitleSpeechTrack.fromCues(cues)
        val referenceTrack = SubtitleSpeechTrack.fromCues(cues)
        // The real local alignment cannot establish confidence from these 12 cues.
        assertNull(SubtitleBridge.localShiftSec(target, referenceTrack, bridge, 60.0))
        var fits = 0
        val reference = ReferenceSubtitle("reference", cues, bridge) { candidate, ref, fit, sec ->
            fits++
            SubtitleBridge.localShiftSec(candidate, ref, fit, sec)
        }
        repeat(5) {
            assertEquals(7.0, reference.bridgeShiftSecAt(target, 59.0))
            assertEquals(7.0, reference.bridgeShiftSecAt(target, 61.0))
        }
        assertEquals(1, fits, "the same target and time bucket must not recalculate a null fit")
        assertEquals(7.0, reference.bridgeShiftSecAt(target, 65.0))
        assertEquals(2, fits)
        assertEquals(7.0, reference.bridgeShiftSecAt(SubtitleSpeechTrack.fromCues(cues), 60.0))
        assertEquals(3, fits, "a different target must have its own result")
    }

    @Test
    fun successfulZeroShiftAndNoBridgeRemainDistinctFromTheFallback() {
        val target = SubtitleSpeechTrack.fromCues(cues)
        var fits = 0
        val reference = ReferenceSubtitle("reference", cues, bridge) { _, _, _, _ ->
            fits++
            0.0
        }
        repeat(5) { assertEquals(0.0, reference.bridgeShiftSecAt(target, 60.0)) }
        assertEquals(1, fits)
        val sameLanguage = ReferenceSubtitle("same", cues, null) { _, _, _, _ ->
            error("a missing bridge must not invoke alignment")
        }
        assertEquals(0.0, sameLanguage.bridgeShiftSecAt(target, 60.0))
    }
}
