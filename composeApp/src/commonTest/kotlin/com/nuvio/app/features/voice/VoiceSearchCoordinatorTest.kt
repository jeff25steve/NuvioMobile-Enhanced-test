package com.nuvio.app.features.voice

import com.nuvio.app.features.settings.VoiceSearchSettingsState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest

class VoiceSearchCoordinatorTest {
    @Test
    fun partialTranscriptsAreAcceptedOnlyWhileListening() {
        assertFalse(voiceSearchAcceptsPartialTranscript(VoiceSearchPhase.RequestingPermission))
        assertFalse(voiceSearchAcceptsPartialTranscript(VoiceSearchPhase.PreparingOnDeviceRecognizer))
        assertTrue(voiceSearchAcceptsPartialTranscript(VoiceSearchPhase.Listening))
        assertFalse(voiceSearchAcceptsPartialTranscript(VoiceSearchPhase.ProcessingFinalResult))
        assertFalse(voiceSearchAcceptsPartialTranscript(VoiceSearchPhase.ShowingChoices))
    }

    @Test
    fun audioLevelsAreAcceptedOnlyAfterThePlatformReportsListening() {
        assertFalse(voiceSearchAcceptsAudioLevel(VoiceSearchPhase.RequestingPermission))
        assertFalse(voiceSearchAcceptsAudioLevel(VoiceSearchPhase.PreparingOnDeviceRecognizer))
        assertTrue(voiceSearchAcceptsAudioLevel(VoiceSearchPhase.Listening))
        assertFalse(voiceSearchAcceptsAudioLevel(VoiceSearchPhase.ProcessingFinalResult))
        assertFalse(voiceSearchAcceptsAudioLevel(VoiceSearchPhase.ShowingChoices))
    }

    @Test
    fun platformPreparationCannotRegressListeningOrFinalSearch() {
        assertTrue(voiceSearchAcceptsPlatformPreparing(VoiceSearchPhase.RequestingPermission))
        assertTrue(voiceSearchAcceptsPlatformPreparing(VoiceSearchPhase.PreparingOnDeviceRecognizer))
        assertFalse(voiceSearchAcceptsPlatformPreparing(VoiceSearchPhase.Listening))
        assertFalse(voiceSearchAcceptsPlatformPreparing(VoiceSearchPhase.SearchingLocal))
        assertFalse(voiceSearchAcceptsPlatformPreparing(VoiceSearchPhase.ShowingChoices))
    }

    @Test
    fun platformListeningCannotRegressFinalSearchOrChooser() {
        assertTrue(voiceSearchAcceptsPlatformListening(VoiceSearchPhase.RequestingPermission))
        assertTrue(voiceSearchAcceptsPlatformListening(VoiceSearchPhase.PreparingOnDeviceRecognizer))
        assertFalse(voiceSearchAcceptsPlatformListening(VoiceSearchPhase.Listening))
        assertFalse(voiceSearchAcceptsPlatformListening(VoiceSearchPhase.ProcessingFinalResult))
        assertFalse(voiceSearchAcceptsPlatformListening(VoiceSearchPhase.SearchingLocal))
        assertFalse(voiceSearchAcceptsPlatformListening(VoiceSearchPhase.ShowingChoices))
    }

    @Test
    fun finalTranscriptIsAcceptedOnlyWhileListening() {
        assertFalse(voiceSearchAcceptsFinalTranscript(VoiceSearchPhase.RequestingPermission))
        assertFalse(voiceSearchAcceptsFinalTranscript(VoiceSearchPhase.PreparingOnDeviceRecognizer))
        assertTrue(voiceSearchAcceptsFinalTranscript(VoiceSearchPhase.Listening))
        assertFalse(voiceSearchAcceptsFinalTranscript(VoiceSearchPhase.ProcessingFinalResult))
        assertFalse(voiceSearchAcceptsFinalTranscript(VoiceSearchPhase.SearchingLocal))
        assertFalse(voiceSearchAcceptsFinalTranscript(VoiceSearchPhase.ShowingChoices))
        assertFalse(voiceSearchAcceptsFinalTranscript(VoiceSearchPhase.OpeningDetail))
    }

    @Test
    fun platformErrorsCannotReplaceFinalSearchOrChooserState() {
        assertTrue(voiceSearchAcceptsPlatformError(VoiceSearchPhase.RequestingPermission))
        assertTrue(voiceSearchAcceptsPlatformError(VoiceSearchPhase.PreparingOnDeviceRecognizer))
        assertTrue(voiceSearchAcceptsPlatformError(VoiceSearchPhase.Listening))
        assertFalse(voiceSearchAcceptsPlatformError(VoiceSearchPhase.ProcessingFinalResult))
        assertFalse(voiceSearchAcceptsPlatformError(VoiceSearchPhase.SearchingLocal))
        assertFalse(voiceSearchAcceptsPlatformError(VoiceSearchPhase.SearchingConnectedSources))
        assertFalse(voiceSearchAcceptsPlatformError(VoiceSearchPhase.ShowingChoices))
        assertFalse(voiceSearchAcceptsPlatformError(VoiceSearchPhase.OpeningDetail))
    }

