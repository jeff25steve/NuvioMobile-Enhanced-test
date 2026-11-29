package com.nuvio.app.features.voice

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.settings.VoiceSearchSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

data class VoiceSearchUiState(
    val isListening: Boolean = false,
    val audioLevel: Float = 0f,
    val statusMessage: String? = null,
)

data class LocalVoiceSearchResult(
    val meta: MetaDetails,
    val title: String,
)

object VoiceSearchCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(VoiceSearchUiState())
    val uiState: StateFlow<VoiceSearchUiState> = _uiState.asStateFlow()

    private val resultChannel = Channel<LocalVoiceSearchResult>(Channel.BUFFERED)
    val results: Flow<LocalVoiceSearchResult> = resultChannel.receiveAsFlow()

    fun start() {
        VoiceSearchSettingsRepository.ensureLoaded()
        val settings = VoiceSearchSettingsRepository.state.value
        when {
            !settings.enabled -> return
            !settings.moviesEnabled && !settings.tvShowsEnabled -> {
                _uiState.value = VoiceSearchUiState(
                    statusMessage = "Turn on Movies or TV shows in Voice search settings.",
                )
                return
            }
            _uiState.value.isListening -> return
        }

        _uiState.value = VoiceSearchUiState(isListening = true)
        PlatformVoiceSearch.start()
    }

    fun cancel() {
        PlatformVoiceSearch.stop()
        _uiState.value = VoiceSearchUiState()
    }

    fun receivePlatformLevel(level: Float) {
        if (_uiState.value.isListening) {
            _uiState.value = _uiState.value.copy(audioLevel = level.coerceIn(0f, 1f))
        }
    }

    fun receivePlatformTranscript(spokenTitle: String) {
        val transcript = spokenTitle.trim()
        _uiState.value = VoiceSearchUiState()
        if (transcript.isBlank()) {
            receivePlatformError("No title was heard. Press and hold Search to try again.")
            return
        }

        scope.launch {
            VoiceSearchSettingsRepository.ensureLoaded()
            val settings = VoiceSearchSettingsRepository.state.value
            val candidates = runCatching {
                LocalVoiceTitleIndex.readCandidates()
            }.getOrDefault(emptyList())

            when (
                val match = LocalTitleMatcher.match(
                    spokenTitle = transcript,
                    candidates = candidates,
                    includeMovies = settings.moviesEnabled,
                    includeTvShows = settings.tvShowsEnabled,
                )
            ) {
                is LocalTitleMatch.Found -> {
                    resultChannel.send(
                        LocalVoiceSearchResult(
                            meta = match.candidate.meta,
                            title = match.candidate.title,
                        ),
                    )
                }
                is LocalTitleMatch.Ambiguous -> {
                    val names = match.candidates.take(3).joinToString(", ") { it.title }
                    _uiState.value = VoiceSearchUiState(
                        statusMessage = "More than one local match: $names. Try the full title.",
                    )
                }
                LocalTitleMatch.NoMatch -> {
                    _uiState.value = VoiceSearchUiState(
                        statusMessage = "No close match in your local catalogue. Try Search instead.",
                    )
                }
            }
        }
    }

    fun receivePlatformError(message: String) {
        _uiState.value = VoiceSearchUiState(statusMessage = message)
    }

    fun receivePlatformEnded() {
        if (_uiState.value.isListening) {
            _uiState.value = VoiceSearchUiState()
        }
    }
}
