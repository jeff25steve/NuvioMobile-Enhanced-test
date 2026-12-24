package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoSyncPeriodicAlignmentTest {
    private val periodic = List(120) { i ->
        SubtitleSyncCue(20_000L + i * 5_000L, 22_000L + i * 5_000L, "Line $i")
    }

    private fun shifted(cues: List<SubtitleSyncCue>, shift: Long) =
        cues.map { SubtitleSyncCue(it.startTimeMs + shift, it.endTimeMs + shift, it.text) }

    @Test
    fun repeatedTimingCannotProveAUniqueDelay() {
        for (target in listOf(periodic, periodic.subList(10, 110))) {
            val result = AutoSyncTimelineRetimer.retime(periodic, shifted(target, 10_000L), 1.0, 0.0, discoverAlignment = true)
            assertFalse(result?.confident == true, "periodic cues cannot disambiguate distant offsets")
        }
    }

    @Test
    fun irregularDialogueStillLocksAtItsTrueOffset() {
        val rng = Random(7)
        var time = 30_000L
        val reference = List(250) { i ->
            val duration = 900L + rng.nextLong(2_600L)
            SubtitleSyncCue(time, time + duration, "Line $i").also {
                time += duration + 1_400L + rng.nextLong(3_800L)
            }
        }
        val result = checkNotNull(AutoSyncTimelineRetimer.retime(reference, shifted(reference, 7_500L), 1.0, 0.0, discoverAlignment = true))
        assertTrue(result.confident)
        assertTrue(abs(result.alignmentInterceptMs + 7_500L) <= 100L)
    }
}
