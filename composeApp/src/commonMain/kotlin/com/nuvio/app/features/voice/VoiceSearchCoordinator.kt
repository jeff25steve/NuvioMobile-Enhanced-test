package com.nuvio.app.features.voice

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.settings.VoiceSearchSettingsRepository
import com.nuvio.app.features.settings.VoiceSearchSettingsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

internal data class VoiceSearchTranscriptAlternative(
    val text: String,
    val confidence: Float? = null,
)

internal data class VoiceSearchTranscriptQuality(
    val alternatives: List<VoiceSearchTranscriptAlternative>,
)

internal fun rankVoiceSearchTranscriptQuality(
    alternatives: List<VoiceSearchTranscriptAlternative>,
): List<VoiceSearchTranscriptAlternative> {
    val unique = linkedMapOf<String, Pair<Int, VoiceSearchTranscriptAlternative>>()
    alternatives.forEachIndexed { index, alternative ->
        val sanitized = alternative.copy(
            text = alternative.text.trim().take(160),
            confidence = alternative.confidence?.takeIf { score -> score in 0f..1f },
        )
        if (sanitized.text.isBlank()) return@forEachIndexed

        val key = LocalTitleMatcher.normalize(sanitized.text)
        val existing = unique[key]
        if (existing == null) {
            unique[key] = index to sanitized
        } else {
            // Keep the recognizer's first display wording but retain the strongest confidence
            // observed for that same normalized hypothesis.
            val strongestConfidence = listOfNotNull(
                existing.second.confidence,
                sanitized.confidence,
            ).maxOrNull()
            unique[key] = existing.first to existing.second.copy(confidence = strongestConfidence)
        }
    }

    return unique.values.asSequence()
        .sortedWith(
            compareByDescending<Pair<Int, VoiceSearchTranscriptAlternative>> {
                it.second.confidence ?: -1f
            }.thenBy { it.first },
        )
        .take(5)
        .map { it.second }
        .toList()
}

internal fun rankVoiceSearchTranscriptAlternatives(
    alternatives: List<VoiceSearchTranscriptAlternative>,
): List<String> = rankVoiceSearchTranscriptQuality(alternatives).map { it.text }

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
    LanguageDownloadScheduled,
    NoSpeech,
    RecognizerBusy,
    Interrupted,
    Unknown,
}

enum class VoiceSearchStatusMessage {
    NoMediaTypes,
    NoConnectedMatch,
    NoLocalMatch,
    LocalCatalogueReadFailed,
    NoCloseMatch,
    PermissionDenied,
    OnDeviceUnavailable,
    LanguageUnavailable,
    LanguageDownloadScheduled,
    NoSpeech,
    RecognizerBusy,
    Interrupted,
    Unknown,
}

enum class VoiceSearchStartBlockReason {
    Disabled,
    NoMediaTypes,
}

internal fun voiceSearchAcceptsAudioLevel(phase: VoiceSearchPhase): Boolean =
    phase == VoiceSearchPhase.Listening

internal fun voiceSearchAcceptsPartialTranscript(phase: VoiceSearchPhase): Boolean =
    phase == VoiceSearchPhase.Listening

internal fun voiceSearchAcceptsPlatformPreparing(phase: VoiceSearchPhase): Boolean =
    phase == VoiceSearchPhase.RequestingPermission ||
        phase == VoiceSearchPhase.PreparingOnDeviceRecognizer

internal fun voiceSearchAcceptsPlatformListening(phase: VoiceSearchPhase): Boolean =
    phase == VoiceSearchPhase.RequestingPermission ||
        phase == VoiceSearchPhase.PreparingOnDeviceRecognizer

internal fun voiceSearchAcceptsFinalTranscript(
    phase: VoiceSearchPhase,
    startedBeforeReady: Boolean = false,
): Boolean =
    phase == VoiceSearchPhase.Listening ||
        (startedBeforeReady && phase == VoiceSearchPhase.PreparingOnDeviceRecognizer)

