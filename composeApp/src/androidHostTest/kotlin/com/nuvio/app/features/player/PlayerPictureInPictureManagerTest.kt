package com.nuvio.app.features.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerPictureInPictureManagerTest {
    @Test
    fun identicalPlaybackParamsAreAppliedToTheReplacementActivity() {
        val firstController = Robolectric.buildActivity(RecordingActivity::class.java).setup()
        val secondController = Robolectric.buildActivity(RecordingActivity::class.java).setup()
        val first = firstController.get()
        val second = secondController.get()
        shadowOf(first.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        shadowOf(second.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        val firstSession = PlayerPictureInPictureManager.createSession(first)
        val secondSession = PlayerPictureInPictureManager.createSession(second)
        try {
            PlayerPictureInPictureManager.beginSession(firstSession)
            val videoSize = IntSize(1920, 1080)
            PlayerPictureInPictureManager.updateSession(firstSession, true, true, videoSize)
            PlayerPictureInPictureManager.updateSession(firstSession, true, true, videoSize)
            assertEquals(1, first.appliedParams.size)
            assertTrue(first.appliedParams.single().isAutoEnterEnabled)

            firstController.pause().stop().destroy()
            PlayerPictureInPictureManager.clearSession(firstSession)
            PlayerPictureInPictureManager.beginSession(secondSession)
            PlayerPictureInPictureManager.updateSession(secondSession, true, true, videoSize)
            PlayerPictureInPictureManager.updateSession(secondSession, true, true, videoSize)
            assertEquals(1, second.appliedParams.size)
            assertTrue(second.appliedParams.single().isAutoEnterEnabled)
        } finally {
            PlayerPictureInPictureManager.clearSession(secondSession)
            secondController.pause().stop().destroy()
            if (!first.isDestroyed) firstController.pause().stop().destroy()
        }
    }

    @Test
    @LooperMode(LooperMode.Mode.PAUSED)
    fun simultaneousActivitiesHaveIndependentExitChecksAndCallbacks() {
        val firstController = Robolectric.buildActivity(RecordingComponentActivity::class.java).setup()
        val secondController = Robolectric.buildActivity(RecordingComponentActivity::class.java).setup()
        val first = firstController.get()
        val second = secondController.get()
        shadowOf(first.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        shadowOf(second.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        val firstSession = PlayerPictureInPictureManager.createSession(first)
        val secondSession = PlayerPictureInPictureManager.createSession(second)
        var firstPauses = 0
        var secondPauses = 0
        val firstCallback = checkNotNull(PlayerPictureInPictureManager.registerPausePlaybackCallback(first) { firstPauses++ })
        val secondCallback = checkNotNull(PlayerPictureInPictureManager.registerPausePlaybackCallback(second) { secondPauses++ })
        val size = IntSize(1920, 1080)
        try {
            PlayerPictureInPictureManager.beginSession(firstSession)
            PlayerPictureInPictureManager.updateSession(firstSession, true, true, size)
            PlayerPictureInPictureManager.beginSession(secondSession)
            PlayerPictureInPictureManager.updateSession(secondSession, true, true, size)
            assertTrue(first.appliedParams.last().isAutoEnterEnabled)
            assertTrue(second.appliedParams.last().isAutoEnterEnabled)

            // A real exit from the still-live first Activity pauses its own
            // engine, never the second Activity's newer registration.
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(first, true)
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(first, false)
            firstController.pause().stop()
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
            assertEquals(1, firstPauses)
            assertEquals(0, secondPauses)

            // Disposal of the first Activity must not clear the second's
            // already-scheduled exit or playback callback.
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(second, true)
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(second, false)
            PlayerPictureInPictureManager.clearSession(firstSession)
            PlayerPictureInPictureManager.unregisterPausePlaybackCallback(firstCallback)
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(first, true)
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(first, false)
            secondController.pause().stop()
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
            assertEquals(1, firstPauses)
            assertEquals(1, secondPauses)
        } finally {
            PlayerPictureInPictureManager.clearSession(firstSession)
            PlayerPictureInPictureManager.clearSession(secondSession)
            PlayerPictureInPictureManager.unregisterPausePlaybackCallback(firstCallback)
            PlayerPictureInPictureManager.unregisterPausePlaybackCallback(secondCallback)
            firstController.destroy()
            secondController.destroy()
        }
    }

    @Test
    @LooperMode(LooperMode.Mode.PAUSED)
    fun staleSessionAndEngineDisposalCannotClearReplacementInSameActivity() {
        val controller = Robolectric.buildActivity(RecordingComponentActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        val oldSession = PlayerPictureInPictureManager.createSession(activity)
        val newSession = PlayerPictureInPictureManager.createSession(activity)
        var oldPauses = 0
        var newPauses = 0
        val oldCallback = checkNotNull(PlayerPictureInPictureManager.registerPausePlaybackCallback(activity) { oldPauses++ })
        var newCallback: PlayerPictureInPictureManager.PauseRegistration? = null
        val size = IntSize(1920, 1080)
        try {
            PlayerPictureInPictureManager.beginSession(oldSession)
            PlayerPictureInPictureManager.updateSession(oldSession, true, true, size)
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(activity, true)
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(activity, false)

            PlayerPictureInPictureManager.beginSession(newSession)
            PlayerPictureInPictureManager.updateSession(newSession, true, true, size)
            newCallback = checkNotNull(PlayerPictureInPictureManager.registerPausePlaybackCallback(activity) { newPauses++ })

            // Old lifecycle work cannot write the new Activity parameters.
            PlayerPictureInPictureManager.updateSession(oldSession, true, false, size)
            PlayerPictureInPictureManager.clearSession(oldSession)
            assertTrue(activity.appliedParams.last().isAutoEnterEnabled)
            // A pending exit for the new engine survives the old engine's
            // late dispose; the earlier old-engine exit cannot be replayed.
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(activity, true)
            PlayerPictureInPictureManager.onPictureInPictureModeChanged(activity, false)
            PlayerPictureInPictureManager.unregisterPausePlaybackCallback(oldCallback)
            controller.pause().stop()
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
            assertEquals(0, oldPauses)
            assertEquals(1, newPauses)
        } finally {
            PlayerPictureInPictureManager.clearSession(oldSession)
            PlayerPictureInPictureManager.clearSession(newSession)
            PlayerPictureInPictureManager.unregisterPausePlaybackCallback(oldCallback)
            newCallback?.let(PlayerPictureInPictureManager::unregisterPausePlaybackCallback)
            controller.destroy()
        }
    }

    class RecordingComponentActivity : ComponentActivity() {
        val appliedParams = mutableListOf<PictureInPictureParams>()

        override fun setPictureInPictureParams(params: PictureInPictureParams) {
            appliedParams += params
        }
    }

    class RecordingActivity : Activity() {
        val appliedParams = mutableListOf<PictureInPictureParams>()

        override fun setPictureInPictureParams(params: PictureInPictureParams) {
            appliedParams += params
        }
    }
}
