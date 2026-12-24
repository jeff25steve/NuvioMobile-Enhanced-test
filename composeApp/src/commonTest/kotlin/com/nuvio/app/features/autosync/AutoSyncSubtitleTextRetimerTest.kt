package com.nuvio.app.features.autosync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoSyncSubtitleTextRetimerTest {
    @Test
    fun srtShiftsTimestampsAndKeepsText() {
        val body = """
            1
            00:00:01,000 --> 00:00:02,500
            <i>Hello</i>

            2
            00:00:04,000 --> 00:00:05,000
            World
        """.trimIndent()

        val retimed = AutoSyncSubtitleTextRetimer.retime(body, shifted(body, offsetMs = 1_500L))

        assertEquals(
            """
                1
                00:00:02,500 --> 00:00:04,000
                <i>Hello</i>

                2
                00:00:05,500 --> 00:00:06,500
                World
            """.trimIndent(),
            retimed,
        )
    }

    @Test
    fun webVttKeepsCueSettingsAndAddsHoursOnlyWhenNeeded() {
        val body = """
            WEBVTT

            59:58.000 --> 59:59.500 align:start line:10%
            Late line
        """.trimIndent()

        val retimed = AutoSyncSubtitleTextRetimer.retime(body, shifted(body, offsetMs = 3_000L))

        assertEquals(
            """
                WEBVTT

                01:00:01.000 --> 01:00:02.500 align:start line:10%
                Late line
            """.trimIndent(),
            retimed,
        )
    }

    @Test
    fun assRewritesOnlyStartAndEndFieldsFromFormat() {
        val body = """
            [Script Info]
            Title: Test

            [V4+ Styles]
            Format: Name, Fontname, Fontsize
            Style: Default,Arial,20

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,{\an8}Top, with comma
            Comment: 0,0:00:03.00,0:00:04.00,Default,,0,0,0,,note
        """.trimIndent()
        val timeline = timeline(
            cues = listOf(AutoSyncRetimedCue(1_000L, 2_500L, 1_250L, 2_750L)),
            interceptMs = 250.0,
        )

        val retimed = AutoSyncSubtitleTextRetimer.retime(body, timeline)

        assertEquals(
            body.replace(
                "Dialogue: 0,0:00:01.00,0:00:02.50,",
                "Dialogue: 0,0:00:01.25,0:00:02.75,",
            ),
            retimed,
        )
    }

    @Test
    fun assWithEmbeddedFontsBeforeEventsIsStillRetimedAsAss() {
        val fonts = (0 until 2_000).joinToString("\n") { "M9TAT\"\"(\"\"0@*\"<@*\"9$it" }
        val body = "[Script Info]\nTitle: Test\n\n[Fonts]\nfontname: a.ttf\n$fonts\n\n" +
            "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,Line"
        val timeline = timeline(
            cues = listOf(AutoSyncRetimedCue(1_000L, 2_500L, 1_250L, 2_750L)),
            interceptMs = 250.0,
        )

        val retimed = AutoSyncSubtitleTextRetimer.retime(body, timeline)

        assertEquals(
            body.replace("0:00:01.00,0:00:02.50", "0:00:01.25,0:00:02.75"),
            retimed,
        )
        assertEquals(1, AutoSyncSubtitleCueParser.parse(body, sourceUrl = "https://host/sub?id=1").size)
    }

    @Test
    fun timesWithoutANearbyCueUseTheWholeFilmTransform() {
        val body = """
            1
            00:10:00,000 --> 00:10:01,000
            Only cue the matcher dropped
        """.trimIndent()
        val timeline = timeline(
            cues = listOf(AutoSyncRetimedCue(1_000L, 2_000L, 1_000L, 2_000L)),
            scale = 1.001,
            interceptMs = -400.0,
        )

        val retimed = AutoSyncSubtitleTextRetimer.retime(body, timeline)

        assertEquals(
            """
                1
                00:10:00,200 --> 00:10:01,201
                Only cue the matcher dropped
            """.trimIndent(),
            retimed,
        )
    }

    @Test
    fun retimedCueRunningIntoTheNextIsCutAtItsStart() {
        val body = """
            1
            00:00:01,000 --> 00:00:02,000
            First

            2
            00:00:02,000 --> 00:00:03,000
            Second
        """.trimIndent()
        val timeline = timeline(
            cues = listOf(
                AutoSyncRetimedCue(1_000L, 2_000L, 1_000L, 2_600L),
                AutoSyncRetimedCue(2_000L, 3_000L, 2_400L, 3_400L),
            ),
        )

        val retimed = AutoSyncSubtitleTextRetimer.retime(body, timeline)!!

        assertTrue(retimed.contains("00:00:01,000 --> 00:00:02,400"))
        assertTrue(retimed.contains("00:00:02,400 --> 00:00:03,400"))
    }

    @Test
    fun formatsWithoutRewritableTimingReturnNull() {
        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="1s" end="2s">x</p></body></tt>"""
        val delayOnly = timeline(cues = emptyList(), interceptMs = 1_000.0)

        assertNull(AutoSyncSubtitleTextRetimer.retime(ttml, delayOnly))
        assertNull(AutoSyncSubtitleTextRetimer.retime("no timing here", delayOnly))
    }

    @Test
    fun assWithEmbeddedFontsAndIndentedEventsParsesAndRetimes() {
        val ass = buildString {
            appendLine("[Script Info]")
            appendLine("ScriptType: v4.00+")
            appendLine("[Fonts]")
            appendLine("fontname: embedded.ttf")
            appendLine("!!%[not-a-header]abcdef1234567890")
            appendLine("  [Events]")
            appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
            appendLine("Dialogue: 0,0:00:05.00,0:00:07.50,Default,,0,0,0,,Hello world")
            appendLine("Dialogue: 0,0:00:10.00,0:00:12.00,Default,,0,0,0,,Second line")
        }

        val cues = AutoSyncSubtitleCueParser.parse(ass)
        assertEquals(2, cues.size)
        assertEquals(5_000L, cues[0].startTimeMs)
        assertEquals(10_000L, cues[1].startTimeMs)

        val retimed = AutoSyncSubtitleTextRetimer.retime(
            ass,
            timeline(
                cues = cues.map {
                    AutoSyncRetimedCue(it.startTimeMs, it.endTimeMs, it.startTimeMs + 1_500L, it.endTimeMs + 1_500L)
                },
                interceptMs = 1_500.0,
            ),
        )
        assertNotNull(retimed)
        assertTrue(retimed.contains("fontname: embedded.ttf"))
        val reparsed = AutoSyncSubtitleCueParser.parse(retimed)
        assertEquals(2, reparsed.size)
        assertEquals(6_500L, reparsed[0].startTimeMs)
        assertEquals(11_500L, reparsed[1].startTimeMs)
    }

    @Test
    fun hasAssEventsHeaderAndBulkSkipHandleCrAndCrLf() {
        val rawCrLf = "[Script Info]\r\nScriptType: v4.00+\r\n\r\n[Events]\r\nFormat: Start, End, Text\r\n"
        assertTrue(AutoSyncSubtitleCueParser.hasAssEventsHeader(rawCrLf))

        val rawCr = "[Fonts]\rfontname: a.ttf\rAB[CD\r  [Events]\rFormat: Start, End, Text\r"
        assertEquals(
            rawCr.indexOf("  [Events]"),
            AutoSyncSubtitleCueParser.findNextAssSectionAfterBulk(rawCr, rawCr.indexOf('\r') + 1),
        )

        val rawFontsCrLf = "[Fonts]\r\nfontname: a.ttf\r\nAB[CD\r\n  [Events]\r\nFormat: Start, End, Text\r\n"
        assertEquals(
            rawFontsCrLf.indexOf("  [Events]"),
            AutoSyncSubtitleCueParser.findNextAssSectionAfterBulk(rawFontsCrLf, rawFontsCrLf.indexOf('\n') + 1),
        )
    }

    @Test
    fun malformedAssFormatWithCollidingStartAndDefaultEndDoesNotCrash() {
        val malformed = """
            [Events]
            Format: Layer, Name, Start, Text
            Dialogue: 0,Actor,0:00:01.00,Hello
        """.trimIndent()
        val delayOnly = timeline(cues = emptyList(), interceptMs = 1_000.0)

        assertNull(AutoSyncSubtitleTextRetimer.retime(malformed, delayOnly))
    }

    @Test
    fun malformedAssWithAliasedStartAndDefaultEndIsNotRetimedWhenTimelineHasMatches() {
        val malformed = """
            [Events]
            Format: Layer, Name, Start, Text
            Dialogue: 0,Actor,0:00:01.00,Hello
        """.trimIndent()
        val matchedTimeline = timeline(
            cues = listOf(AutoSyncRetimedCue(1_000L, 2_000L, 2_000L, 3_000L)),
            interceptMs = 1_000.0,
        )

        assertNull(AutoSyncSubtitleTextRetimer.retime(malformed, matchedTimeline))
    }

    @Test
    fun legacyMatroskaAssCodecIdsAreTreatedAsAss() {
        listOf("S_TEXT/ASS", "S_TEXT/SSA", "S_ASS", "S_SSA", "s_ass").forEach { codecId ->
            assertTrue(EmbeddedSubtitleTimelineLoader.isMatroskaAssCodec(codecId), codecId)
        }
        assertFalse(EmbeddedSubtitleTimelineLoader.isMatroskaAssCodec("S_TEXT/UTF8"))
        assertFalse(EmbeddedSubtitleTimelineLoader.isMatroskaAssCodec(null))
    }

    @Test
    fun webVttInlineTimesFollowRetimedCueAndPreserveMarkup() {
        val body = """
            WEBVTT

            NOTE Do not change <00:01.500>

            identifier
            00:01.000 --> 00:03.000 align:start
            Hello <00:01.500><b>there</b>
            <00:02.500> again &lt;00:02.700&gt;
        """.trimIndent()
        val timeline = timeline(
            cues = listOf(AutoSyncRetimedCue(1_000L, 3_000L, 3_000L, 7_000L)),
            scale = 2.0,
            interceptMs = 1_000.0,
        )
        assertEquals(
            """
                WEBVTT

                NOTE Do not change <00:01.500>

                identifier
                00:03.000 --> 00:07.000 align:start
                Hello <00:04.000><b>there</b>
                <00:06.000> again &lt;00:02.700&gt;
            """.trimIndent(),
            AutoSyncSubtitleTextRetimer.retime(body, timeline),
        )
    }

    @Test
    fun webVttWhitespaceOnlyPayloadLinesDoNotEndCueOrDisappear() {
        val body = "WEBVTT\n\n00:01.000 --> 00:02.000\nFirst\n \n<00:01.500>second\n\n"
        val timeline = timeline(cues = listOf(AutoSyncRetimedCue(1_000L, 2_000L, 2_000L, 3_000L)))
        assertEquals(
            "WEBVTT\n\n00:02.000 --> 00:03.000\nFirst\n \n<00:02.500>second\n\n",
            AutoSyncSubtitleTextRetimer.retime(body, timeline),
        )
    }

    @Test
    fun webVttInlineTimesUseFinalClampedCueEnd() {
        val body = """
            WEBVTT

            00:01.000 --> 00:03.000
            First <00:01.500> part <00:02.500> last

            00:03.000 --> 00:04.000
            Next
        """.trimIndent()
        val timeline = timeline(cues = listOf(
            AutoSyncRetimedCue(1_000L, 3_000L, 2_000L, 5_000L),
            AutoSyncRetimedCue(3_000L, 4_000L, 4_000L, 6_000L),
        ))
        val retimed = assertNotNull(AutoSyncSubtitleTextRetimer.retime(body, timeline))
        assertTrue(retimed.contains("00:02.000 --> 00:04.000"))
        assertTrue(retimed.contains("First <00:02.500> part <00:03.500> last"))
    }

    @Test
    fun compressedWebVttCueKeepsTextAndOnlyTimestampTagsThatFit() {
        val body = """
            WEBVTT

            00:01.000 --> 00:01.003
            First <00:01.001> second
            <00:01.002>
            Third
        """.trimIndent()
        val timeline = timeline(cues = listOf(AutoSyncRetimedCue(1_000L, 1_003L, 0L, 2L)))
        assertEquals(
            """
                WEBVTT

                00:00.000 --> 00:00.002
                First <00:00.001> second
                Third
            """.trimIndent(),
            AutoSyncSubtitleTextRetimer.retime(body, timeline),
        )
    }

    @Test
    fun explicitWebVttHeaderTakesPriorityOverAssLikeCueText() {
        val body = """
            WEBVTT

            00:01.000 --> 00:02.000
            [Events]
            <00:01.500> line
        """.trimIndent()
        val timeline = timeline(cues = listOf(AutoSyncRetimedCue(1_000L, 2_000L, 2_000L, 3_000L)))
        assertEquals(
            body.replace("00:01.000 --> 00:02.000", "00:02.000 --> 00:03.000")
                .replace("<00:01.500>", "<00:02.500>"),
            AutoSyncSubtitleTextRetimer.retime(body, timeline),
        )
    }

    @Test
    fun srtPayloadIsNotInterpretedAsWebVttTimeMarkup() {
        val body = "1\n00:00:01,000 --> 00:00:02,000\nLiteral <00:01.500>"
        val timeline = timeline(cues = listOf(AutoSyncRetimedCue(1_000L, 2_000L, 2_000L, 3_000L)))
        assertEquals("1\n00:00:02,000 --> 00:00:03,000\nLiteral <00:01.500>",
            AutoSyncSubtitleTextRetimer.retime(body, timeline))
    }

    private fun shifted(srtOrVtt: String, offsetMs: Long): AutoSyncTimelineRetimeResult =
        timeline(
            cues = AutoSyncSubtitleCueParser.parse(srtOrVtt).map { cue ->
                AutoSyncRetimedCue(
                    originalStartTimeMs = cue.startTimeMs,
                    originalEndTimeMs = cue.endTimeMs,
                    startTimeMs = cue.startTimeMs + offsetMs,
                    endTimeMs = cue.endTimeMs + offsetMs,
                )
            },
            interceptMs = offsetMs.toDouble(),
        )

    private fun timeline(
        cues: List<AutoSyncRetimedCue>,
        scale: Double = 1.0,
        interceptMs: Double = 0.0,
    ) = AutoSyncTimelineRetimeResult(
        cues = cues,
        groups = emptyList(),
        targetCoverage = 1.0,
        referenceCoverage = 1.0,
        skippedTargetCues = 0,
        skippedReferenceCues = 0,
        longestTargetSkipRun = 0,
        averageGroupCost = 0.0,
        oneToOneGroups = cues.size,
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
