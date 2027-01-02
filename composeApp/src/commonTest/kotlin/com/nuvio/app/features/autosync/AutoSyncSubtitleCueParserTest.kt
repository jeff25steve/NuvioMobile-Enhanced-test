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

    @Test
    fun rejectsTimestampOverflowWithoutChangingRepresentableGrammar() {
        fun parse(value: String) = AutoSyncSubtitleCueParser.parseTimestampMsRange(value, 0, value.length)

        assertEquals(Long.MAX_VALUE, parse("2562047788015:12:55.807"))
        assertEquals(3_661_123L, parse("0".repeat(80) + "1:01:01.123456"))
        assertEquals(6_039_999L, parse("99:99.999"))
        assertEquals(null, parse("2562047788015:12:55.808"))
        assertEquals(null, parse("18446744073709551616:00:01.000"))
        assertEquals(null, parse("999999999999999999999999999999999999999999:00:00.000"))
    }

    @Test
    fun wrappedSrtHoursCannotBecomeRealEarlyDialogue() {
        val body = "1\n18446744073709551616:00:01,000 --> 18446744073709551616:00:02,000\nWrapped\n\n" +
            "2\n00:00:03,000 --> 00:00:04,000\nReal"
        val cues = AutoSyncSubtitleCueParser.parse(body, "captions.srt")
        assertEquals(listOf("Real"), cues.map { it.text })
        assertEquals(3_000L, cues.single().startTimeMs)
    }

    @Test
    fun ttmlOverflowCannotCreateNegativeEndOrFallbackForExplicitOverflow() {
        val ttml = """
            <tt><body><div>
              <p begin="999999999999999999999999999999999999999999h">Saturated start</p>
              <p begin="2562047788015:12:55.807">Overflowing implicit end</p>
              <p begin="00:00:00:NaN">Nonfinite frame</p>
              <p begin="00:00:00:Infinity">Infinite frame</p>
              <p begin="00:00:01.000" end="999999999999999999999999999999999999999999h">Overflowing end</p>
              <p begin="00:00:02.000" end="18446744073709551616:00:04.000">Wrapped end</p>
              <p begin="00:00:03.000" end="9223372036854775808ms">One past limit</p>
              <p begin="00:00:04.000" end="2562047788015.2155025h">Rounded below limit</p>
              <p begin="00:00:05.000" end="not-a-time">Legacy malformed end</p>
              <p begin="00:00:09.000">Missing end</p>
              <p begin="00:00:13.000" end="999999999999999999999999nonsense">Legacy large malformed end</p>
              <p begin="00:00:17.000" end="9223372036854775808:00:00:00">Frame hour overflow</p>
              <p begin="00:00:18.000" end="00:9223372036854775808:00:00">Frame minute overflow</p>
              <p begin="00:00:19.000" end="00:00:9223372036854775808:00">Frame second overflow</p>
              <p begin="00:00:20.000" end="-9223372036854775809:00:00:00">Negative frame hour overflow</p>
              <p begin="00:00:21.000" end="9223372036854775808:bad:00:00">Legacy malformed frame component</p>
              <p begin="00:00:25.000" end="9223372036854775808:00:00:bad">Legacy malformed frame value</p>
              <p begin="2562047788015:12:54.807" end="9223372036854775807.9ms">Representable limit</p>
              <p begin="2562047788015:12:53.807" end="2562047788015.2155022h">Representable hour offset</p>
              <p begin="2562047788015:12:52:0" end="2562047788015:12:55:24">Representable frame offset</p>
              <p begin="00:00:04.500" end="2562047788015:12:55:25">Unrepresentable frame offset</p>
            </div></body></tt>
        """.trimIndent()
        val cues = AutoSyncSubtitleCueParser.parse(ttml, "captions.ttml")
        assertEquals(listOf("Legacy malformed end", "Missing end", "Legacy large malformed end",
            "Legacy malformed frame component", "Legacy malformed frame value",
            "Representable frame offset", "Representable hour offset", "Representable limit"), cues.map { it.text })
        assertEquals(listOf(5_000L, 9_000L, 13_000L, 21_000L, 25_000L, Long.MAX_VALUE - 3_807L,
            Long.MAX_VALUE - 2_000L, Long.MAX_VALUE - 1_000L), cues.map { it.startTimeMs })
        assertEquals(listOf(8_000L, 12_000L, 16_000L, 24_000L, 28_000L, Long.MAX_VALUE - 7L,
            Long.MAX_VALUE, Long.MAX_VALUE), cues.map { it.endTimeMs })
    }

    @Test
    fun assExplicitOverflowEndIsNotAnEstimatedOrdinaryEnd() {
        val ass = """
            [Script Info]
            ScriptType: v4.00+
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,18446744073709551616:00:04.00,Default,,0,0,0,,Wrapped end
            Dialogue: 0,0:00:05.00,not-a-time,Default,,0,0,0,,Legacy malformed end
            Dialogue: 0,0:00:09.00,0:00:10.00,Default,,0,0,0,,Valid
            Dialogue: 0,0:00:13.00,999999999999999999999999nonsense,Default,,0,0,0,,Legacy large malformed end
        """.trimIndent()
        val cues = AutoSyncSubtitleCueParser.parse(ass, "captions.ass")
        assertEquals(listOf("Legacy malformed end", "Valid", "Legacy large malformed end"), cues.map { it.text })
        assertEquals(listOf(8_000L, 10_000L, 16_000L), cues.map { it.endTimeMs })
    }


}
