package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp")
class PlaybackInfoOnDemandHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun actualModalDoesNotReadMediaJsonWhileClosedAndShowsCurrentExactCodecWhenOpened() {
        val visible = mutableStateOf(false)
        val payload = mutableStateOf("""{"engine":"ExoPlayer","videoCodec":"AVC","videoWidth":1920,"videoHeight":1080}""")
        val reads = AtomicInteger()
        compose.setContent {
            MaterialTheme {
                PlaybackInfoModal(visible = visible.value, mediaInfoJson = {
                    reads.incrementAndGet()
                    payload.value
                }, onDismiss = {})
            }
        }
        compose.waitForIdle()
        assertEquals(0, reads.get())
        compose.runOnIdle {
            payload.value = """{"engine":"ExoPlayer","videoCodec":"HEVC","videoWidth":1920,"videoHeight":1080}"""
        }
        compose.waitForIdle()
        assertEquals(0, reads.get())

        compose.runOnIdle { visible.value = true }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("HEVC").assertIsDisplayed()
        assertTrue(reads.get() > 0)

        compose.runOnIdle { visible.value = false }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val afterExit = reads.get()
        compose.runOnIdle {
            payload.value = """{"engine":"ExoPlayer","videoCodec":"AV1","videoWidth":1920,"videoHeight":1080}"""
        }
        compose.waitForIdle()
        assertEquals(afterExit, reads.get())

        compose.runOnIdle { visible.value = true }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("AV1").assertIsDisplayed()
    }
}
