package com.nuvio.app.features.autosync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AutoSyncTimelineTimeMapperTest {
    @Test
    fun nearbyUnmatchedAssSignsAndKaraokeRetainTheirOwnTimestamps() {
        val body = """
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:10.00,0:00:12.00,Default,,0,0,0,,Spoken line
            Dialogue: 0,0:00:10.30,0:00:12.30,Signs,,0,0,0,,{\pos(320,40)}Station Sign
            Dialogue: 0,0:00:10.15,0:00:10.30,OP Karaoke,,0,0,0,,{\k15}la
            Dialogue: 0,0:00:10.30,0:00:10.45,OP Karaoke,,0,0,0,,{\k15}ti
        """.trimIndent()
        // Only dialogue was eligible for alignment. The renderer must still retain the
        // original relative positions of the excluded ASS events.
        val timeline = timeline(
            AutoSyncRetimedCue(10_000L, 12_000L, 13_120L, 15_120L),
            interceptMs = 3_120.0,
        )
        val output = assertNotNull(AutoSyncSubtitleTextRetimer.retime(body, timeline))
        assertTrue(output.contains("0:00:13.12,0:00:15.12,Default"))
        assertTrue(output.contains("0:00:13.42,0:00:15.42,Signs"))
        assertTrue(output.contains("0:00:13.27,0:00:13.42,OP Karaoke"))
        assertTrue(output.contains("0:00:13.42,0:00:13.57,OP Karaoke"))
        assertTrue(output.contains("{\\pos(320,40)}Station Sign"))
        assertTrue(output.contains("{\\k15}la"))
    }

    @Test
    fun nearbyTimesUseScaledDisplacementAndExactBoundariesKeepLocalAdjustment() {
        val mapper = AutoSyncTimelineTimeMapper(
            timeline(
                AutoSyncRetimedCue(10_000L, 12_000L, 12_000L, 14_080L),
                scale = 1.04,
                interceptMs = 2_000.0,
            ),
        )
        // Exact matched boundary wins over the whole-film transform.
        assertEquals(12_000L, mapper.mapStartMs(10_000L))
        assertEquals(14_080L, mapper.mapEndMs(12_000L))
        assertEquals(12_312L, mapper.mapStartMs(10_300L))
        assertEquals(11_688L, mapper.mapStartMs(9_700L))
        assertEquals(14_288L, mapper.mapEndMs(12_200L))
        // Outside the existing nearby-boundary radius: the global transform is unchanged.
        assertEquals(18_640L, mapper.mapStartMs(16_000L))
    }

    private fun timeline(
        cue: AutoSyncRetimedCue,
        scale: Double = 1.0,
        interceptMs: Double,
    ) = AutoSyncTimelineRetimeResult(
        cues = listOf(cue),
        groups = emptyList(),
        targetCoverage = 1.0,
        referenceCoverage = 1.0,
        skippedTargetCues = 0,
        skippedReferenceCues = 0,
        longestTargetSkipRun = 0,
        averageGroupCost = 0.0,
        oneToOneGroups = 1,
        oneToTwoGroups = 0,
        twoToOneGroups = 0,
        oneToThreeGroups = 0,
        threeToOneGroups = 0,
        twoToTwoGroups = 0,
        confident = true,
        alignmentScale = scale,
        alignmentInterceptMs = interceptMs,
    )
}
