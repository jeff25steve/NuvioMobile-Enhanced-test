package com.nuvio.app.features.player.anime

import com.nuvio.app.features.player.AnimeSharpenModeBalanced
import com.nuvio.app.features.player.AnimeSharpenModePerformance
import com.nuvio.app.features.player.AnimeSharpenModeQuality
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.player.animeShaderSelection
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AnimeSettingsProjectionTest {
    private val modes = listOf(AnimeSharpenModeQuality, AnimeSharpenModeBalanced, AnimeSharpenModePerformance)

    @Test
    fun liveSettingsFlowDoesNotDropEnabledSharpeningModeChanges() = runTest {
        val changes = modes.map { mode ->
            PlayerSettingsUiState(androidAnimeLineSharpenEnabled = true, androidAnimeSharpenMode = mode)
        }
        val selections = changes.asFlow()
            .map { it.animeShaderSelection().forContent(true) }
            .distinctUntilChanged().toList()
        assertEquals(modes, selections.map { it.sharpenMode })
        assertEquals(
            1,
            changes.asFlow().map { it.animeShaderSelection().forContent(false) }.distinctUntilChanged().toList().size,
        )
        assertEquals(
            1,
            changes.asFlow().map { it.copy(androidAnimeLineSharpenEnabled = false).animeShaderSelection() }
                .distinctUntilChanged().toList().size,
        )
    }
}
