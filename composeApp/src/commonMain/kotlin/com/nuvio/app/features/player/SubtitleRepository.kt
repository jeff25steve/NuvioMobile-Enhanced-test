package com.nuvio.app.features.player

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_no_subtitles_found
import org.jetbrains.compose.resources.getString

object SubtitleRepository {
    private val coordinator = SubtitleFetchCoordinator(CoroutineScope(SupervisorJob() + Dispatchers.Default))

    val addonSubtitles = coordinator.addonSubtitles
    val isLoading = coordinator.isLoading
    internal val loadingProgress = coordinator.loadingProgress
    val error = coordinator.error

    fun fetchAddonSubtitles(type: String, videoId: String, extras: SubtitleRequestExtras? = null) =
        coordinator.fetchAddonSubtitles(type, videoId, extras)

    fun fetchAddonSubtitlesWithHashComputation(
        type: String,
        videoId: String,
        extras: SubtitleRequestExtras?,
        sourceUrl: String,
        sourceHeaders: Map<String, String>,
        prepareExtrasUpdate: () -> suspend (SubtitleRequestExtras, () -> Boolean) -> Unit,
    ) = coordinator.fetchAddonSubtitlesWithHashComputation(
        type, videoId, extras, sourceUrl, sourceHeaders, prepareExtrasUpdate = prepareExtrasUpdate,
    )

    /** A caller-owned external launch, detached from the in-app result stream. */
    internal suspend fun <T> loadForExternalPlayer(work: suspend () -> T): T? =
        coordinator.loadForExternalPlayer(work)

    fun clear() = coordinator.clear()
}

