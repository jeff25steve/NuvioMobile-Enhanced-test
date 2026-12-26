package com.nuvio.app.features.audiosync

import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class DialogueSpotOverlapTest {
    @Test
    fun longOverlappingCueIsNotHiddenByShorterEarlierEndingCue() {
        val track = SubtitleSpeechTrack.fromCues(listOf(
            Triple(160_000L, 179_999L, "long dialogue"),
            Triple(165_000L, 166_000L, "short interruption"),
        ))
        // Candidates are 180s through 200s. Only the timing slack at the early
        // candidates covers the long cue; the shorter cue ends before it.
        assertEquals(listOf(180_000L), DialogueSpotPlanner.plan(listOf(track), 590_000L, 1, 30_000L))
    }

    @Test
    fun overlappingCuePlansMatchExhaustiveSingleSectionReference() {
        val random = Random(82)
        repeat(150) {
            val cues = List(25) {
                val start = random.nextLong(140_000L, 240_000L)
                Triple(start, start + random.nextLong(1L, 20_000L), "dialogue")
            }.shuffled(random)
            val track = SubtitleSpeechTrack.fromCues(cues)
            var best = 190_000L
            var bestScore = 0.0
            for (spot in 180_000L..200_000L step 5_000L) {
                val score = exhaustiveScore(track, spot)
                if (score > bestScore) {
                    best = spot
                    bestScore = score
                }
            }
            assertEquals(listOf(best), DialogueSpotPlanner.plan(listOf(track), 590_000L, 1, 30_000L))
        }
    }

    private fun exhaustiveScore(track: SubtitleSpeechTrack, spot: Long): Double {
        fun overlap(a: Long, b: Long, from: Long, to: Long): Double =
            (minOf(b, to) - maxOf(a, from)).coerceAtLeast(0L).toDouble()
        val outerFrom = spot - 10_000L
        val outerTo = spot + 40_000L
        val relevant = track.startsMs.indices.filter { track.endsMs[it] > outerFrom && track.startsMs[it] < outerTo }
        val covered = relevant.sumOf { i ->
            val inner = overlap(track.startsMs[i], track.endsMs[i], spot, spot + 30_000L)
            inner + 0.5 * (overlap(track.startsMs[i], track.endsMs[i], outerFrom, outerTo) - inner)
        }
        val gaps = relevant.zipWithNext { a, b -> (track.startsMs[b] - track.startsMs[a]).toDouble() }
        val weighted = if (gaps.size < 2) covered else {
            val mean = gaps.sum() / gaps.size
            val variation = if (mean > 0) sqrt((gaps.sumOf { it * it } / gaps.size - mean * mean).coerceAtLeast(0.0)) / mean else 0.0
            covered * (1.0 + variation.coerceAtMost(1.0))
        }
        val openingFrom = spot - 20_000L
        val openingTo = spot + 28_000L
        val opening = track.startsMs.indices.sumOf { i -> overlap(track.startsMs[i], track.endsMs[i], openingFrom, openingTo) }
        return weighted * (0.5 + (opening / (openingTo - openingFrom)).coerceAtMost(1.0))
    }
}
