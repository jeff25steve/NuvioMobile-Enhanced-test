package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AndroidVoiceSearchModelDownloadGateTest {
    private class Scheduler {
        val scheduled = linkedMapOf<Runnable, Long>()
        val gate = AndroidVoiceSearchModelDownloadGate(
            scheduleTimeout = { task, delay -> scheduled[task] = delay },
            removeTimeout = { task -> scheduled.remove(task) },
        )
    }

    @Test
    fun silentModelServiceRetiresTheExactPreparingSessionSoRetryCanStart() {
        val scheduler = Scheduler()
        val sessions = VoiceSearchSessionTracker()
        val session = sessions.begin(profileId = 1)
        val recognizer = Any()
        var interrupted = 0
        var uiState = VoiceSearchUiState(phase = VoiceSearchPhase.PreparingOnDeviceRecognizer)

        val attempt = scheduler.gate.begin(recognizer, session) {
            assertTrue(voiceSearchAcceptsPlatformError(uiState.phase))
            uiState = voiceSearchPlatformErrorState(VoiceSearchPlatformError.Interrupted)
            assertTrue(sessions.end(session))
            interrupted++
        }
        assertTrue(uiState.blocksNavigation)
        assertEquals(session, sessions.currentSessionId)
        assertEquals(1, scheduler.scheduled.size, "Model preparation must schedule one timeout")
        val timeout = scheduler.scheduled.keys.single()
        assertEquals(30_000L, scheduler.scheduled.getValue(timeout))
        timeout.run()
        assertEquals(1, interrupted)
        assertNull(sessions.currentSessionId)
        assertEquals(VoiceSearchPhase.Error, uiState.phase)
        assertEquals(VoiceSearchStatusMessage.Interrupted, uiState.statusMessage)
        assertFalse(uiState.blocksNavigation)
        assertFalse(uiState.isSurfaceActive)
        assertTrue(scheduler.scheduled.isEmpty())

        val secondSession = sessions.begin(profileId = 1)
        uiState = VoiceSearchUiState(phase = VoiceSearchPhase.RequestingPermission)
        assertTrue(uiState.blocksNavigation)
        val secondRecognizer = Any()
        val second = scheduler.gate.begin(secondRecognizer, secondSession) { error("Unexpected second timeout") }
        timeout.run() // A queued old timeout or callback cannot touch the next microphone attempt.
        assertFalse(scheduler.gate.consume(attempt, recognizer, session))
        assertEquals(secondSession, sessions.currentSessionId)
        assertTrue(scheduler.gate.consume(second, secondRecognizer, secondSession))
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun terminalCallbackIsOneShotAndWrongTargetOrSessionCannotClaim() {
        val scheduler = Scheduler()
        val target = Any()
        var timeoutCount = 0
        val attempt = scheduler.gate.begin(target, 42L) { timeoutCount++ }
        val timeout = scheduler.scheduled.keys.singleOrNull()

        assertFalse(scheduler.gate.consume(attempt, Any(), 42L))
        assertFalse(scheduler.gate.consume(attempt, target, 41L))
        assertTrue(scheduler.gate.consume(attempt, target, 42L))
        assertFalse(scheduler.gate.consume(attempt, target, 42L))
        assertTrue(scheduler.scheduled.isEmpty())
        assertNotNull(timeout).run()
        assertEquals(0, timeoutCount)
    }

    @Test
    fun cancellationAndReplacementRetirePendingWorkAndItsTimer() {
        val scheduler = Scheduler()
        val target = Any()
        val first = scheduler.gate.begin(target, 5L) { error("Cancelled timeout") }
        val stale = scheduler.scheduled.keys.singleOrNull()
        scheduler.gate.clear()
        assertTrue(scheduler.scheduled.isEmpty())
        assertFalse(scheduler.gate.consume(first, target, 5L))
        assertNotNull(stale).run()

        val replacement = scheduler.gate.begin(target, 5L) { error("Replaced timeout") }
        val replacedTimer = scheduler.scheduled.keys.single()
        // Even a restarted preparation on the same target/session is a distinct attempt.
        val next = scheduler.gate.begin(target, 5L) { error("Unexpected timeout") }
        assertEquals(1, scheduler.scheduled.size)
        assertFalse(scheduler.scheduled.containsKey(replacedTimer))
        replacedTimer.run() // Same session but a different attempt/recognizer.
        assertFalse(scheduler.gate.consume(replacement, target, 5L))
        assertTrue(scheduler.gate.consume(next, target, 5L))
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun revokedOwnerAndReusedNumericProfileCannotAdoptOldModelAttempt() {
        val scheduler = Scheduler()
        val sessions = VoiceSearchSessionTracker()
        val firstSession = sessions.begin(1)
        val target = Any()
        val first = scheduler.gate.begin(target, firstSession) { error("Retired owner's timeout") }
        val timer = scheduler.scheduled.keys.single()

        // Exact owner revocation invalidates the tracker even if the numeric slot is reused.
        assertEquals(firstSession, sessions.invalidate())
        scheduler.gate.clear()
        val secondSession = sessions.begin(1)
        val second = scheduler.gate.begin(target, secondSession) { error("New owner's timeout") }
        timer.run()
        assertFalse(scheduler.gate.consume(first, target, firstSession))
        assertTrue(sessions.isCurrent(secondSession, 1))
        assertTrue(scheduler.gate.consume(second, target, secondSession))
    }

    @Test
    fun existingPlatformErrorMappingAlwaysReleasesTheNavigationSurface() {
        for (error in VoiceSearchPlatformError.entries) {
            val state = voiceSearchPlatformErrorState(error)
            assertEquals(VoiceSearchStatusMessage.valueOf(error.name), state.statusMessage)
            assertEquals(
                if (error == VoiceSearchPlatformError.OnDeviceUnavailable ||
                    error == VoiceSearchPlatformError.LanguageUnavailable
                ) VoiceSearchPhase.Unavailable else VoiceSearchPhase.Error,
                state.phase,
            )
            assertFalse(state.blocksNavigation)
            assertFalse(state.isSurfaceActive)
        }
    }
}
