package com.nuvio.app.features.plugins

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.plugins_error_unavailable_build
import org.jetbrains.compose.resources.getString

object PluginRepository {
    private val disabledState = MutableStateFlow(PluginsUiState(pluginsEnabled = false))

    val uiState: StateFlow<PluginsUiState> = disabledState.asStateFlow()

    fun initialize() = Unit

    fun onProfileChanged(profileId: Int) = Unit

    fun beginAccountCleanup() = Unit

    fun endAccountCleanup() = Unit

    fun clearLocalState() = Unit

    suspend fun pullFromServer(profileId: Int) = Unit

    suspend fun addRepository(rawUrl: String): AddPluginRepositoryResult =
        AddPluginRepositoryResult.Error(getString(Res.string.plugins_error_unavailable_build))

    fun removeRepository(manifestUrl: String) = Unit

    fun refreshAll() = Unit

    fun refreshRepository(manifestUrl: String, pushAfterRefresh: Boolean = false) = Unit

    fun toggleScraper(scraperId: String, enabled: Boolean) = Unit

    fun setPluginsEnabled(enabled: Boolean) = Unit

    fun setGroupStreamsByRepository(enabled: Boolean) = Unit

    fun setLocalPluginSearchPaused(paused: Boolean) = Unit

    fun getEnabledScrapersForType(type: String): List<PluginScraper> = emptyList()

    suspend fun testScraper(scraperId: String): Result<List<PluginRuntimeResult>> =
        Result.failure(UnsupportedOperationException(getString(Res.string.plugins_error_unavailable_build)))

    suspend fun executeScraper(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): Result<List<PluginRuntimeResult>> =
        Result.failure(UnsupportedOperationException(getString(Res.string.plugins_error_unavailable_build)))
}