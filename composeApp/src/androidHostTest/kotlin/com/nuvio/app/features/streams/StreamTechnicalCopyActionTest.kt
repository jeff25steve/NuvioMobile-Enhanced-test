package com.nuvio.app.features.streams

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetadataAccessOwner
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StreamTechnicalCopyActionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyExplicitCurrentActionRequestsCopyAtLargeText() {
        val available = mutableStateOf(false)
        var copied = 0
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.width(280.dp)) {
                        StreamTechnicalCopyAction(if (available.value) ({ copied++ }) else null)
                    }
                }
            }
        }
        compose.onNodeWithText("Copy info").assertDoesNotExist()
        compose.runOnIdle { available.value = true; assertEquals(0, copied) }
        val action = compose.onNodeWithText("Copy info").assertIsDisplayed().assertHasClickAction()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Copy info", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get -> assertTrue(get(layouts)) }
        assertTrue(layouts.isNotEmpty() && layouts.none { it.hasVisualOverflow },
            "The actual contextual action must fit at 200% text")
        action.performClick()
        compose.runOnIdle { assertEquals(1, copied); available.value = false }
        action.assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, copied) }
    }
    @Test
    fun retainedCallbackCannotCopyAfterRouteDisposalWithoutAnotherActiveStateFrame() {
        val shown = mutableStateOf(true)
        val owner = MetadataAccessOwner(Any()) { action -> action(); true }
        val stream = StreamItem(name = "1080p", addonName = "Fixture", addonId = "fixture")
        val current = StreamsUiState(requestToken = "fixture", groups = listOf(
            AddonStreamGroup("Fixture", "fixture", listOf(stream)),
        ))
        var copied = 0
        var queued: (() -> Unit)? = null
        compose.setContent {
            NuvioTheme {
                if (shown.value) {
                    val lifetime = rememberStreamTechnicalCopyLifetime("fixture")
                    val admission = remember(lifetime) {
                        checkNotNull(captureStreamTechnicalCopySelection(stream, owner, lifetime, "fixture", current, true))
                    }
                    val copy: () -> Unit = {
                        if (admission.isCurrent(current, stream, true)) { copied++ }
                    }
                    SideEffect { queued = copy }
                    StreamTechnicalCopyAction(copy)
                }
            }
        }
        compose.onNodeWithText("Copy info").performClick()
        compose.runOnIdle {
            assertEquals(1, copied)
            shown.value = false
        }
        compose.onNodeWithText("Copy info").assertDoesNotExist()
        compose.runOnIdle {
            checkNotNull(queued).invoke()
            assertEquals(1, copied)
        }
    }

}
