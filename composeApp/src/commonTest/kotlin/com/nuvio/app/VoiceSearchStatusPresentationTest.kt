package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSearchStatusPresentationTest {
    @Test
    fun keepsRecognisedQueryVisibleDuringSearchHandoff() {
        val content = voiceSearchStatusContent(
            transcript = "The Matrix",
            phaseMessage = "Searching your library…",
            isError = false,
        )

        assertEquals("The Matrix", content.primaryText)
        assertEquals("Searching your library…", content.supportingText)
    }

    @Test
    fun doesNotRepeatTranscriptWhenItMatchesThePhaseMessage() {
        val content = voiceSearchStatusContent(
            transcript = "  The Matrix  ",
            phaseMessage = "The Matrix",
            isError = false,
        )

        assertEquals("The Matrix", content.primaryText)
        assertEquals(null, content.supportingText)
    }

    @Test
    fun usesThePhasePromptBeforeAnyTranscriptArrives() {
        val content = voiceSearchStatusContent(
            transcript = " ",
            phaseMessage = "Preparing voice search…",
            isError = false,
        )

        assertEquals("Preparing voice search…", content.primaryText)
        assertEquals(null, content.supportingText)
    }

    @Test
    fun errorTakesPriorityAndKeepsTheRecognisedQueryAsContext() {
        val content = voiceSearchStatusContent(
            transcript = "The Matrix",
            phaseMessage = "Microphone permission denied",
            isError = true,
        )

        assertEquals("Microphone permission denied", content.primaryText)
        assertEquals("The Matrix", content.supportingText)
    }
}