internal class SubtitleFetchCoordinator(
    private val scope: CoroutineScope,
    private val requestsFor: (String, String, SubtitleRequestExtras?) -> List<SubtitleAddonRequest> = ::addonSubtitleRequests,
    private val load: suspend (List<SubtitleAddonRequest>, (SubtitleAddonRequest, List<AddonSubtitle>) -> Unit) -> List<AddonSubtitle> =
        ::loadAddonSubtitles,
    private val hashFor: suspend (String, Map<String, String>) -> Pair<String, Long>? = ::computeVideoHash,
    private val noSubtitlesMessage: suspend () -> String = { getString(Res.string.compose_player_no_subtitles_found) },
) {
    private val _addonSubtitles = MutableStateFlow<List<AddonSubtitle>>(emptyList())
    val addonSubtitles: StateFlow<List<AddonSubtitle>> = _addonSubtitles.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _loadingProgress = MutableStateFlow<SubtitleLoadingProgress?>(null)
    internal val loadingProgress: StateFlow<SubtitleLoadingProgress?> = _loadingProgress.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val requestLock = SynchronizedObject()
    private var activeFetchJob: Job? = null
    private var currentRequest: Any? = null
    private val externalLoads = mutableMapOf<Any, Job>()

    /** Keep independent launch children cancellable by the existing repository clear. */
    suspend fun <T> loadForExternalPlayer(work: suspend () -> T): T? = supervisorScope {
        val token = Any()
        val child = async(start = CoroutineStart.LAZY) {
            if (!synchronized(requestLock) { token in externalLoads }) return@async null
            currentCoroutineContext().ensureActive()
            work()
        }
        synchronized(requestLock) { externalLoads[token] = child }
        try {
            val result = child.await()
            synchronized(requestLock) { result.takeIf { token in externalLoads } }
        } catch (error: CancellationException) {
            // A clear revokes only this registered child. Caller cancellation
            // and genuine provider cancellation must still propagate.
            currentCoroutineContext().ensureActive()
            if (synchronized(requestLock) { token in externalLoads }) throw error
            null
        } finally {
            synchronized(requestLock) { externalLoads.remove(token) }
        }
    }

    fun fetchAddonSubtitles(
        type: String,
        videoId: String,
        extras: SubtitleRequestExtras? = null,
    ) = startFetch { request ->
        executeSubtitleLoad(request, type, videoId, extras)
    }

    /** Compute the hash first, while keeping the result owned by this request. */
    fun fetchAddonSubtitlesWithHashComputation(
        type: String,
        videoId: String,
        extras: SubtitleRequestExtras?,
        sourceUrl: String,
        sourceHeaders: Map<String, String>,
        onExtrasUpdated: (SubtitleRequestExtras) -> Unit = {},
        prepareExtrasUpdate: (() -> suspend (SubtitleRequestExtras, () -> Boolean) -> Unit)? = null,
    ) = startFetch { request ->
        val enrichedExtras = try {
            val publishExtras: suspend (SubtitleRequestExtras, () -> Boolean) -> Unit = try {
                prepareExtrasUpdate?.invoke() ?: { enriched, _ -> onExtrasUpdated(enriched) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Optional cache capture must never prevent subtitle lookup.
                { _, _ -> }
            }
            val hashResult = hashFor(sourceUrl, sourceHeaders)
            currentCoroutineContext().ensureActive()
            if (hashResult != null) {
                val (hash, fileSize) = hashResult
                val updated = (extras ?: SubtitleRequestExtras()).copy(
                    videoHash = hash,
                    videoSize = extras?.videoSize ?: fileSize,
                )
                // The caller also checks playback identity before updating its own state.
                if (isCurrent(request)) {
                    try {
                        publishExtras(updated) { isCurrent(request) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A failed optional state/cache publication must not discard the computed hash.
                    }
                }
                updated
            } else extras
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            extras
        }

        executeSubtitleLoad(request, type, videoId, enrichedExtras)
    }

    private fun startFetch(work: suspend (Any) -> Unit) {
        val request = Any()
        val (previous, next) = synchronized(requestLock) {
            val old = activeFetchJob
            currentRequest = request
            val job = scope.launch(start = CoroutineStart.LAZY) { work(request) }
            activeFetchJob = job
            _loadingProgress.value = null
            _addonSubtitles.value = emptyList()
            _error.value = null
            _isLoading.value = true
            old to job
        }
        // Invalidate ownership before cancellation; late callbacks may still run.
        previous?.cancel()
        next.invokeOnCompletion {
            publish(request) {
                currentRequest = null
                activeFetchJob = null
                _isLoading.value = false
            }
        }
        next.start()
    }

    fun clear() {
        val (previous, launches) = synchronized(requestLock) {
            currentRequest = null
            val job = activeFetchJob
            activeFetchJob = null
            val external = externalLoads.values.toList()
            externalLoads.clear()
            _loadingProgress.value = null
            _addonSubtitles.value = emptyList()
            _isLoading.value = false
            _error.value = null
            job to external
        }
        previous?.cancel()
        launches.forEach { it.cancel() }
    }

    private fun isCurrent(request: Any): Boolean = synchronized(requestLock) {
        currentRequest === request
    }

    /** Check ownership and apply publication under the same lock, including late callbacks. */
    private inline fun publish(request: Any, update: () -> Unit): Boolean = synchronized(requestLock) {
        if (currentRequest !== request) return@synchronized false
        update()
        true
    }

    private suspend fun executeSubtitleLoad(
        request: Any,
        type: String,
        videoId: String,
        extras: SubtitleRequestExtras?,
    ) {
        currentCoroutineContext().ensureActive()
        if (!isCurrent(request)) return
        val requests = requestsFor(type, videoId, extras)
        if (requests.isEmpty()) return

        if (!publish(request) { _loadingProgress.value = SubtitleLoadingProgress(total = requests.size) }) return
        val addonNamesInPriorityOrder = requests.map { it.addonName }.distinct()
        val ordered = load(requests) { loadedRequest, subtitles ->
            publish(request) {
                _addonSubtitles.value = orderAddonSubtitlesByPriority(
                    addonNamesInPriorityOrder, _addonSubtitles.value + subtitles,
                )
                _loadingProgress.value = _loadingProgress.value?.let { progress ->
                    progress.copy(completed = progress.completed + 1, addonName = loadedRequest.addonName)
                }
            }
        }
        val finalSubtitles = orderAddonSubtitlesByPriority(addonNamesInPriorityOrder, ordered)
        if (!publish(request) { _addonSubtitles.value = finalSubtitles }) return

        if (finalSubtitles.isEmpty()) {
            val message = noSubtitlesMessage()
            publish(request) { _error.value = message }
        }
    }
}

internal data class SubtitleLoadingProgress(
    val total: Int,
    val completed: Int = 0,
    val addonName: String? = null,
)
