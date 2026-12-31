package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidVoiceSearchEarlyResultTest {
    @Test
    fun finalResultFromStartedRecognizerCanCompleteWithoutReadyEvent() {
        val sessions = VoiceSearchSessionTracker()
        val session = sessions.begin(1)
        val state = VoiceSearchUiState(phase = VoiceSearchPhase.PreparingOnDeviceRecognizer)
        assertTrue(state.blocksNavigation)
        assertTrue(androidVoiceSearchFinalResultIsCurrent(sessions.isCurrent(session, 1), session, session))
        assertTrue(voiceSearchAcceptsFinalTranscript(state.phase, startedBeforeReady = true))
        assertFalse(voiceSearchAcceptsFinalTranscript(state.phase))
    }

    @Test
    fun modelPreparationWithoutStartAndRetiredRecognizerCannotDeliverFinal() {
        val sessions = VoiceSearchSessionTracker()
        val first = sessions.begin(1)
        assertFalse(androidVoiceSearchFinalResultIsCurrent(true, null, first))
        assertFalse(androidVoiceSearchFinalResultIsCurrent(false, first, first))
        assertTrue(sessions.end(first))
        val replacement = sessions.begin(1)
        assertFalse(androidVoiceSearchFinalResultIsCurrent(sessions.isCurrent(first, 1), replacement, first))
        assertFalse(androidVoiceSearchFinalResultIsCurrent(true, first, replacement))
        assertTrue(androidVoiceSearchFinalResultIsCurrent(true, replacement, replacement))
        assertEquals(replacement, sessions.currentSessionId)
    }

    @Test
    fun earlyAdmissionNeverExpandsPermissionOrOtherTerminalPhases() {
        for (phase in VoiceSearchPhase.entries) {
            assertEquals(
                phase == VoiceSearchPhase.Listening || phase == VoiceSearchPhase.PreparingOnDeviceRecognizer,
                voiceSearchAcceptsFinalTranscript(phase, startedBeforeReady = true),
            )
            assertEquals(phase == VoiceSearchPhase.Listening, voiceSearchAcceptsFinalTranscript(phase))
        }
    }
}
