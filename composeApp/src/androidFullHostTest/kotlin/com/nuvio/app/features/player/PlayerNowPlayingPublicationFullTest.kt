package com.nuvio.app.features.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Looper
import com.nuvio.app.core.build.AppFeaturePolicy
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** This regression must run with the actual Full-distribution service policy, never skip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
class PlayerNowPlayingPublicationFullTest {
    private lateinit var context: PlayerNowPlayingServiceTest.RecordingServiceContext

    @Before
    fun prepare() {
        assertTrue(AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled)
        context = PlayerNowPlayingServiceTest.RecordingServiceContext(RuntimeEnvironment.getApplication())
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(NOW_PLAYING_CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW),
        )
        PlayerNowPlayingService.hide(context, Any())
        context.takeCall("stop")
    }

    @Test
    fun retiredControllerCannotHideReplacementAndCurrentOwnerStillTearsDown() {
        val first = player()
        var replacement: AndroidPlayerNowPlayingController? = null
        val controller = Robolectric.buildService(PlayerNowPlayingService::class.java).create()
        try {
            first.updateMetadata(PlayerNowPlayingInfo("First owner"))
            flushControllerActions()
            val oldStart = context.takeCall("start")

            val current = player().also { replacement = it }
            current.updateMetadata(PlayerNowPlayingInfo("Replacement"))
            flushControllerActions()
            first.clear()
            flushControllerActions()
            val service = controller.get()
            service.onStartCommand(oldStart, 0, 1)
            assertFalse(shadowOf(service).isStoppedBySelf)
            assertEquals("Replacement", shadowOf(service).lastForegroundNotification?.extras?.getString(Notification.EXTRA_TITLE))

            current.updateMetadata(PlayerNowPlayingInfo("Replacement updated"))
            flushControllerActions()
            first.release()
            flushControllerActions()
            service.onStartCommand(oldStart, 0, 2)
            assertFalse(shadowOf(service).isStoppedBySelf)
            assertEquals("Replacement updated", shadowOf(service).lastForegroundNotification?.extras?.getString(Notification.EXTRA_TITLE))

            // Current-owner teardown still stops the service. A delayed request
            // must promote with its parcel if no live owner exists, then stop.
            current.release()
            flushControllerActions()
            context.takeCall("stop")
            service.onStartCommand(oldStart, 0, 3)
            assertEquals("First owner", shadowOf(service).lastForegroundNotification?.extras?.getString(Notification.EXTRA_TITLE))
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally {
            first.release()
            replacement?.release()
            flushControllerActions()
            controller.destroy()
        }
    }

    private fun player(): AndroidPlayerNowPlayingController =
        AndroidPlayerNowPlayingController(
            context,
            AndroidPlayerNowPlayingController.PlaybackControls(
                play = {},
                pause = {},
                seekTo = {},
                seekBy = {},
            ),
        )

    private fun flushControllerActions() {
        shadowOf(Looper.getMainLooper()).idle()
    }

}
