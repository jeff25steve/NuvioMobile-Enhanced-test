package com.nuvio.app.features.player

import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals

class SidecarMimeCandidatesTest {
    @Test
    fun contentPrecedesTheUrlAndEachFallbackAppearsOnce() {
        val srt = MimeTypes.APPLICATION_SUBRIP
        val vtt = MimeTypes.TEXT_VTT
        val ass = MimeTypes.TEXT_SSA
        val ttml = MimeTypes.APPLICATION_TTML
        for ((content, expected) in listOf(
            "  WEBVTT\n" to vtt,
            "1\r\n00:00:02,123 --> 00:00:04,999" to srt,
            "00:00:02.123 --> 00:00:04.999" to srt,
            "  \nDialogue: 0,0:00:01.00" to ass,
            "<?xml version=\"1.0\"?><tt xmlns=\"ttml\">" to ttml,
            " ".repeat(5000) + "WEBVTT" to vtt,
            "  " to ass,
            "unknown" to ass,
        )) {
            assertEquals(
                listOf(expected, ass, srt, vtt, ttml).distinct(),
                PlayerSubtitleUtils.sidecarMimeCandidates(content, "sub.ass?x=1#title"),
            )
        }
    }
}
