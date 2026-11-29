package com.nuvio.app.features.voice

import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.VoiceSearchSettingsRepository
import com.nuvio.app.features.settings.VoiceSearchSettingsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

enum class VoiceSearchPhase {
    Idle,
    RequestingPermission,
    PreparingOnDeviceRecognizer,
    Listening,
    ProcessingFinalResult,
    SearchingLocal,
    SearchingConnectedSources,
    ShowingChoices,
    OpeningDetail,
    Unavailable,
    Error,
}

enum class VoiceSearchPlatformError {
    PermissionDenied,
    OnDeviceUnavailable,
    LanguageUnavailable,
    NoSpeech,
    RecognizerBusy,
    Interrupted,
    Unknown,
}

enum class VoiceSearchStartBlockReason {
    Disabled,
    NoMediaTypes,
}

internal fun voiceSearchStartBlockReason(
    settings: VoiceSearchSettingsState,
): VoiceSearchStartBlockReason? = when {
    !settings.enabled -> VoiceSearchStartBlockReason.Disabled
    !settings.moviesEnabled && !settings.tvShowsEnabled -> VoiceSearchStartBlockReason.NoMediaTypes
    else -> null
}

data class VoiceSearchCandidate(
    val mediaId: String,
    val mediaType: String,
    val title: String,
    val sourceLabel: String,
    val score: Int,
) {
    val identity: String get() = "${mediaType.lowercase()}:$mediaId"
}

data class VoiceSearchUiState(
    val phase: VoiceSearchPhase = VoiceSearchPhase.Idle,
    val statusMessage: String? = null,
    val choices: List<VoiceSearchCandidate> = emptyList(),
) {
    val isListening: Boolean get() = phase == VoiceSearchPhase.Listening
    val isSessionActive: Boolean
        get() = phase !in setOf(VoiceSearchPhase.Idle, VoiceSearchPhase.Unavailable, VoiceSearchPhase.Error)
}

data class VoiceSearchNavigationTarget(
    val mediaId: String,
    val mediaType: String,
)

/**
 * Session ownership is deliberately independent of the recogniser implementation so late
 * callbacks can be rejected after cancellation, replacement or profile changes.
 */
internal class VoiceSearchSessionTracker {
    private var nextSessionId = 0L
    private var ownerProfileId: Int? = null
    var currentSessionId: Long? = null
        private set

    fun begin(profileId: Int): Long {
        val sessionId = ++nextSessionId
        ownerProfileId = profileId
        currentSessionId = sessionId
        return sessionId
    }

    fun isCurrent(sessionId: Long, profileId: Int): Boolean =
        currentSessionId == sessionId && ownerProfileId == profileId

    fun end(sessionId: Long): Boolean {
        if (currentSessionId != sessionId) return false
        currentSessionId = null
        return true
    }

    fun invalidateForProfile(profileId: Int): Boolean {
        if (ownerProfileId == null) {
            ownerProfileId = profileId
            return false
        }
        if (ownerProfileId == profileId) return false
        currentSessionId = null
        ownerProfileId = profileId
        return true
    }

    fun invalidate(): Long? {
        val previous = currentSessionId
        currentSessionId = null
        ownerProfileId = null
        return previous
    }
}

object VoiceSearchCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessions = VoiceSearchSessionTracker()
    private val _uiState = MutableStateFlow(VoiceSearchUiState())
    val uiState: StateFlow<VoiceSearchUiState> = _uiState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    // Kept as an in-memory compatibility hand-off while the detail route is migrated to IDs.
    private val resultChannel = Channel<VoiceSearchNavigationTarget>(Channel.BUFFERED)
    val results: Flow<VoiceSearchNavigationTarget> = resultChannel.receiveAsFlow()

    private var searchJob: Job? = null

    fun start() {
        VoiceSearchSettingsRepository.ensureLoaded()
        val settings = VoiceSearchSettingsRepository.state.value
        when (voiceSearchStartBlockReason(settings)) {
            VoiceSearchStartBlockReason.Disabled -> return
            VoiceSearchStartBlockReason.NoMediaTypes -> {
                _uiState.value = VoiceSearchUiState(
                    phase = VoiceSearchPhase.Error,
                    statusMessage = "Turn on Movies or TV shows in Voice search settings.",
                )
                return
            }
            null -> Unit
        }

        val profileId = ProfileRepository.activeProfileId
        val profileChanged = sessions.invalidateForProfile(profileId)
        if (profileChanged) {
            searchJob?.cancel()
            searchJob = null
            _audioLevel.value = 0f
            _uiState.value = VoiceSearchUiState()
        }
        if (sessions.currentSessionId != null) return

        val sessionId = sessions.begin(profileId)
        _audioLevel.value = 0f
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.RequestingPermission)
        PlatformVoiceSearch.setVoiceSurfaceVisible(sessionId, true)
        PlatformVoiceSearch.start(sessionId)
    }

    fun cancel() {
        val sessionId = sessions.invalidate()
        searchJob?.cancel()
        searchJob = null
        _audioLevel.value = 0f
        _uiState.value = VoiceSearchUiState()
        sessionId?.let {
            PlatformVoiceSearch.stop(it)
            PlatformVoiceSearch.setVoiceSurfaceVisible(it, false)
        }
    }

    fun onProfileChanged() = cancel()

    fun receivePlatformPreparing(sessionId: Long) {
        if (!isCurrent(sessionId)) return
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.PreparingOnDeviceRecognizer)
    }

    fun receivePlatformListening(sessionId: Long) {
        if (!isCurrent(sessionId)) return
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.Listening)
    }

    fun receivePlatformLevel(sessionId: Long, level: Float) {
        if (isCurrent(sessionId) && _uiState.value.phase == VoiceSearchPhase.Listening) {
            _audioLevel.value = level.coerceIn(0f, 1f)
        }
    }

    fun receivePlatformTranscript(sessionId: Long, spokenTitle: String) {
        if (!isCurrent(sessionId)) return
        val transcript = spokenTitle.trim()
        _audioLevel.value = 0f
        if (transcript.isBlank()) {
            receivePlatformError(sessionId, VoiceSearchPlatformError.NoSpeech)
            return
        }

        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.ProcessingFinalResult)
        searchJob?.cancel()
        searchJob = scope.launch {
            _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.SearchingLocal)
            try {
                VoiceSearchSettingsRepository.ensureLoaded()
                val settings = VoiceSearchSettingsRepository.state.value
                if (!isCurrent(sessionId)) return@launch

                val candidates = LocalVoiceTitleIndex.readCandidates()
                if (!isCurrent(sessionId)) return@launch
                when (
                    val match = LocalTitleMatcher.match(
                        spokenTitle = transcript,
                        candidates = candidates,
                        includeMovies = settings.moviesEnabled,
                        includeTvShows = settings.tvShowsEnabled,
                    )
                ) {
                    is LocalTitleMatch.Found -> {
                        if (!isCurrent(sessionId)) return@launch
                        val candidate = match.candidate
                        val result = VoiceSearchNavigationTarget(
                            mediaId = candidate.id,
                            mediaType = candidate.type,
                        )
                        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.OpeningDetail)
                        resultChannel.send(result)
                        finishSession(sessionId)
                    }
                    is LocalTitleMatch.Ambiguous -> {
                        if (!isCurrent(sessionId)) return@launch
                        val localChoices = match.candidates.map { scored ->
                            val candidate = scored.candidate
                            VoiceSearchCandidate(
                                mediaId = candidate.id,
                                mediaType = candidate.type,
                                title = candidate.title,
                                sourceLabel = "On this device",
                                score = scored.score,
                            )
                        }
                        val connectedChoices = searchConnectedSourcesIfAllowed(
                            sessionId = sessionId,
                            transcript = transcript,
                            settings = settings,
                        )
                        if (!isCurrent(sessionId)) return@launch
                        showChoices(sessionId, listOf(localChoices, connectedChoices))
                    }
                    LocalTitleMatch.NoMatch -> {
                        if (!isCurrent(sessionId)) return@launch
                        val connectedChoices = searchConnectedSourcesIfAllowed(
                            sessionId = sessionId,
                            transcript = transcript,
                            settings = settings,
                        )
                        if (!isCurrent(sessionId)) return@launch
                        if (connectedChoices.isNotEmpty()) {
                            showChoices(sessionId, listOf(connectedChoices))
                        } else {
                            _uiState.value = VoiceSearchUiState(
                                phase = VoiceSearchPhase.Error,
                                statusMessage = if (settings.canUseConnectedSources) {
                                    "No connected source returned a close match. Try Search instead."
                                } else {
                                    "No close match in your local catalogue. You can enable connected-source search in settings or use Search."
                                },
                            )
                            finishSession(sessionId, preserveUiState = true)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                if (isCurrent(sessionId)) {
                    _uiState.value = VoiceSearchUiState(
                        phase = VoiceSearchPhase.Error,
                        statusMessage = "Voice search couldn't read your local catalogue. Try Search instead.",
                    )
                    finishSession(sessionId, preserveUiState = true)
                }
            }
        }
    }

    private suspend fun searchConnectedSourcesIfAllowed(
        sessionId: Long,
        transcript: String,
        settings: VoiceSearchSettingsState,
    ): List<VoiceSearchCandidate> {
        if (!settings.canUseConnectedSources || !isCurrent(sessionId)) return emptyList()
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.SearchingConnectedSources)
        val candidates = ConnectedVoiceSearchFallback.search(
            finalTitle = transcript,
            includeMovies = settings.moviesEnabled,
            includeTvShows = settings.tvShowsEnabled,
        )
        return candidates.takeIf { isCurrent(sessionId) }.orEmpty()
    }

    private fun showChoices(
        sessionId: Long,
        sources: List<List<VoiceSearchCandidate>>,
    ) {
        if (!isCurrent(sessionId)) return
        val choices = mergeVoiceSearchCandidates(sources)
        if (choices.isEmpty()) {
            _uiState.value = VoiceSearchUiState(
                phase = VoiceSearchPhase.Error,
                statusMessage = "No close match was found. Try Search instead.",
            )
            finishSession(sessionId, preserveUiState = true)
            return
        }
        _uiState.value = VoiceSearchUiState(
            phase = VoiceSearchPhase.ShowingChoices,
            statusMessage = "Choose the title you meant.",
            choices = choices,
        )
    }

    fun selectCandidate(candidate: VoiceSearchCandidate) {
        val sessionId = sessions.currentSessionId ?: return
        if (!isCurrent(sessionId) || _uiState.value.phase != VoiceSearchPhase.ShowingChoices) return
        val selected = _uiState.value.choices.firstOrNull { it.identity == candidate.identity } ?: return
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.OpeningDetail)
        scope.launch {
            resultChannel.send(
                VoiceSearchNavigationTarget(
                    mediaId = selected.mediaId,
                    mediaType = selected.mediaType,
                ),
            )
            finishSession(sessionId)
        }
    }

    fun receivePlatformError(sessionId: Long, error: VoiceSearchPlatformError) {
        if (!isCurrent(sessionId)) return
        val message = when (error) {
            VoiceSearchPlatformError.PermissionDenied ->
                "Microphone access is off. Allow it in app permissions to use Voice search."
            VoiceSearchPlatformError.OnDeviceUnavailable ->
                "On-device speech recognition isn't available on this device. No online fallback was used."
            VoiceSearchPlatformError.LanguageUnavailable ->
                "The offline speech language pack isn't available. Install it in device language settings."
            VoiceSearchPlatformError.NoSpeech ->
                "No title was heard. Press and hold Search to try again."
            VoiceSearchPlatformError.RecognizerBusy ->
                "Offline speech recognition is busy. Try again in a moment."
            VoiceSearchPlatformError.Interrupted ->
                "Voice search was interrupted. Press and hold Search to try again."
            VoiceSearchPlatformError.Unknown ->
                "Offline speech recognition is unavailable. No online fallback was used."
        }
        _audioLevel.value = 0f
        _uiState.value = VoiceSearchUiState(
            phase = if (error == VoiceSearchPlatformError.OnDeviceUnavailable ||
                error == VoiceSearchPlatformError.LanguageUnavailable
            ) VoiceSearchPhase.Unavailable else VoiceSearchPhase.Error,
            statusMessage = message,
        )
        finishSession(sessionId, preserveUiState = true)
    }

    fun receivePlatformError(sessionId: Long, message: String) {
        if (!isCurrent(sessionId)) return
        val normalized = message.lowercase()
        val error = when {
            "microphone" in normalized -> VoiceSearchPlatformError.PermissionDenied
            "speech recognition" in normalized && "language" in normalized ->
                VoiceSearchPlatformError.LanguageUnavailable
            "language pack" in normalized || "locale" in normalized ->
                VoiceSearchPlatformError.LanguageUnavailable
            "no title" in normalized || "no speech" in normalized ->
                VoiceSearchPlatformError.NoSpeech
            "interrupt" in normalized -> VoiceSearchPlatformError.Interrupted
            "busy" in normalized -> VoiceSearchPlatformError.RecognizerBusy
            "not available" in normalized || "unavailable" in normalized ->
                VoiceSearchPlatformError.OnDeviceUnavailable
            else -> VoiceSearchPlatformError.Unknown
        }
        receivePlatformError(sessionId, error)
    }

    // Compatibility entry points for the existing Swift bridge. These are session-bound;
    // the iOS adapter is migrated to explicit tokens in the native lifecycle task.
    fun receivePlatformLevel(level: Float) {
        val sessionId = sessions.currentSessionId ?: return
        receivePlatformListening(sessionId)
        receivePlatformLevel(sessionId, level)
    }

    fun receivePlatformTranscript(spokenTitle: String) {
        val sessionId = sessions.currentSessionId ?: return
        receivePlatformTranscript(sessionId, spokenTitle)
    }

    fun receivePlatformError(message: String) {
        val sessionId = sessions.currentSessionId ?: return
        val normalized = message.lowercase()
        val error = when {
            "microphone" in normalized -> VoiceSearchPlatformError.PermissionDenied
            "speech recognition" in normalized && "language" in normalized -> VoiceSearchPlatformError.LanguageUnavailable
            "language pack" in normalized || "locale" in normalized -> VoiceSearchPlatformError.LanguageUnavailable
            "no title" in normalized || "no speech" in normalized -> VoiceSearchPlatformError.NoSpeech
            "interrupt" in normalized -> VoiceSearchPlatformError.Interrupted
            "busy" in normalized -> VoiceSearchPlatformError.RecognizerBusy
            "not available" in normalized || "unavailable" in normalized -> VoiceSearchPlatformError.OnDeviceUnavailable
            else -> VoiceSearchPlatformError.Unknown
        }
        receivePlatformError(sessionId, error)
    }

    fun receivePlatformEnded(sessionId: Long) {
        if (!isCurrent(sessionId)) return
        val phase = _uiState.value.phase
        if (phase == VoiceSearchPhase.Listening ||
            phase == VoiceSearchPhase.RequestingPermission ||
            phase == VoiceSearchPhase.PreparingOnDeviceRecognizer
        ) {
            _uiState.value = VoiceSearchUiState()
            finishSession(sessionId)
        }
    }

    private fun isCurrent(sessionId: Long): Boolean =
        sessions.isCurrent(sessionId, ProfileRepository.activeProfileId)

    private fun finishSession(sessionId: Long, preserveUiState: Boolean = false) {
        if (!sessions.end(sessionId)) return
        _audioLevel.value = 0f
        PlatformVoiceSearch.setVoiceSurfaceVisible(sessionId, false)
        if (!preserveUiState && _uiState.value.phase != VoiceSearchPhase.ShowingChoices) {
            _uiState.value = VoiceSearchUiState()
        }
    }
}