internal fun voiceSearchAcceptsPlatformError(phase: VoiceSearchPhase): Boolean =
    phase == VoiceSearchPhase.RequestingPermission ||
        phase == VoiceSearchPhase.PreparingOnDeviceRecognizer ||
        phase == VoiceSearchPhase.Listening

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
    val artworkUrl: String? = null,
    val alternateTitles: List<String> = emptyList(),
    val sourceIdentity: String = "",
    val preferredMetaProviderKey: String? = null,
    val releaseYear: Int? = null,
    val imdbRating: String? = null,
    val logoUrl: String? = null,
    val artworkFallbackUrls: List<String> = emptyList(),
) {
    val identity: String
        get() = "${mediaType.lowercase()}:${sourceIdentity.ifBlank { sourceLabel.trim().lowercase() }}:$mediaId"
    val normalizedTitleVariants: List<String> = (
        sequenceOf(title) + alternateTitles.asSequence().take(8)
    )
        .map { LocalTitleMatcher.normalizeForSearch(it.take(160)) }
        .filter(String::isNotBlank)
        .distinct()
        .toList()
    /** Tokenize immutable display/alternate titles once instead of once per provider query. */
    val normalizedTitleVariantWords: List<List<String>> =
        normalizedTitleVariants.map(LocalTitleMatcher::orderedWords)
}

data class VoiceSearchUiState(
    val phase: VoiceSearchPhase = VoiceSearchPhase.Idle,
    val statusMessage: VoiceSearchStatusMessage? = null,
    val choices: List<VoiceSearchCandidate> = emptyList(),
    val transcript: String = "",
    val isSearchingLocalCatalogue: Boolean = false,
    val isSearchingConnectedSources: Boolean = false,
) {
    val isListening: Boolean get() = phase == VoiceSearchPhase.Listening

    /** Keep the glass surface transformed through processing and the chooser. */
    val isSurfaceActive: Boolean
        get() = phase !in setOf(VoiceSearchPhase.Idle, VoiceSearchPhase.Unavailable, VoiceSearchPhase.Error)

    /** Keep navigation owned by Voice Search until the user cancels or chooses a result. */
    val blocksNavigation: Boolean
        get() = phase in setOf(
            VoiceSearchPhase.RequestingPermission,
            VoiceSearchPhase.PreparingOnDeviceRecognizer,
            VoiceSearchPhase.Listening,
            VoiceSearchPhase.ProcessingFinalResult,
            VoiceSearchPhase.SearchingLocal,
            VoiceSearchPhase.SearchingConnectedSources,
            VoiceSearchPhase.ShowingChoices,
            VoiceSearchPhase.OpeningDetail,
        )
}

/** Keep every platform error on the existing nonblocking retry/status surface. */
internal fun voiceSearchPlatformErrorState(error: VoiceSearchPlatformError): VoiceSearchUiState {
    val message = when (error) {
        VoiceSearchPlatformError.PermissionDenied -> VoiceSearchStatusMessage.PermissionDenied
        VoiceSearchPlatformError.OnDeviceUnavailable -> VoiceSearchStatusMessage.OnDeviceUnavailable
        VoiceSearchPlatformError.LanguageUnavailable -> VoiceSearchStatusMessage.LanguageUnavailable
        VoiceSearchPlatformError.LanguageDownloadScheduled -> VoiceSearchStatusMessage.LanguageDownloadScheduled
        VoiceSearchPlatformError.NoSpeech -> VoiceSearchStatusMessage.NoSpeech
        VoiceSearchPlatformError.RecognizerBusy -> VoiceSearchStatusMessage.RecognizerBusy
        VoiceSearchPlatformError.Interrupted -> VoiceSearchStatusMessage.Interrupted
        VoiceSearchPlatformError.Unknown -> VoiceSearchStatusMessage.Unknown
    }
    return VoiceSearchUiState(
        phase = if (error == VoiceSearchPlatformError.OnDeviceUnavailable ||
            error == VoiceSearchPlatformError.LanguageUnavailable
        ) VoiceSearchPhase.Unavailable else VoiceSearchPhase.Error,
        statusMessage = message,
    )
}