    @Test
    fun disabledVoiceSearchCannotStart() {
        assertEquals(
            VoiceSearchStartBlockReason.Disabled,
            voiceSearchStartBlockReason(VoiceSearchSettingsState(enabled = false)),
        )
    }

    @Test
    fun disablingBothMediaTypesCannotStart() {
        assertEquals(
            VoiceSearchStartBlockReason.NoMediaTypes,
            voiceSearchStartBlockReason(
                VoiceSearchSettingsState(enabled = true, moviesEnabled = false, tvShowsEnabled = false),
            ),
        )
    }

    @Test
    fun enabledVoiceSearchWithAtLeastOneMediaTypeCanStart() {
        assertEquals(
            null,
            voiceSearchStartBlockReason(
                VoiceSearchSettingsState(enabled = true, moviesEnabled = true, tvShowsEnabled = false),
            ),
        )
    }

    @Test
    fun newSessionInvalidatesCallbacksFromPreviousSession() {
        val sessions = VoiceSearchSessionTracker()
        val first = sessions.begin(profileId = 1)
        val second = sessions.begin(profileId = 1)

        assertNotEquals(first, second)
        assertFalse(sessions.isCurrent(first, profileId = 1))
        assertTrue(sessions.isCurrent(second, profileId = 1))
    }

    @Test
    fun profileSwitchInvalidatesTheCurrentSession() {
        val sessions = VoiceSearchSessionTracker()
        val session = sessions.begin(profileId = 7)

        assertTrue(sessions.invalidateForProfile(profileId = 8))
        assertFalse(sessions.isCurrent(session, profileId = 7))
        assertEquals(null, sessions.currentSessionId)
        assertFalse(sessions.invalidateForProfile(profileId = 8))
    }

    @Test
    fun cancellingOneSessionCannotEndAReplacementSession() {
        val sessions = VoiceSearchSessionTracker()
        val first = sessions.begin(profileId = 3)
        val second = sessions.begin(profileId = 3)

        assertFalse(sessions.end(first))
        assertTrue(sessions.isCurrent(second, profileId = 3))
        assertTrue(sessions.end(second))
        assertFalse(sessions.isCurrent(second, profileId = 3))
    }

    @Test
    fun chooserKeepsGlassSurfaceActiveAndOwnsBackNavigation() {
        val chooser = VoiceSearchUiState(phase = VoiceSearchPhase.ShowingChoices)

        assertTrue(chooser.isSurfaceActive)
        assertTrue(chooser.blocksNavigation)
    }

    @Test
    fun localCatalogueWarmupKeepsChooserVisibleAndOwnsNavigation() {
        val loading = VoiceSearchUiState(
            phase = VoiceSearchPhase.ShowingChoices,
            isSearchingLocalCatalogue = true,
        )

        assertTrue(loading.isSearchingLocalCatalogue)
        assertTrue(loading.isSurfaceActive)
        assertTrue(loading.blocksNavigation)
    }

    @Test
    fun listeningKeepsGlassSurfaceActiveAndBlocksNavigation() {
        val listening = VoiceSearchUiState(phase = VoiceSearchPhase.Listening)

        assertTrue(listening.isSurfaceActive)
        assertTrue(listening.blocksNavigation)
    }


    @Test
    fun aLiveProfileIndexWarmupIsReusedInsteadOfRestarted() = runTest {
        val existing = CompletableDeferred(listOf(LocalTitleCandidate("1", "movie", "The Matrix")))
        var createdReplacement = false

        val reused = reuseVoiceSearchWarmup(existing) {
            createdReplacement = true
            CompletableDeferred(emptyList())
        }

        assertEquals(existing, reused)
        assertFalse(createdReplacement)
    }

    @Test
    fun aCancelledProfileIndexWarmupIsReplaced() = runTest {
        val cancelled = CompletableDeferred<List<LocalTitleCandidate>>().also { it.cancel() }
        val replacement = CompletableDeferred(emptyList<LocalTitleCandidate>())

        val reused = reuseVoiceSearchWarmup(cancelled) { replacement }

        assertEquals(replacement, reused)
    }

    @Test
    fun platformRecognitionStartsImmediatelyWithoutWaitingForColdIndexWarmup() = runTest {
        val warmup = CompletableDeferred<List<LocalTitleCandidate>>()
        var started = false
        var receivedSession = -1L
        var receivedPhrases = emptyList<String>()

        startPlatformVoiceSearchImmediately(
            sessionId = 42L,
            cachedContextualPhrases = listOf("The Matrix"),
        ) { sessionId, phrases ->
            started = true
            receivedSession = sessionId
            receivedPhrases = phrases
        }

        assertTrue(started)
        assertEquals(42L, receivedSession)
        assertEquals(listOf("The Matrix"), receivedPhrases)
        assertFalse(warmup.isCompleted)
        assertFalse(warmup.isCancelled)
    }
}
