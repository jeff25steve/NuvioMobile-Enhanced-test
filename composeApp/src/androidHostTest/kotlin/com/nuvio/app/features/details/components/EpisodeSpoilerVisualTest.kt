package com.nuvio.app.features.details.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import com.nuvio.app.core.ui.CardDepthStyleRepository
import com.nuvio.app.core.ui.CardDepthStyleStorage
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaEpisodeCardStyle
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import com.nuvio.app.features.watched.watchedItemKeys
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w411dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EpisodeSpoilerVisualTest {
    @get:Rule val compose = createComposeRule()

    @BeforeTest
    fun initializeTheme() {
        ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()
        CardDepthStyleStorage.initialize(RuntimeEnvironment.getApplication())
        CardDepthStyleRepository.clearLocalState()
        CardDepthStyleRepository.ensureLoaded()
    }

    @AfterTest
    fun cleanupTheme() {
        CardDepthStyleRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun actualHorizontalEpisodeCardMasksTextAndRevealsWhenDisabled() = assertCard(MetaEpisodeCardStyle.Horizontal)

    @Test
    fun actualListEpisodeCardMasksTextAndRevealsWhenDisabled() = assertCard(MetaEpisodeCardStyle.List)

    private fun assertCard(style: MetaEpisodeCardStyle) {
        val hide = mutableStateOf(true)
        val watchedKeys = mutableStateOf(emptySet<String>())
        var selected: MetaVideo? = null
        val video = MetaVideo(
            id = "test:1:2", title = "The secret ending",
            overview = "A surprise revelation", season = 1, episode = 2,
        )
        val meta = MetaDetails(id = "test", type = "series", name = "Test series", videos = listOf(video))
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize()) {
                    DetailSeriesContent(
                        meta = meta,
                        episodeCardStyle = style,
                        episodeDownloadFor = { null },
                        hideUnwatchedEpisodeText = hide.value,
                        watchedKeys = watchedKeys.value,
                        onEpisodeClick = { selected = it },
                        selectedSeason = 1,
                        onSeasonSelected = {},
                    )
                }
            }
        }
        compose.onAllNodesWithText(video.title, substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText(video.overview!!, substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithContentDescription(video.title, substring = true, useUnmergedTree = true).assertCountEquals(0)
        assertTrue(compose.onAllNodesWithText("Episode 2", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNode(hasText("Episode 2", substring = true) and hasClickAction()).performClick()
        compose.runOnIdle {
            assertSame(video, selected)
            watchedKeys.value = watchedItemKeys(type = meta.type, id = meta.id, season = video.season, episode = video.episode)
        }
        assertTrue(compose.onAllNodesWithText(video.title, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText(video.overview!!, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.runOnIdle { watchedKeys.value = emptySet() }
        compose.onAllNodesWithText(video.title, substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.runOnIdle { hide.value = false }
        assertTrue(compose.onAllNodesWithText(video.title, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText(video.overview!!, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }
}
