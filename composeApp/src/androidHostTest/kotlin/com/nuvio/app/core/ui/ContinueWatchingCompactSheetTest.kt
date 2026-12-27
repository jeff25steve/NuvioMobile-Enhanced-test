package com.nuvio.app.core.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h320dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContinueWatchingCompactSheetTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initializeTheme() {
        ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
        PosterCardStyleStorage.initialize(RuntimeEnvironment.getApplication())
        PosterCardStyleRepository.clearLocalState()
        PosterCardStyleRepository.ensureLoaded()
    }

    @AfterTest
    fun cleanupTheme() {
        PosterCardStyleRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun compactBodyCanScrollToAndActivateRemoveWithoutChangingOtherActions() {
        val item = ContinueWatchingItem(
            parentMetaId = "fixture-title",
            parentMetaType = "series",
            videoId = "fixture-title:1:2",
            title = "Fixture series",
            subtitle = "Season 1 episode 2",
            imageUrl = null,
            seasonNumber = 1,
            episodeNumber = 2,
            resumePositionMs = 1000L,
            durationMs = 2000L,
            progressFraction = 0.5f,
        )
        var removeClicks = 0
        var actionDispatches = 0
        compose.setContent {
            NuvioTheme {
                val tokens = MaterialTheme.nuvio
                Box(
                    Modifier.fillMaxSize().background(tokens.colors.background),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(300.dp, 240.dp)
                            .clip(RoundedCornerShape(NuvioTokens.Space.s28))
                            .background(tokens.colors.surfaceSheet),
                    ) {
                        CompositionLocalProvider(LocalBottomInsetsConsumed provides true) {
                            ContinueWatchingActionSheetContent(
                                item = item,
                                showManualPlayOption = true,
                                showDetailsOption = true,
                                onOpenDetails = { error("Unexpected details action") },
                                onStartFromBeginning = { error("Unexpected restart action") },
                                onPlayManually = { error("Unexpected manual action") },
                                onMarkWatched = null,
                                onRemove = { removeClicks++ },
                                dismissAfter = { action -> actionDispatches++; action() },
                            )
                        }
                    }
                }
            }
        }

        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).assertExists()
        compose.onNodeWithText("Go to details").assertIsDisplayed()
        compose.onNodeWithText("Remove").assertIsNotDisplayed()
        captureHostedVisualEvidence("before-scroll")
        compose.onNodeWithText("Remove").performScrollTo().assertIsDisplayed()
        captureHostedVisualEvidence("remove-visible")
        compose.onNodeWithText("Remove").performClick()
        compose.runOnIdle {
            assertEquals(1, removeClicks)
            assertEquals(1, actionDispatches)
        }
    }

    /** Evidence for the production body, not the platform window positioning. */
    private fun captureHostedVisualEvidence(state: String) {
        if (System.getenv("GITHUB_ACTIONS") != "true") return
        val project = if (File("composeApp").isDirectory) File("composeApp") else File(".")
        val dir = File(project, "build/test-results/testAndroidHostTest/visual-evidence")
        check(dir.mkdirs() || dir.isDirectory)
        File(dir, "continue-watching-compact-$state.png").outputStream().use { stream ->
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
