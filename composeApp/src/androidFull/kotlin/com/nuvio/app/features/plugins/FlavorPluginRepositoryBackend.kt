package com.nuvio.app.features.plugins

import kotlinx.coroutines.flow.StateFlow

private object FlavorPluginRepositoryBackend : PluginRepositoryBackend {
    override val uiState: StateFlow<PluginsUiState> get() = PluginRepository.uiState
    override fun initialize() = PluginRepository.initialize()
    override fun onProfileChanged(profileId: Int) = PluginRepository.onProfileChanged(profileId)
    override fun beginAccountCleanup() = PluginRepository.beginAccountCleanup()
    override fun endAccountCleanup() = PluginRepository.endAccountCleanup()
    override fun clearLocalState() = PluginRepository.clearLocalState()
    override suspend fun pullFromServer(profileId: Int) = PluginRepository.pullFromServer(profileId)
    override suspend fun addRepository(rawUrl: String): AddPluginRepositoryResult = PluginRepository.addRepository(rawUrl)
    override fun removeRepository(manifestUrl: String) = PluginRepository.removeRepository(manifestUrl)
    override fun refreshAll() = PluginRepository.refreshAll()
    override fun refreshRepository(manifestUrl: String, pushAfterRefresh: Boolean) = PluginRepository.refreshRepository(manifestUrl, pushAfterRefresh)
    override fun toggleScraper(scraperId: String, enabled: Boolean) = PluginRepository.toggleScraper(scraperId, enabled)
    override fun setPluginsEnabled(enabled: Boolean) = PluginRepository.setPluginsEnabled(enabled)
    override fun setGroupStreamsByRepository(enabled: Boolean) = PluginRepository.setGroupStreamsByRepository(enabled)
    override fun setLocalPluginSearchPaused(paused: Boolean) = PluginRepository.setLocalPluginSearchPaused(paused)
    override fun getEnabledScrapersForType(type: String): List<PluginScraper> = PluginRepository.getEnabledScrapersForType(type)
    override suspend fun testScraper(scraperId: String): Result<List<PluginRuntimeResult>> = PluginRepository.testScraper(scraperId)
    override suspend fun executeScraper(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): Result<List<PluginRuntimeResult>> = PluginRepository.executeScraper(scraper, tmdbId, mediaType, season, episode)
}

internal fun selectedPluginRepositoryBackend(): PluginRepositoryBackend = FlavorPluginRepositoryBackend
