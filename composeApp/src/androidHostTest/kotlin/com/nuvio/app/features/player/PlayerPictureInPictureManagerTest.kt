package com.nuvio.app.features.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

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
        try {
            val videoSize = IntSize(1920, 1080)
            PlayerPictureInPictureManager.updateSession(first, true, true, videoSize)
            PlayerPictureInPictureManager.updateSession(first, true, true, videoSize)
            assertEquals(1, first.appliedParams.size)
            assertTrue(first.appliedParams.single().isAutoEnterEnabled)

            firstController.pause().stop().destroy()
            PlayerPictureInPictureManager.clearSession(first)
            PlayerPictureInPictureManager.updateSession(second, true, true, videoSize)
            PlayerPictureInPictureManager.updateSession(second, true, true, videoSize)
            assertEquals(1, second.appliedParams.size)
            assertTrue(second.appliedParams.single().isAutoEnterEnabled)
        } finally {
            PlayerPictureInPictureManager.clearSession(second)
            secondController.pause().stop().destroy()
            if (!first.isDestroyed) firstController.pause().stop().destroy()
        }
    }

    class RecordingActivity : Activity() {
        val appliedParams = mutableListOf<PictureInPictureParams>()

        override fun setPictureInPictureParams(params: PictureInPictureParams) {
            appliedParams += params
        }
    }
}
