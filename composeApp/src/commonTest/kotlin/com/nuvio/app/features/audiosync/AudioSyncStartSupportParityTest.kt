package com.nuvio.app.features.audiosync

import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AudioSyncStartSupportParityTest {
    private data class Result(
        val scoreBits: Long,
        val hits: Int,
        val cues: Int,
        val scenes: Int,
        val strongScenes: Int,
    )

    // Independent exhaustive pre-change oracle, including circular placements and exact
    // accumulation order. Do not use the optimized index search in this fixture.
    private fun exhaustive(
        rises: List<SpeechSegment>,
        track: SubtitleSpeechTrack,
        scale: Double,
        shiftMs: Double,
    ): Result {
        fun centreScore(values: DoubleArray): Double {
            val mean = values.average()
            val sd = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
            return if (sd > 0) (values[values.size / 2] - mean) / sd else 0.0
        }
        val centre = 100
        val sums = DoubleArray(2 * centre + 1)
        val localSums = DoubleArray(sums.size)
        var hits = 0
        var strongScenes = 0
        var scenes = 0
        var cues = 0
        for (part in rises) {
            val p = part.probabilities
            if (p.size < 10 * (1_000.0 / SpeechTimeline.FRAME_DURATION_MS)) continue
            var local = 0
            localSums.fill(0.0)
            for (start in track.startsMs) {
                val frame = ((start * scale + shiftMs + SubtitleAudioAligner.DETECTOR_BIAS_MS) /
                    SpeechTimeline.FRAME_DURATION_MS).roundToInt() - part.fromFrame
                if (frame !in p.indices || p[frame].isNaN()) continue
                cues++
                if (p[frame] >= 0.18f) local++
                for (i in sums.indices) {
                    val j = (frame + (i - centre) * 4).mod(p.size)
                    if (!p[j].isNaN()) localSums[i] += p[j].toDouble()
                }
            }
            hits += local
            for (i in sums.indices) sums[i] += localSums[i]
            if (local >= 2) {
                scenes++
                if (centreScore(localSums) >= 1.5) strongScenes++
            }
        }
        return Result(centreScore(sums).toBits(), hits, cues, scenes, strongScenes)
    }

    private fun assertSame(
        rises: List<SpeechSegment>,
        track: SubtitleSpeechTrack,
        scale: Double,
        shiftMs: Double,
    ) {
        val expected = exhaustive(rises, track, scale, shiftMs)
        val actual = AudioSyncTracker.startSupport(rises, track, scale, shiftMs)
        assertEquals(
            expected,
            Result(actual.score.toBits(), actual.hits, actual.cues, actual.scenes, actual.strongScenes),
            "scale=$scale shift=$shiftMs windows=${rises.map { it.fromFrame to it.probabilities.size }}",
        )
    }

    private fun track(starts: List<Long>): SubtitleSpeechTrack =
        SubtitleSpeechTrack.fromCues(starts.map { Triple(it, it + 20L, "") })

    private fun samples(seed: Int, size: Int): FloatArray {
        val random = Random(seed)
        return FloatArray(size) { if (random.nextInt(7) == 0) Float.NaN else random.nextFloat() }
    }

    @Test
    fun circularPlacementAndRoundedBoundaryParity() {
        // Start positions exactly on the rounded boundary, exactly before/after, duplicate
        // rounded starts, and 313/314/799/800/801-frame wraps (some need repeated wrapping).
        val frameMs = SpeechTimeline.FRAME_DURATION_MS.toLong()
        for (size in listOf(312, 313, 314, 799, 800, 801)) {
            val from = 1000
            val centres = listOf(from - 1, from, from + 1, from + size - 1, from + size)
            val starts = centres.flatMap { frame ->
                listOf(-17L, -16L, -15L, 0L, 15L, 16L, 17L).map { offset ->
                    frame * frameMs - SubtitleAudioAligner.DETECTOR_BIAS_MS.toLong() + offset
                }
            }.reversed()
            val data = samples(size, size).also { it[0] = 0.8f; it[it.lastIndex] = 0.9f }
            assertSame(listOf(SpeechSegment(from, data)), track(starts), 1.0, 0.0)
        }
    }

    @Test
    fun sparseFeatureLengthScansRetainExactResults() {
        val starts = List(1800) { i -> i * 4_000L + (i % 5) * 13L }
        val windows = List(18) { i -> SpeechSegment(i * 12_000, samples(i, 937)) }
        val subtitle = track(starts)
        for (scale in listOf(0.96, 0.999, 1.0, 1.001, 25.0 / 24.0)) {
            for (shift in listOf(-35_000.0, -16.0, 0.0, 16.0, 72_000.0)) {
                assertSame(windows, subtitle, scale, shift)
            }
        }
    }

    @Test
    fun randomOverlapsEmptyWindowsAndDenseDialogueStayExact() {
        repeat(20) { seed ->
            val random = Random(seed)
            val starts = List(350) { random.nextLong(0L, 180_000L) }
            val subtitle = track(starts)
            val windows = listOf(
                SpeechSegment(0, samples(seed, 1200)),
                SpeechSegment(240, samples(seed + 100, 901)),
                SpeechSegment(3_000, samples(seed + 200, 200)),
                SpeechSegment(5_000, FloatArray(900) { Float.NaN }),
            )
            for (scale in listOf(0.999, 1.0, 1.0416666666666667)) {
                assertSame(windows, subtitle, scale, random.nextDouble(-8_000.0, 8_000.0))
            }
        }
        assertSame(emptyList(), track(emptyList()), 1.0, 0.0)
        assertSame(listOf(SpeechSegment(0, FloatArray(400))), track(emptyList()), 1.0, 0.0)
        // Derived onset tracks include negative starts, even though source cues do not.
        val onsetTrack = track(listOf(0L, 10L, 80L, 1_000L, Long.MAX_VALUE - 100)).starts
        val extremeSamples = samples(1234, 801).also {
            it[0] = Float.POSITIVE_INFINITY
            it[1] = Float.NEGATIVE_INFINITY
            it[2] = -0.0f
        }
        val onsetWindows = listOf(SpeechSegment(0, extremeSamples), SpeechSegment(100, samples(2, 313)))
        for (scale in listOf(Double.MIN_VALUE, 1.0, Double.MAX_VALUE)) {
            assertSame(onsetWindows, onsetTrack, scale, 0.0)
        }
    }

    @Test
    fun nonMonotoneAndOverflowFallbackRetainsLegacyBehavior() {
        val subtitle = track(listOf(0, 20, 32, 800, 1200, 12_800, Long.MAX_VALUE - 100))
        val windows = listOf(
            SpeechSegment(-100, samples(1, 313)),
            SpeechSegment(0, samples(2, 801)),
            SpeechSegment(Int.MAX_VALUE - 100, samples(3, 400)),
        )
        for ((scale, shift) in listOf(
            -1.0 to 4_000.0,
            0.0 to 0.0,
            1.0 to -Double.MAX_VALUE,
            1.0 to Double.MAX_VALUE,
            Double.MAX_VALUE to -Double.MAX_VALUE,
            1.0 to Double.POSITIVE_INFINITY,
            1.0 to Double.NEGATIVE_INFINITY,
        )) {
            assertSame(windows, subtitle, scale, shift)
        }
        assertFailsWith<IllegalArgumentException> { exhaustive(windows, subtitle, Double.NaN, 0.0) }
        assertFailsWith<IllegalArgumentException> { AudioSyncTracker.startSupport(windows, subtitle, Double.NaN, 0.0) }
    }
}
