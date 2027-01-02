package com.nuvio.app.features.audiosync

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class SpeechTimelineTest {
    @Test
    fun firstStretchMatchesFirstSegment() {
        val random = Random(7)
        repeat(200) {
            val timeline = SpeechTimeline()
            var frame = random.nextInt(0, 2_000)
            repeat(random.nextInt(0, 12)) {
                val length = random.nextInt(1, 3_000)
                for (f in frame until frame + length) timeline.record(f, random.nextFloat())
                frame += length + random.nextInt(1, 8_000)
            }
            val joinGap = random.nextInt(1, 5_000)
            val from = random.nextInt(0, frame + 1)
            val expected = timeline.segments(fromFrame = from, joinGapFrames = joinGap).firstOrNull()
            val actual = timeline.firstStretch(from, joinGap)
            assertEquals(expected?.fromFrame, actual?.first)
            assertEquals(expected?.toFrame, actual?.let { it.last + 1 })
        }
    }

    @Test
    fun knownBoundsFollowLateSeeksBackfillsAndClear() {
        val timeline = SpeechTimeline()
        assertEquals(null, timeline.knownRange())
        timeline.record(220_000, 0f)
        timeline.record(221_875, 1f)
        timeline.record(220_000, 0.5f)
        timeline.record(-1, 1f)
        timeline.record(Int.MAX_VALUE, 1f)
        assertEquals(220_000..221_875, timeline.knownRange())
        assertEquals(2, timeline.knownFrameCount())
        timeline.record(12, 0f)
        assertEquals(12..221_875, timeline.knownRange())
        timeline.clear()
        assertEquals(null, timeline.knownRange())
        assertEquals(0, timeline.knownFrameCount())
        timeline.record(81_000, 0f)
        assertEquals(81_000..81_000, timeline.knownRange())
    }

    @Test
    fun segmentBudgetKeepsExactTailAcrossSeeksAndBackfilledHoles() {
        val timeline = SpeechTimeline()
        val start = 220_000
        for (frame in start until start + 32) {
            if (frame != start + 8) timeline.record(frame, 1f)
        }
        // A duplicate cannot turn a hole into a contiguous run.
        timeline.record(start + 10, 0f)
        val sparse = timeline.segments(maxFrames = 25, joinGapFrames = 1)
        assertEquals(
            listOf((start + 6)..(start + 7), (start + 9)..(start + 31)),
            sparse.map { it.fromFrame until it.toFrame },
        )
        val joined = timeline.segments(maxFrames = 25, joinGapFrames = 2).single()
        assertEquals(start + 7, joined.fromFrame)
        assertEquals(Float.NaN, joined.probabilities[1])
        assertEquals(0f, joined.probabilities[3])

        timeline.record(start + 8, 1f)
        val dense = timeline.segments(fromFrame = start + 2, toFrame = start + 20, maxFrames = 12).single()
        assertEquals(start + 8, dense.fromFrame)
        assertEquals(start + 20, dense.toFrame)
        assertEquals(0f, dense.probabilities[2])
        assertEquals(12, dense.knownFrames)
        assertEquals(32, timeline.segments(joinGapFrames = 0).size)
        assertEquals(0, timeline.segments(maxFrames = 0).size)
        assertEquals(0, timeline.segments(toFrame = start).size)
        assertEquals(0, timeline.segments(fromFrame = start + 32).size)
    }
}
