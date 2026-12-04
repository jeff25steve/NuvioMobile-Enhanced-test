package com.nuvio.app.features.settings

import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.voice.VoiceSearchCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VoiceSearchSettingsState(
    val enabled: Boolean = false,
    val moviesEnabled: Boolean = true,
    val tvShowsEnabled: Boolean = true,
    val connectedSourcesEnabled: Boolean = false,
    val connectedSourcesDisclosureAcknowledged: Boolean = false,
    val artworkAndTitleEnabled: Boolean = true,
) {
    val canUseConnectedSources: Boolean
        get() = connectedSourcesEnabled && connectedSourcesDisclosureAcknowledged
}

/**
 * Voice-search permission preferences are stored locally and scoped to the active profile.
 * They are intentionally excluded from profile settings sync.
 */
object VoiceSearchSettingsRepository {
    private val _state = MutableStateFlow(VoiceSearchSettingsState())
    val state: StateFlow<VoiceSearchSettingsState> = _state.asStateFlow()

    private var loadedProfileId: Int? = null

    fun ensureLoaded() {
        val profileId = ProfileRepository.activeProfileId
        if (loadedProfileId == profileId) return
        loadedProfileId = profileId
        _state.value = VoiceSearchSettingsState(
            enabled = ThemeSettingsStorage.loadVoiceSearchEnabled() ?: false,
            moviesEnabled = ThemeSettingsStorage.loadVoiceSearchMoviesEnabled() ?: true,
            tvShowsEnabled = ThemeSettingsStorage.loadVoiceSearchTvShowsEnabled() ?: true,
            connectedSourcesEnabled = ThemeSettingsStorage.loadVoiceSearchConnectedSourcesEnabled() ?: false,
            connectedSourcesDisclosureAcknowledged =
                ThemeSettingsStorage.loadVoiceSearchConnectedSourcesDisclosureAcknowledged() ?: false,
            artworkAndTitleEnabled = ThemeSettingsStorage.loadVoiceSearchArtworkAndTitleEnabled() ?: true,
        )
    }

    fun onProfileChanged() {
        loadedProfileId = null
        ensureLoaded()
        VoiceSearchCoordinator.onProfileChanged()
    }

    fun setEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_state.value.enabled == enabled) return
        _state.value = _state.value.copy(enabled = enabled)
        ThemeSettingsStorage.saveVoiceSearchEnabled(enabled)
        if (!enabled) VoiceSearchCoordinator.cancel()
    }

    fun setArtworkAndTitleEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_state.value.artworkAndTitleEnabled == enabled) return
        _state.value = _state.value.copy(artworkAndTitleEnabled = enabled)
        ThemeSettingsStorage.saveVoiceSearchArtworkAndTitleEnabled(enabled)
    }

    fun setMoviesEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_state.value.moviesEnabled == enabled) return
        _state.value = _state.value.copy(moviesEnabled = enabled)
        ThemeSettingsStorage.saveVoiceSearchMoviesEnabled(enabled)
    }

    fun setTvShowsEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_state.value.tvShowsEnabled == enabled) return
        _state.value = _state.value.copy(tvShowsEnabled = enabled)
        ThemeSettingsStorage.saveVoiceSearchTvShowsEnabled(enabled)
    }

    /**
     * A connected search cannot be enabled until its third-party query-retention disclosure
     * has been acknowledged for the active profile.
     */
    fun setConnectedSourcesEnabled(enabled: Boolean): Boolean {
        ensureLoaded()
        if (enabled && !_state.value.connectedSourcesDisclosureAcknowledged) return false
        if (_state.value.connectedSourcesEnabled != enabled) {
            _state.value = _state.value.copy(connectedSourcesEnabled = enabled)
            ThemeSettingsStorage.saveVoiceSearchConnectedSourcesEnabled(enabled)
        }
        return true
    }

    fun acknowledgeConnectedSourcesDisclosure() {
        ensureLoaded()
        if (_state.value.connectedSourcesDisclosureAcknowledged) return
        _state.value = _state.value.copy(connectedSourcesDisclosureAcknowledged = true)
        ThemeSettingsStorage.saveVoiceSearchConnectedSourcesDisclosureAcknowledged(true)
    }
}
