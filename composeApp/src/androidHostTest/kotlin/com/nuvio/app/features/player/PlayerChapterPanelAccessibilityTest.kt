package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-port")
class PlayerChapterPanelAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Before
    fun initializeTheme() {
        ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
    }

    @After
    fun cleanupTheme() {
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun portraitLargeTextReturnsToCurrentChapterWithoutSeekingOrYankingBrowse() = verifyPanel("portrait", true)

    @Test
    @Config(qualifiers = "en-rUS-w640dp-h320dp-land")
    fun compactLandscapeLargeTextPreservesChapterTitleTimeAndActions() = verifyPanel("landscape", false)

    @Test
    @Config(qualifiers = "en-rUS-w640dp-h240dp-land")
    fun veryShortLandscapeKeepsCurrentChapterActionReachableWithoutHeaderOscillation() = verifyPanel("short-landscape", false)

    private fun verifyPanel(name: String, verifyRetiredAction: Boolean) {
        val minute = 60_000L
        val chapters = List(20) { index ->
            PlayerChapter(
                startMs = index * minute,
                title = if (index == 3) "A quiet return" else "Scene ${index + 1}",
            )
        }
        val visible = mutableStateOf(true)
        val position = mutableStateOf(3 * minute + 20_000L)
        val selected = mutableListOf<Int>()
        var dismisses = 0

        compose.setContent {
            NuvioTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    PlayerChaptersPanel(
                        visible = visible.value,
                        chapters = chapters,
                        positionMs = position.value,
                        durationMs = 20 * minute,
                        onChapterSelected = { selected += it },
                        onDismiss = { dismisses++ },
                    )
                }
            }
        }

        val list = compose.onNodeWithTag("player_chapter_list")
        val returnAction = compose.onNodeWithTag("player_chapter_return_current")
        val current = compose.onNodeWithTag("player_chapter_row_${chapters[3].startMs}")
        current.assertIsDisplayed()
        returnAction.assertDoesNotExist()
        assertTrue(current.getUnclippedBoundsInRoot().height >= 48.dp)
        assertReadableText("A quiet return")
        val startText = formatPlaybackTime(chapters[3].startMs)
        assertReadableText(startText)
        capture("current-$name")

        list.performScrollToIndex(15)
        compose.onNodeWithTag("player_chapter_row_${chapters[15].startMs}").assertIsDisplayed()
        returnAction.assertIsDisplayed().assertHasClickAction()
        assertTrue(returnAction.getUnclippedBoundsInRoot().height >= 48.dp)
        // Playback advances while the user is browsing elsewhere; no implicit jump.
        compose.runOnIdle { position.value = 5 * minute }
        compose.onNodeWithTag("player_chapter_row_${chapters[15].startMs}").assertIsDisplayed()
        returnAction.assertIsDisplayed()
        capture("browsing-$name")
        returnAction.performClick()
        compose.onNodeWithTag("player_chapter_row_${chapters[5].startMs}").assertIsDisplayed()
        returnAction.assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(selected.isEmpty())
            assertEquals(0, dismisses)
        }

        if (verifyRetiredAction) {
            list.performScrollToIndex(15)
            val queued = assertNotNull(returnAction.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            compose.runOnIdle { visible.value = false }
            compose.waitForIdle()
            compose.runOnIdle { visible.value = true }
            compose.onNodeWithTag("player_chapter_row_${chapters[5].startMs}").assertIsDisplayed()
            list.performScrollToIndex(15)
            returnAction.assertIsDisplayed()
            compose.runOnIdle { queued() }
            compose.onNodeWithTag("player_chapter_row_${chapters[15].startMs}").assertIsDisplayed()
            returnAction.assertIsDisplayed()
            returnAction.performClick()
            compose.onNodeWithTag("player_chapter_row_${chapters[5].startMs}").assertIsDisplayed()
        }
        // Existing chapter selection still dispatches the same index; return never does.
        compose.onNodeWithTag("player_chapter_row_${chapters[5].startMs}").performClick()
        compose.runOnIdle { assertEquals(listOf(5), selected) }
    }

    private fun assertReadableText(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        node.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow, "Clipped chapter text: $text")
    }

    private fun capture(name: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val bitmap = compose.onNodeWithTag("player_chapters_panel", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        try {
            val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
            val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
            check(dir.mkdirs() || dir.isDirectory)
            File(dir, "chapter-panel-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
}
