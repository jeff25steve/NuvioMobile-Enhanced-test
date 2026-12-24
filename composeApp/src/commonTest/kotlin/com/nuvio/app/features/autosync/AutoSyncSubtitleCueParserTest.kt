package com.nuvio.app.features.autosync

import kotlin.test.Test
import kotlin.test.assertEquals

class AutoSyncSubtitleCueParserTest {
    @Test
    fun webVttWhitespaceOnlyLinesDoNotTruncateDialogue() {
        val body = "WEBVTT\n\n00:01.000 --> 00:02.000\nFirst\n \n<00:01.500>second\n\n" +
            "00:03.000 --> 00:04.000\nNext"
        val cues = AutoSyncSubtitleCueParser.parse(body)
        assertEquals(2, cues.size)
        assertEquals("First\nsecond", cues[0].text)
        assertEquals(1_000L, cues[0].startTimeMs)
        assertEquals(2_000L, cues[0].endTimeMs)
        assertEquals("Next", cues[1].text)
    }

    @Test
    fun webVttCueCanStartWithWhitespaceOnlyLineAndUseCrLf() {
        val body = "WEBVTT\r\n\r\n00:01.000 --> 00:02.000\r\n \t\r\nDialogue\r\n\r\n" +
            "00:03.000 --> 00:04.000\r\nNext"
        val cues = AutoSyncSubtitleCueParser.parse(body)
        assertEquals(listOf("Dialogue", "Next"), cues.map { it.text })
        assertEquals(listOf(1_000L, 3_000L), cues.map { it.startTimeMs })
    }

    @Test
    fun webVttStillRecoversWhitespaceOnlySeparatorsBeforeNextCue() {
        val body = "WEBVTT\n\n00:01.000 --> 00:02.000\nFirst\n \n" +
            "identifier\n00:03.000 --> 00:04.000\nSecond\n\t\n" +
            "00:05.000 --> 00:06.000\nThird"
        val cues = AutoSyncSubtitleCueParser.parse(body)
        assertEquals(listOf("First", "Second", "Third"), cues.map { it.text })
        assertEquals(listOf(1_000L, 3_000L, 5_000L), cues.map { it.startTimeMs })
    }

    @Test
    fun srtContinuesAcceptingWhitespaceOnlyCueSeparators() {
        val body = "1\n00:00:01,000 --> 00:00:02,000\nFirst\n \n2\n00:00:03,000 --> 00:00:04,000\nSecond"
        val cues = AutoSyncSubtitleCueParser.parse(body)
        assertEquals(listOf("First", "Second"), cues.map { it.text })
        assertEquals(listOf(1_000L, 3_000L), cues.map { it.startTimeMs })
    }

    @Test
    fun parsesRepeatedTtmlCuesWithStableTimingAndNormalizedMarkup() {
        fun timestamp(totalSeconds: Int): String {
            val minutes = (totalSeconds / 60).toString().padStart(2, '0')
            val seconds = (totalSeconds % 60).toString().padStart(2, '0')
            return "00:$minutes:$seconds.000"
        }

        val ttml = buildString {
            append("<tt><body><div>")
            repeat(96) { index ->
                append(
                    """<p begin="${timestamp(index)}" end="${timestamp(index + 1)}"> Cue $index <br/>Second <span>line</span> </p>""",
                )
            }
            append("</div></body></tt>")
        }

        val cues = AutoSyncSubtitleCueParser.parse(ttml, "captions.txt")

        assertEquals(96, cues.size)
        assertEquals(0L, cues.first().startTimeMs)
        assertEquals(1_000L, cues.first().endTimeMs)
        assertEquals("Cue 0\nSecond line", cues.first().text)
        assertEquals(95_000L, cues.last().startTimeMs)
        assertEquals(96_000L, cues.last().endTimeMs)
        assertEquals("Cue 95\nSecond line", cues.last().text)
    }
    @Test
    fun parsesTtmlFrameRateAttributesWithCachedAttributePatterns() {
        val ttml = """
            <tt ttp:frameRate="24" ttp:frameRateMultiplier="5 2">
              <body><div>
                <p begin="00:00:00:00" end="00:00:01:24">Frame-timed cue</p>
              </div></body>
            </tt>
        """.trimIndent()

        val cues = AutoSyncSubtitleCueParser.parse(ttml, "captions.txt")

        assertEquals(1, cues.size)
        assertEquals(0L, cues.single().startTimeMs)
        assertEquals(1_400L, cues.single().endTimeMs)
        assertEquals("Frame-timed cue", cues.single().text)
    }

}