data class VoiceSearchNavigationTarget(
    val mediaId: String,
    val mediaType: String,
    val preferredMetaProviderKey: String? = null,
    val title: String? = null,
    val artworkUrl: String? = null,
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

internal fun <T> reuseVoiceSearchWarmup(
    existing: Deferred<T>?,
    create: () -> Deferred<T>,
): Deferred<T> = existing?.takeUnless { it.isCancelled } ?: create()

internal fun startPlatformVoiceSearchImmediately(
    sessionId: Long,
    cachedContextualPhrases: List<String>,
    startPlatform: (Long, List<String>) -> Unit,
) {
    startPlatform(sessionId, cachedContextualPhrases)
}


object VoiceSearchCoordinator {
    // Platform callbacks, UI actions and session ownership are serialized on the main dispatcher.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessions = VoiceSearchSessionTracker()
    private val _uiState = MutableStateFlow(VoiceSearchUiState())
    val uiState: StateFlow<VoiceSearchUiState> = _uiState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    // Navigation carries canonical media identity plus an optional non-secret provider pin.
    private val resultChannel = Channel<VoiceSearchNavigationTarget>(Channel.BUFFERED)
    val results: Flow<VoiceSearchNavigationTarget> = resultChannel.receiveAsFlow()

    private var searchJob: Job? = null
    private var indexWarmupJob: Deferred<List<LocalTitleCandidate>>? = null
    private var indexWarmupOwner: VoiceSearchHintOwner? = null
    private var sessionSettingsOwner: ProfileSettingsOwner? = null
    private var sessionAssociation: CachedProfileAssociation? = null
    private var sessionProfileRevision: Long = -1L
    private var contextualPhraseWarmupJob: Job? = null
    private val contextualHints = VoiceSearchContextualHintCache()

    fun start() {
        VoiceSearchSettingsRepository.ensureLoaded()
        val settings = VoiceSearchSettingsRepository.state.value
        when (voiceSearchStartBlockReason(settings)) {
            VoiceSearchStartBlockReason.Disabled -> return
            VoiceSearchStartBlockReason.NoMediaTypes -> {
                _uiState.value = VoiceSearchUiState(
                    phase = VoiceSearchPhase.Error,
                    statusMessage = VoiceSearchStatusMessage.NoMediaTypes,
                )
                return
            }
            null -> Unit
        }

        val profileId = ProfileRepository.activeProfileId
        // A background account/profile update can retire an active session even
        // when the numeric index stays unchanged.
        sessions.currentSessionId?.let { if (!isCurrent(it)) cancel() }
        val profileChanged = sessions.invalidateForProfile(profileId)
        if (profileChanged) {
            searchJob?.cancel()
            searchJob = null
            indexWarmupJob?.cancel()
            indexWarmupJob = null
            indexWarmupOwner = null
            contextualPhraseWarmupJob?.cancel()
            contextualPhraseWarmupJob = null
            contextualHints.clear()
            _audioLevel.value = 0f
            _uiState.value = VoiceSearchUiState()
        }
        if (sessions.currentSessionId != null) return

        val settingsOwner = ProfileRepository.captureProfileSettingsOwner(profileId)
        val association = settingsOwner?.let(ProfileRepository::captureCachedProfileAssociation)
        sessionSettingsOwner = settingsOwner
        sessionAssociation = association
        sessionProfileRevision = settingsOwner?.revision ?: ProfileRepository.profileSettingsRevocations.value
        val sessionId = sessions.begin(profileId)
        val hintOwner = if (settingsOwner != null && association != null) {
            VoiceSearchHintOwner(settingsOwner, association)
        } else null
        if (hintOwner == null) contextualHints.clear()
        if (hintOwner == null || indexWarmupOwner != hintOwner) {
            indexWarmupJob?.cancel()
            indexWarmupJob = null
            contextualPhraseWarmupJob?.cancel()
            contextualPhraseWarmupJob = null
        }
        // Recognition may start before profile settings are ready, but do not
        // read persisted titles or let a later owner adopt that unowned result.
        val warmup = if (hintOwner == null) null else reuseVoiceSearchWarmup(indexWarmupJob) {
            scope.async(Dispatchers.Default) {
                val started = TimeSource.Monotonic.markNow()
                val candidates = LocalVoiceTitleIndex.readCandidates()
                InAppLogger.info(
                    "VoiceSearch/Timing",
                    "localIndexWarmupMs=${started.elapsedNow().inWholeMilliseconds} candidates=${candidates.size}",
                )
                candidates
            }
        }
        indexWarmupJob = warmup
        indexWarmupOwner = hintOwner
        _audioLevel.value = 0f
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.RequestingPermission)
        PlatformVoiceSearch.setVoiceSurfaceVisible(sessionId, true)

        // Never put disk reads, JSON decoding or phrase generation in front of microphone startup.
        // Reuse only an already-computed in-memory snapshot; a cold first session starts with no
        // hints and the newly warmed phrases are cached for the next session.
        // A numeric slot can be reused by an account or reloaded with a new
        // settings selection. Only an exact ready lease may supply old hints.
        val immediatePhrases = hintOwner?.let { owner ->
            ProfileRepository.runIfCurrentCachedProfileAssociation(owner.settingsOwner, owner.association) {
                contextualHints.read(owner)
            }
        }.orEmpty()
        startPlatformVoiceSearchImmediately(sessionId, immediatePhrases) { id, phrases ->
            if (allowCurrentSessionWork(id)) PlatformVoiceSearch.start(sessionId = id, contextualPhrases = phrases)
        }

        if (hintOwner != null && warmup != null && contextualPhraseWarmupJob?.isActive != true &&
            !contextualHints.isCachedFor(hintOwner)
        ) {
            contextualPhraseWarmupJob = scope.launch {
                val candidates = try {
                    warmup.await()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return@launch
                }
                if (ProfileRepository.runIfCurrentCachedProfileAssociation(hintOwner.settingsOwner, hintOwner.association) { true } != true) return@launch
                val phraseBuildStarted = TimeSource.Monotonic.markNow()
                val phrases = withContext(Dispatchers.Default) {
                    buildVoiceSearchContextualPhrases(candidates)
                }
                InAppLogger.info(
                    "VoiceSearch/Timing",
                    "contextualPhraseBuildMs=${phraseBuildStarted.elapsedNow().inWholeMilliseconds} phrases=${phrases.size}",
                )
                ProfileRepository.runIfCurrentCachedProfileAssociation(hintOwner.settingsOwner, hintOwner.association) {
                    contextualHints.publish(hintOwner, phrases)
                }
            }
        }
    }

    fun cancel() {
        val sessionId = sessions.invalidate()
        sessionSettingsOwner = null
        sessionAssociation = null
        sessionProfileRevision = -1L
        searchJob?.cancel()
        searchJob = null
        indexWarmupJob?.cancel()
        indexWarmupJob = null
        indexWarmupOwner = null
        contextualPhraseWarmupJob?.cancel()
        contextualPhraseWarmupJob = null
        _audioLevel.value = 0f
        _uiState.value = VoiceSearchUiState()
        sessionId?.let {
            PlatformVoiceSearch.stop(it)
            PlatformVoiceSearch.setVoiceSurfaceVisible(it, false)
        }
    }

    fun onProfileChanged() {
        contextualHints.clear()
        // Profile/account cleanup may originate from an IO/Default dispatcher.
        // Serialize coordinator mutation on Main, and do not cancel a newer
        // session that started after this owner was already retired.
        scope.launch {
            val active = sessions.currentSessionId
            if (active != null) {
                if (!isCurrent(active)) cancel()
            } else {
                val warmOwner = indexWarmupOwner
                if (warmOwner == null || ProfileRepository.runIfCurrentCachedProfileAssociation(
                        warmOwner.settingsOwner, warmOwner.association,
                    ) { true } != true
                ) cancel()
            }
        }
    }

    fun receivePlatformPreparing(sessionId: Long) {
        if (!isCurrent(sessionId) ||
            !voiceSearchAcceptsPlatformPreparing(_uiState.value.phase)
        ) return
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.PreparingOnDeviceRecognizer)
    }

    fun receivePlatformListening(sessionId: Long) {
        if (!isCurrent(sessionId) ||
            !voiceSearchAcceptsPlatformListening(_uiState.value.phase)
        ) return
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.Listening)
    }

    fun receivePlatformLevel(sessionId: Long, level: Float) {
        if (allowCurrentSessionWork(sessionId) && voiceSearchAcceptsAudioLevel(_uiState.value.phase)) {
            _audioLevel.value = level.coerceIn(0f, 1f)
        }
    }

    fun receivePlatformPartialTranscript(sessionId: Long, partialTranscript: String) =
        receivePlatformPartialTranscripts(sessionId, listOf(partialTranscript))

    fun receivePlatformPartialTranscripts(
        sessionId: Long,
        partialTranscripts: List<String>,
        confidenceScores: List<Float> = emptyList(),
    ) {
        if (!isCurrent(sessionId) || !voiceSearchAcceptsPartialTranscript(_uiState.value.phase)) return
        val transcript = rankVoiceSearchTranscriptAlternatives(
            partialTranscripts.mapIndexed { index, value ->
                VoiceSearchTranscriptAlternative(value, confidenceScores.getOrNull(index))
            },
        ).firstOrNull().orEmpty()
        if (transcript.isNotEmpty() && transcript != _uiState.value.transcript) {
            _uiState.value = _uiState.value.copy(transcript = transcript)
        }
    }

    fun receivePlatformTranscriptAlternatives(
        sessionId: Long,
        spokenTitles: List<String>,
        confidenceScores: List<Float>,
    ) {
        if (!isCurrent(sessionId)) return
        receivePlatformTranscriptQualities(
            sessionId,
            VoiceSearchTranscriptQuality(
                alternatives = spokenTitles.mapIndexed { index, text ->
                    VoiceSearchTranscriptAlternative(text, confidenceScores.getOrNull(index))
                },
            ),
        )
    }

    internal fun receivePlatformTranscriptQuality(
        sessionId: Long,
        quality: VoiceSearchTranscriptQuality,
        startedBeforeReady: Boolean = false,
    ) = receivePlatformTranscriptQualities(sessionId, quality, startedBeforeReady)

    private fun receivePlatformTranscriptQualities(
        sessionId: Long,
        quality: VoiceSearchTranscriptQuality,
        startedBeforeReady: Boolean = false,
    ) {
        if (!isCurrent(sessionId)) return
        receivePlatformTranscriptHypotheses(sessionId, quality.alternatives, startedBeforeReady)
    }

    fun receivePlatformTranscript(sessionId: Long, spokenTitle: String) =
        receivePlatformTranscripts(sessionId, listOf(spokenTitle))

    fun receivePlatformTranscripts(sessionId: Long, spokenTitles: List<String>) {
        receivePlatformTranscriptHypotheses(
            sessionId,
            spokenTitles.map { VoiceSearchTranscriptAlternative(it) },
        )
    }

    private fun receivePlatformTranscriptHypotheses(
        sessionId: Long,
        spokenHypotheses: List<VoiceSearchTranscriptAlternative>,
        startedBeforeReady: Boolean = false,
    ) {
        if (!isCurrent(sessionId) ||
            !voiceSearchAcceptsFinalTranscript(_uiState.value.phase, startedBeforeReady)
        ) return
        val hypotheses = rankVoiceSearchTranscriptQuality(spokenHypotheses)
        val transcripts = hypotheses.map { it.text }
        val transcriptConfidenceScores = hypotheses.map { it.confidence }
        val transcript = transcripts.firstOrNull().orEmpty()
        _audioLevel.value = 0f
        if (transcript.isBlank()) {
            receivePlatformError(sessionId, VoiceSearchPlatformError.NoSpeech)
            return
        }
        // An utterance begun without an exact ready associated owner cannot
        // access title data or connected providers, even if a profile later
        // becomes ready at the same numeric slot/revision. Offer normal retry.
        if (sessionSettingsOwner == null || sessionAssociation == null) {
            _uiState.value = VoiceSearchUiState(
                phase = VoiceSearchPhase.Error,
                statusMessage = VoiceSearchStatusMessage.LocalCatalogueReadFailed,
                transcript = transcript,
            )
            finishSession(sessionId, preserveUiState = true)
            return
        }

        _uiState.value = VoiceSearchUiState(
            phase = VoiceSearchPhase.ProcessingFinalResult,
            transcript = transcript,
        )
        searchJob?.cancel()
        searchJob = scope.launch {
            val pendingIndexWarmup = indexWarmupJob?.takeUnless { it.isCompleted }
            _uiState.value = VoiceSearchUiState(
                phase = VoiceSearchPhase.SearchingLocal,
                transcript = transcript,
                isSearchingLocalCatalogue = pendingIndexWarmup != null,
            )
            try {
                VoiceSearchSettingsRepository.ensureLoaded()
                val settings = VoiceSearchSettingsRepository.state.value
                if (!allowCurrentSessionWork(sessionId)) return@launch

                // Join the warm-up if the user speaks before it completes. This prevents
                // duplicate disk reads and makes the result path deterministic. A corrupt or
                // unavailable local snapshot must not prevent the independent connected-source
                // fallback from finding the requested title.
                var localIndexReadFailed = false
                val candidates = try {
                    val warmedCandidates = indexWarmupJob?.await()
                    if (!allowCurrentSessionWork(sessionId)) return@launch
                    indexWarmupJob = null
                    warmedCandidates ?: withContext(Dispatchers.Default) {
                        LocalVoiceTitleIndex.readCandidates()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    indexWarmupJob = null
                    localIndexReadFailed = true
                    emptyList()
                }
                if (!allowCurrentSessionWork(sessionId)) return@launch
                val match = withContext(Dispatchers.Default) {
                    LocalTitleMatcher.matchCancellable(
                        spokenTitles = transcripts,
                        transcriptConfidenceScores = transcriptConfidenceScores,
                        candidates = candidates,
                        includeMovies = settings.moviesEnabled,
                        includeTvShows = settings.tvShowsEnabled,
                    )
                }
                if (!allowCurrentSessionWork(sessionId)) return@launch
                when (match) {
                    is LocalTitleMatch.Found -> {
                        val candidate = match.candidate
                        _uiState.value = VoiceSearchUiState(
                            phase = VoiceSearchPhase.OpeningDetail,
                            transcript = transcript,
                        )
                        resultChannel.send(
                            VoiceSearchNavigationTarget(
                                mediaId = candidate.id,
                                mediaType = candidate.type,
                                preferredMetaProviderKey = candidate.preferredMetaProviderKey,
                                title = candidate.title,
                                artworkUrl = voiceSearchHandoffArtworkUrl(
                                    primaryArtworkUrl = candidate.artworkUrl,
                                    fallbackArtworkUrls = candidate.artworkFallbackUrls,
                                    displayedArtworkUrl = null,
                                ),
                            ),
                        )
                        finishSession(sessionId)
                    }
                    is LocalTitleMatch.Ambiguous -> {
                        val localChoices = match.candidates.map { scored ->
                            val candidate = scored.candidate
                            VoiceSearchCandidate(
                                mediaId = candidate.id,
                                mediaType = candidate.type,
                                title = candidate.title,
                                sourceLabel = "On this device",
                                score = scored.score,
                                artworkUrl = candidate.artworkUrl,
                                sourceIdentity = candidate.preferredMetaProviderKey?.let { "addon:$it" } ?: "local",
                                preferredMetaProviderKey = candidate.preferredMetaProviderKey,
                                releaseYear = candidate.releaseYear,
                                imdbRating = candidate.imdbRating,
                                logoUrl = candidate.logoUrl,
                                artworkFallbackUrls = candidate.artworkFallbackUrls,
                            )
                        }
                        _uiState.value = VoiceSearchUiState(
                            phase = VoiceSearchPhase.ShowingChoices,
                            choices = rankVoiceSearchCandidates(
                                sources = listOf(localChoices),
                                preserveReleaseVariants = voiceSearchQueryIncludesYear(transcript),
                            ),
                            transcript = transcript,
                            isSearchingConnectedSources = settings.canUseConnectedSources,
                        )
                        if (settings.canUseConnectedSources) {
                            val connectedChoices = searchConnectedSourcesIfAllowed(
                                sessionId = sessionId,
                                transcriptAlternatives = hypotheses,
                                settings = settings,
                                onCandidates = { candidates -> appendConnectedChoices(candidates) },
                            )
                            if (!allowCurrentSessionWork(sessionId)) return@launch
                            val current = _uiState.value
                            if (current.phase == VoiceSearchPhase.ShowingChoices) {
                                _uiState.value = current.copy(
                                    choices = rankVoiceSearchCandidates(
                                        sources = listOf(current.choices, connectedChoices),
                                        preserveReleaseVariants = voiceSearchQueryIncludesYear(current.transcript),
                                    ),
                                    isSearchingConnectedSources = false,
                                )
                            }
                        }
                    }
                    LocalTitleMatch.NoMatch -> {
                        if (!settings.canUseConnectedSources) {
                            _uiState.value = VoiceSearchUiState(
                                phase = VoiceSearchPhase.Error,
                                statusMessage = if (localIndexReadFailed) {
                                    VoiceSearchStatusMessage.LocalCatalogueReadFailed
                                } else {
                                    VoiceSearchStatusMessage.NoLocalMatch
                                },
                                transcript = transcript,
                            )
                            finishSession(sessionId, preserveUiState = true)
                            return@launch
                        }

                        // Present the chooser immediately. It starts as a clear loading state;
                        // the first provider hit appears without waiting for the slowest source.
                        _uiState.value = VoiceSearchUiState(
                            phase = VoiceSearchPhase.ShowingChoices,
                            transcript = transcript,
                            isSearchingConnectedSources = true,
                        )
                        val connectedChoices = searchConnectedSourcesIfAllowed(
                            sessionId = sessionId,
                            transcriptAlternatives = hypotheses,
                            settings = settings,
                            onCandidates = { candidates -> appendConnectedChoices(candidates) },
                        )
                        if (!allowCurrentSessionWork(sessionId)) return@launch
                        val current = _uiState.value
                        val finalChoices = rankVoiceSearchCandidates(
                            sources = listOf(current.choices, connectedChoices),
                            preserveReleaseVariants = voiceSearchQueryIncludesYear(current.transcript),
                        )
                        if (finalChoices.isNotEmpty()) {
                            _uiState.value = current.copy(
                                choices = finalChoices,
                                isSearchingConnectedSources = false,
                            )
                        } else {
                            _uiState.value = VoiceSearchUiState(
                                phase = VoiceSearchPhase.Error,
                                statusMessage = VoiceSearchStatusMessage.NoConnectedMatch,
                                transcript = transcript,
                            )
                            finishSession(sessionId, preserveUiState = true)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (isCurrent(sessionId)) {
                    _uiState.value = VoiceSearchUiState(
                        phase = VoiceSearchPhase.Error,
                        statusMessage = VoiceSearchStatusMessage.LocalCatalogueReadFailed,
                        transcript = transcript,
                    )
                    finishSession(sessionId, preserveUiState = true)
                }
            }
        }
    }

    private fun appendConnectedChoices(candidates: List<VoiceSearchCandidate>) {
        if (candidates.isEmpty()) return
        val current = _uiState.value
        if (current.phase != VoiceSearchPhase.ShowingChoices) return
        _uiState.value = current.copy(
            choices = rankVoiceSearchCandidates(
                sources = listOf(current.choices, candidates),
                preserveReleaseVariants = voiceSearchQueryIncludesYear(current.transcript),
            ),
        )
    }

    private suspend fun searchConnectedSourcesIfAllowed(
        sessionId: Long,
        transcriptAlternatives: List<VoiceSearchTranscriptAlternative>,
        settings: VoiceSearchSettingsState,
        onCandidates: suspend (List<VoiceSearchCandidate>) -> Unit,
    ): List<VoiceSearchCandidate> {
        if (!settings.canUseConnectedSources || !allowCurrentSessionWork(sessionId)) return emptyList()
        val connectedSearchStarted = TimeSource.Monotonic.markNow()
        var firstConnectedResultLogged = false
        val candidates = withContext(Dispatchers.Default) {
            ConnectedVoiceSearchFallback.search(
                transcriptAlternatives = transcriptAlternatives,
                includeMovies = settings.moviesEnabled,
                includeTvShows = settings.tvShowsEnabled,
                onCandidates = { incoming ->
                    withContext(Dispatchers.Main.immediate) {
                        if (allowCurrentSessionWork(sessionId) &&
                            _uiState.value.phase == VoiceSearchPhase.ShowingChoices
                        ) {
                            if (!firstConnectedResultLogged && incoming.isNotEmpty()) {
                                firstConnectedResultLogged = true
                                InAppLogger.info(
                                    "VoiceSearch/Timing",
                                    "timeToFirstConnectedResultMs=${connectedSearchStarted.elapsedNow().inWholeMilliseconds} candidates=${incoming.size}",
                                )
                            }
                            onCandidates(incoming)
                        }
                    }
                },
            )
        }
        InAppLogger.info(
            "VoiceSearch/Timing",
            "connectedSearchTotalMs=${connectedSearchStarted.elapsedNow().inWholeMilliseconds} candidates=${candidates.size}",
        )
        return candidates.takeIf { allowCurrentSessionWork(sessionId) }.orEmpty()
    }

    fun selectCandidate(candidate: VoiceSearchCandidate) {
        val sessionId = sessions.currentSessionId ?: return
        if (!allowCurrentSessionWork(sessionId) || _uiState.value.phase != VoiceSearchPhase.ShowingChoices) return
        val selectedFromState = _uiState.value.choices.firstOrNull { it.identity == candidate.identity } ?: return
        val selected = selectedFromState.copy(
            artworkUrl = voiceSearchHandoffArtworkUrl(
                primaryArtworkUrl = selectedFromState.artworkUrl,
                fallbackArtworkUrls = selectedFromState.artworkFallbackUrls,
                displayedArtworkUrl = candidate.artworkUrl,
            ),
        )
        searchJob?.cancel()
        searchJob = null
        _uiState.value = VoiceSearchUiState(phase = VoiceSearchPhase.OpeningDetail)
        scope.launch {
            if (!allowCurrentSessionWork(sessionId) || _uiState.value.phase != VoiceSearchPhase.OpeningDetail) {
                return@launch
            }
            resultChannel.send(
                VoiceSearchNavigationTarget(
                    mediaId = selected.mediaId,
                    mediaType = selected.mediaType,
                    preferredMetaProviderKey = selected.preferredMetaProviderKey,
                    title = selected.title,
                    artworkUrl = selected.artworkUrl,
                ),
            )
            if (isCurrent(sessionId)) finishSession(sessionId)
        }
    }

    fun receivePlatformError(sessionId: Long, error: VoiceSearchPlatformError) {
        if (!isCurrent(sessionId) ||
            !voiceSearchAcceptsPlatformError(_uiState.value.phase)
        ) return
        _audioLevel.value = 0f
        _uiState.value = voiceSearchPlatformErrorState(error)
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

    /** Main-dispatcher gate for delayed recognition and result work. */
    internal fun allowCurrentSessionWork(sessionId: Long): Boolean {
        if (isCurrent(sessionId)) return true
        if (sessions.currentSessionId == sessionId) cancel()
        return false
    }

    private fun isCurrent(sessionId: Long): Boolean {
        if (!sessions.isCurrent(sessionId, ProfileRepository.activeProfileId)) return false
        val owner = sessionSettingsOwner
        return if (owner == null) {
            sessionProfileRevision == ProfileRepository.profileSettingsRevocations.value
        } else {
            ProfileRepository.runIfCurrentCachedProfileAssociation(owner, sessionAssociation) { true } == true
        }
    }

    private fun finishSession(sessionId: Long, preserveUiState: Boolean = false) {
        if (!sessions.end(sessionId)) return
        // Let a profile-local index warm-up finish after normal session completion. Explicit
        // cancellation and profile changes still cancel it; the next session reuses a live result.
        _audioLevel.value = 0f
        PlatformVoiceSearch.setVoiceSurfaceVisible(sessionId, false)
        if (!preserveUiState && _uiState.value.phase != VoiceSearchPhase.ShowingChoices) {
            _uiState.value = VoiceSearchUiState()
        }
    }
}
