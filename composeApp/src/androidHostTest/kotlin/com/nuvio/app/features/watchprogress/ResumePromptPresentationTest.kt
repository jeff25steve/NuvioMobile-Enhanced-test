package com.nuvio.app.features.watchprogress

import android.app.Application
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ResumePromptPresentationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun changingProfileAccountOrGenerationDiscardsPreviousPromptAndLateWrites() {
        val firstOwner = ResumePromptOwner(7, "first-account" to false, 1)
        val owner = mutableStateOf(firstOwner)
        lateinit var state: MutableState<ContinueWatchingItem?>
        lateinit var previous: MutableState<ContinueWatchingItem?>
        val prompt = ContinueWatchingItem(
            parentMetaId = "movie", parentMetaType = "movie", videoId = "video",
            title = "Resume title", subtitle = "", imageUrl = null,
            resumePositionMs = 20_000L, durationMs = 100_000L, progressFraction = 0.2f,
        )
        compose.setContent {
            val current = rememberResumePromptItem(owner.value)
            SideEffect { state = current }
        }
        for (next in listOf(
            firstOwner.copy(profileId = 9),
            firstOwner.copy(profileId = 9, authenticatedIdentity = "second-account" to false),
            firstOwner.copy(profileId = 9, authenticatedIdentity = "second-account" to false, contentGeneration = 2),
        )) {
            compose.runOnIdle {
                state.value = prompt
                assertEquals(prompt, state.value)
                previous = state
                owner.value = next
            }
            compose.runOnIdle {
                assertNull(state.value)
                // A completion associated with the previous composition cannot populate the new holder.
                previous.value = prompt
                assertNull(state.value)
            }
        }
    }
}
