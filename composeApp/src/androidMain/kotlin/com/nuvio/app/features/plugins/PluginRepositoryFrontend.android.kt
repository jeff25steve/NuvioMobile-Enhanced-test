package com.nuvio.app.features.plugins

import kotlinx.coroutines.flow.StateFlow

actual object PluginRepositoryFrontend {
    private val backend: PluginRepositoryBackend = selectedPluginRepositoryBackend()
    actual val uiState: StateFlow<PluginsUiState> = backend.uiState
    actual fun initialize() = backend.initialize()
    actual fun onProfileChanged(profileId: Int) = backend.onProfileChanged(profileId)
    actual fun beginAccountCleanup() = backend.beginAccountCleanup()
    actual fun endAccountCleanup() = backend.endAccountCleanup()
    actual fun clearLocalState() = backend.clearLocalState()
    actual suspend fun pullFromServer(profileId: Int) = backend.pullFromServer(profileId)
    actual suspend fun addRepository(rawUrl: String): AddPluginRepositoryResult = backend.addRepository(rawUrl)
    actual fun removeRepository(manifestUrl: String) = backend.removeRepository(manifestUrl)
    actual fun refreshAll() = backend.refreshAll()
    actual fun refreshRepository(manifestUrl: String, pushAfterRefresh: Boolean) = backend.refreshRepository(manifestUrl, pushAfterRefresh)
    actual fun toggleScraper(scraperId: String, enabled: Boolean) = backend.toggleScraper(scraperId, enabled)
    actual fun setPluginsEnabled(enabled: Boolean) = backend.setPluginsEnabled(enabled)
    actual fun setGroupStreamsByRepository(enabled: Boolean) = backend.setGroupStreamsByRepository(enabled)
    actual fun setLocalPluginSearchPaused(paused: Boolean) = backend.setLocalPluginSearchPaused(paused)
    actual fun getEnabledScrapersForType(type: String): List<PluginScraper> = backend.getEnabledScrapersForType(type)
    actual suspend fun testScraper(scraperId: String): Result<List<PluginRuntimeResult>> = backend.testScraper(scraperId)
    actual suspend fun executeScraper(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): Result<List<PluginRuntimeResult>> = backend.executeScraper(scraper, tmdbId, mediaType, season, episode)
}
