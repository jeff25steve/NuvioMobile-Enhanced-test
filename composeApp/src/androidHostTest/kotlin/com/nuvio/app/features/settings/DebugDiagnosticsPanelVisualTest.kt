package com.nuvio.app.features.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.core.logging.InAppLogEntry
import com.nuvio.app.core.logging.InAppLogLevel
import com.nuvio.app.core.logging.summarizeInAppLogs
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.LocalScreenActive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DebugDiagnosticsPanelVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test fun phoneLargeTextOpensRefreshesAndClosesOnlyOnExplicitAction() {
        val count = mutableStateOf(3)
        val active = mutableStateOf(true)
        var reads = 0
        var densityPx = 0f
        var renderedActions: DebugDiagnosticsActions? = null
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, 2f),
                    LocalScreenActive provides active.value,
                ) {
                    densityPx = LocalDensity.current.density
                    Column(Modifier.fillMaxSize()) {
                        SettingsGroup(isTablet = false) {
                            val actions = rememberDebugDiagnosticsActions {
                                reads++
                                summary(count.value)
                            }
                            SideEffect { renderedActions = actions }
                            DebugDiagnosticsEntry(isTablet = false, actions = actions)
                        }
                    }
                }
            }
        }
        compose.runOnIdle { assertEquals(0, reads) }
        compose.onNode(isDialog()).assertDoesNotExist()
        val entry = compose.onNode(hasText("Diagnostics") and hasClickAction()).assertIsDisplayed()
        val oldEntryId = entry.fetchSemanticsNode().id
        val queuedOpen = compose.runOnIdle { checkNotNull(renderedActions)::open }
        entry.performClick()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, reads) }
        capture("phone-top-320-200")
        assertReadable("Retained logs", 2f)
        compose.onNodeWithText("3 of 3000 retained").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("synthetic-private-log-value", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("synthetic-private-tag", substring = true, useUnmergedTree = true).assertDoesNotExist()
        // A producer change does not cause a new snapshot while the dialog is open.
        compose.runOnIdle { count.value = 4 }
        compose.onNodeWithText("3 of 3000 retained").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, reads) }
        val refresh = compose.onNode(hasText("Refresh") and hasClickAction()).performScrollTo().assertIsDisplayed()
        assertTrue(refresh.fetchSemanticsNode().boundsInRoot.height >= 48f * densityPx)
        val queuedRefresh = compose.runOnIdle { checkNotNull(renderedActions)::refresh }
        val queuedClose = compose.runOnIdle { checkNotNull(renderedActions)::close }
        capture("phone-bottom-320-200")
        refresh.performClick()
        compose.runOnIdle { assertEquals(2, reads) }
        compose.onNodeWithText("4 of 3000 retained").performScrollTo().assertIsDisplayed()
        assertReadable("Startup timings", 2f)
        compose.onNode(hasText("Close") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertNotEquals(oldEntryId, compose.onNode(hasText("Diagnostics") and hasClickAction()).fetchSemanticsNode().id)
        // These are the exact app-owned callbacks bound to the rendered nodes,
        // not unsupported actions on detached Compose framework nodes.
        compose.runOnIdle {
            queuedOpen()
            queuedRefresh()
            queuedClose()
            assertEquals(2, reads)
        }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(hasText("Diagnostics") and hasClickAction()).performClick()
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(3, reads)
            queuedRefresh()
            queuedClose()
            assertEquals(3, reads)
        }
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNode(hasText("Close") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        val beforeCoverEntryId = compose.onNode(hasText("Diagnostics") and hasClickAction()).fetchSemanticsNode().id
        val beforeCoverOpen = compose.runOnIdle { checkNotNull(renderedActions)::open }
        compose.runOnIdle { active.value = false }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { beforeCoverOpen(); queuedRefresh(); assertEquals(3, reads) }
        compose.runOnIdle { active.value = true }
        val afterCoverEntry = compose.onNode(hasText("Diagnostics") and hasClickAction()).assertIsDisplayed()
        assertNotEquals(beforeCoverEntryId, afterCoverEntry.fetchSemanticsNode().id)
        compose.runOnIdle { beforeCoverOpen(); assertEquals(3, reads) }
        compose.onNode(isDialog()).assertDoesNotExist()
        afterCoverEntry.performClick()
        compose.runOnIdle { assertEquals(4, reads) }
        compose.runOnIdle { active.value = false }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(4, reads) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h700dp")
    fun tabletUsesSameLocalSnapshotAndShowsRecordedStartupFacts() {
        var reads = 0
        compose.setContent {
            NuvioTheme {
                Column(Modifier.fillMaxSize()) {
                    SettingsGroup(isTablet = true) {
                        DebugDiagnosticsEntry(isTablet = true) {
                            reads++
                            summary(3)
                        }
                    }
                }
            }
        }
        compose.onNode(hasText("Diagnostics") and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(1, reads) }
        capture("tablet-top-900")
        assertReadable("Retained logs", 1f)
        compose.onNodeWithText("Critical preload").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("120 ms").assertIsDisplayed()
        capture("tablet-startup-900")
        compose.onNode(hasText("Close") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun phoneRtlLargeTextKeepsAllDiagnosticActionsReachable() {
        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, 2f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    Column(Modifier.fillMaxSize()) {
                        SettingsGroup(isTablet = false) {
                            DebugDiagnosticsEntry(isTablet = false) { summary(3) }
                        }
                    }
                }
            }
        }
        compose.onNode(hasText("Diagnostics") and hasClickAction()).performClick()
        capture("phone-rtl-320-200")
        assertReadable("Retained logs", 2f)
        compose.onNodeWithText("Critical preload").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("120 ms").assertIsDisplayed()
        compose.onNode(hasText("Refresh") and hasClickAction()).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Close") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    private fun summary(count: Int) = summarizeInAppLogs(
        buildList {
            add(InAppLogEntry("00:00:00", InAppLogLevel.Warn, "Player", "Player", "fixture", "fixture"))
            add(InAppLogEntry("00:00:00", InAppLogLevel.Error, "synthetic-private-tag", "synthetic-private-tag", "synthetic-private-log-value", "synthetic-private-log-value"))
            add(InAppLogEntry("00:00:00", InAppLogLevel.Info, "App/StartupPreload", "App", "critical preload completed in 120ms", "fixture"))
            if (count > 3) add(InAppLogEntry("00:00:00", InAppLogLevel.Debug, "App", "App", "fixture", "fixture"))
        },
        3000,
    )

    private fun assertReadable(label: String, expectedFontScale: Float) {
        val node = compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(expectedFontScale, layout.layoutInput.density.fontScale)
        assertTrue(!layout.hasVisualOverflow)
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        val bitmap = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        try {
            File(dir, "debug-diagnostics-$name.png").outputStream().use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        } finally { bitmap.recycle() }
    }
}
