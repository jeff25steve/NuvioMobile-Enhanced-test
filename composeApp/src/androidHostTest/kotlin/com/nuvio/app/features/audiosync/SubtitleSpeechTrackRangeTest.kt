package com.nuvio.app.features.audiosync

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals

class SubtitleSpeechTrackRangeTest {
    private fun linearCount(track: SubtitleSpeechTrack, from: Double, to: Double, scale: Double, shift: Double): Int =
        track.startsMs.indices.count { i ->
            track.endsMs[i] * scale + shift > from && track.startsMs[i] * scale + shift < to
        }

    private fun linearRender(track: SubtitleSpeechTrack, fromFrame: Int, size: Int, scale: Double): DoubleArray {
        val out = DoubleArray(size)
        if (out.isEmpty()) return out
        for (i in track.startsMs.indices) {
            val a = track.startsMs[i] * scale / SpeechTimeline.FRAME_DURATION_MS - fromFrame
            val b = track.endsMs[i] * scale / SpeechTimeline.FRAME_DURATION_MS - fromFrame
            if (b <= 0.0 || a >= out.size) continue
            val start = a.coerceAtLeast(0.0)
            val end = b.coerceAtMost(out.size.toDouble())
            val first = start.toInt()
            val last = end.toInt()
            if (first == last) out[first] += end - start
            else {
                out[first] += first + 1 - start
                for (f in first + 1 until last) out[f] += 1.0
                if (last < out.size) out[last] += end - last
            }
        }
        for (i in out.indices) if (out[i] > 1.0) out[i] = 1.0
        return out
    }

    @Test
    fun boundedQueriesMatchLinearOracleAcrossOverlappingUnsortedCues() {
        val random = Random(254)
        val cues = List(750) {
            val start = random.nextLong(0, 7_200_000)
            Triple(start, start + random.nextLong(1, 20_000), "dialogue")
        }.shuffled(random)
        val track = SubtitleSpeechTrack.fromCues(cues)
        for (source in listOf(track, track.starts)) {
            repeat(400) {
                val scale = listOf(1.0, 25.0 / 23.976, 23.976 / 25.0, 0.999)[it % 4]
                val frame = random.nextInt(-800, 230_000)
                val frames = random.nextInt(0, 600)
                val from = frame * SpeechTimeline.FRAME_DURATION_MS
                val to = from + random.nextDouble(0.0, 90_000.0)
                val shift = random.nextDouble(-60_000.0, 60_000.0)
                assertEquals(linearCount(source, from, to, scale, shift), source.countCuesIn(from, to, scale, shift))
                assertContentEquals(linearRender(source, frame, frames, scale), source.render(frame, frame + frames, scale))
            }
            // Exact long-window samples as well as tiny spot windows.
            repeat(8) {
                val frame = random.nextInt(0, 205_000)
                val frames = 18_750
                val scale = if (it % 2 == 0) 25.0 / 24.0 else 1.0
                assertContentEquals(linearRender(source, frame, frames, scale), source.render(frame, frame + frames, scale))
            }
        }
    }

    @Test
    fun preciseBoundaryAndUnusualArgumentsRetainExistingSemantics() {
        val track = SubtitleSpeechTrack.fromCues(listOf(
            Triple(0L, 19_999L, "long overlap"), Triple(32L, 64L, "edge"),
            Triple(19_999L, 20_000L, "edge"), Triple(Long.MAX_VALUE - 5, Long.MAX_VALUE, "extreme"),
        ))
        for (source in listOf(track, track.starts)) {
            for (scale in listOf(1.0, 25.0 / 24.0, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
                for ((from, to) in listOf(0.0 to 32.0, 32.0 to 64.0, 64.0 to 64.0, 20_000.0 to 19_999.0,
                    Double.NaN to 100.0, 0.0 to Double.POSITIVE_INFINITY)) {
                    assertEquals(linearCount(source, from, to, scale, 0.0), source.countCuesIn(from, to, scale, 0.0))
                }
            }
            val nearLimit = Long.MAX_VALUE.toDouble()
            for (shift in listOf(0.0, -nearLimit)) {
                for ((from, to) in listOf((nearLimit - 4096.0) to nearLimit, -2048.0 to 2048.0)) {
                    assertEquals(linearCount(source, from, to, 1.0, shift), source.countCuesIn(from, to, 1.0, shift))
                }
            }
            for (frame in listOf(-3, 0, 1, 2, 623, 624, 1000, Int.MAX_VALUE - 10)) {
                assertContentEquals(linearRender(source, frame, 4, 1.0), source.render(frame, frame + 4, 1.0))
            }
        }
    }
}
