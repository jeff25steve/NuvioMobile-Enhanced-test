package com.nuvio.app.features.voice

import android.app.Application
import android.os.Handler
import android.os.Looper
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidVoiceSearchModelDownloadHandlerTest {
    @Test
    fun actualMainHandlerDeadlineAllowsANewSessionAndCannotInterruptItsListening() {
        val handler = Handler(Looper.getMainLooper())
        val looper = shadowOf(Looper.getMainLooper())
        val gate = AndroidVoiceSearchModelDownloadGate(
            scheduleTimeout = { task, delay -> handler.postDelayed(task, delay) },
            removeTimeout = handler::removeCallbacks,
        )
        val sessions = VoiceSearchSessionTracker()
        val firstSession = sessions.begin(1)
        val firstTarget = Any()
        var interrupted = 0
        var state = VoiceSearchUiState(phase = VoiceSearchPhase.PreparingOnDeviceRecognizer)

        val first = gate.begin(firstTarget, firstSession) {
            assertTrue(voiceSearchAcceptsPlatformError(state.phase))
            state = voiceSearchPlatformErrorState(VoiceSearchPlatformError.Interrupted)
            assertTrue(sessions.end(firstSession))
            interrupted++
        }

        assertTrue(state.blocksNavigation)
        looper.idleFor(29_999L, TimeUnit.MILLISECONDS)
        assertEquals(firstSession, sessions.currentSessionId)
        assertEquals(0, interrupted)
        looper.idleFor(1L, TimeUnit.MILLISECONDS)
        assertNull(sessions.currentSessionId)
        assertEquals(1, interrupted)
        assertEquals(VoiceSearchPhase.Error, state.phase)
        assertEquals(VoiceSearchStatusMessage.Interrupted, state.statusMessage)
        assertFalse(state.blocksNavigation)
        assertFalse(state.isSurfaceActive)
        assertFalse(gate.consume(first, firstTarget, firstSession))

        val secondSession = sessions.begin(1)
        state = VoiceSearchUiState(phase = VoiceSearchPhase.RequestingPermission)
        assertTrue(state.blocksNavigation)
        val secondTarget = Any()
        val second = gate.begin(secondTarget, secondSession) { error("Successful model attempt timed out") }
        // Model success admits the one normal start-listening path and removes the timer.
        assertTrue(gate.consume(second, secondTarget, secondSession))
        assertFalse(gate.consume(second, secondTarget, secondSession))
        looper.idleFor(30_000L, TimeUnit.MILLISECONDS)
        assertEquals(secondSession, sessions.currentSessionId)
        assertEquals(1, interrupted)
        gate.clear()
    }
}
