package com.nuvio.app.features.watchprogress

import android.app.Application
import com.nuvio.app.features.details.MetadataAccessOwner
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
        fun owner(row: String, generation: Int) = ResumePromptOwner(
            MetadataAccessOwner(row) { action -> action(); true }, generation,
        ) { true }
        val firstOwner = owner("account-A:slot-7:row-A", 1)
        val currentOwner = mutableStateOf(firstOwner)
        lateinit var state: MutableState<ContinueWatchingItem?>
        lateinit var previous: MutableState<ContinueWatchingItem?>
        val prompt = ContinueWatchingItem(
            parentMetaId = "movie", parentMetaType = "movie", videoId = "video",
            title = "Resume title", subtitle = "", imageUrl = null,
            resumePositionMs = 20_000L, durationMs = 100_000L, progressFraction = 0.2f,
        )
        compose.setContent {
            val current = rememberResumePromptItem(currentOwner.value.key)
            SideEffect { state = current }
        }
        compose.runOnIdle {
            state.value = prompt
            currentOwner.value = owner("account-A:slot-7:row-A", 1)
        }
        compose.runOnIdle { assertEquals(prompt, state.value) }
        for (next in listOf(
            owner("account-A:slot-9:row-B", 1),
            owner("account-B:slot-9:row-C", 1),
            owner("account-B:slot-9:replacement-row", 1),
            owner("account-B:slot-9:replacement-row", 2),
        )) {
            compose.runOnIdle {
                state.value = prompt
                assertEquals(prompt, state.value)
                previous = state
                currentOwner.value = next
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
