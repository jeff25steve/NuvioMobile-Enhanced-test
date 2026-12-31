package com.nuvio.app.core.startup

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.STARTUP_DIAGNOSTIC_LOG_TAG
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.downloads.DownloadsPlatformDownloader
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource

private const val LogTag = STARTUP_DIAGNOSTIC_LOG_TAG
private const val SlowPreloadWarningMs = 6_000L

/** Stable operation labels for Perfetto attribution of post-ready background work. */
internal val POST_FRAME_WARMUP_TRACE_LABELS = listOf(
    "downloadsTransferStore",
    "downloadsRepository",
    "liveTv",
    "playerSettings",
    "p2pSettings",
    "servers",
    "metaScreen",
    "library",
)

/**
 * Adds an attributable system trace span and a low-cardinality duration log without changing
 * the operation's dispatcher, scheduling, result, cancellation or failure semantics.
 */
internal suspend inline fun <T> tracePostFrameWarmup(
    name: String,
    crossinline beginTrace: (String) -> Int? = ::beginPlatformAsyncTraceSection,
    crossinline endTrace: (String, Int) -> Unit = ::endPlatformAsyncTraceSection,
    crossinline operation: suspend () -> T,
): T {
    val sectionName = "Nuvio.Warmup.$name"
    val started = TimeSource.Monotonic.markNow()
    // Async trace events are safe across coroutine suspension and dispatcher changes.
    // A trace API failure must never block warmup work or replace its result.
    val traceCookie = runCatching { beginTrace(sectionName) }.getOrNull()
    try {
        return operation()
    } finally {
        if (traceCookie != null) {
            runCatching { endTrace(sectionName, traceCookie) }
        }
        runCatching {
            InAppLogger.info(
                LogTag,
                "warmup $name finished in ${started.elapsedNow().inWholeMilliseconds}ms",
            )
        }
    }
}

/**
 * Overlaps independent local reads with an ordered sequence of startup reads.
 * All work stays on the supplied dispatcher and shares one cancellation scope.
 */
internal suspend fun runStartupPreloadWork(
    dispatcher: CoroutineDispatcher,
    sequential: suspend () -> Unit,
    independent: List<suspend () -> Unit>,
) = coroutineScope {
    val independentReads = independent.map { read ->
        async(dispatcher) { read() }
    }
    withContext(dispatcher) {
        yield()
        sequential()
    }
    independentReads.awaitAll()
    Unit
}

internal suspend fun runDownloadsWarmup(
    dispatcher: CoroutineDispatcher,
    preloadTransferStore: suspend () -> Unit,
    ensureRepositoryLoaded: suspend () -> Unit,
) = withContext(dispatcher) {
    preloadTransferStore()
    ensureRepositoryLoaded()
}

/** Coordinates work required before Compose appears with work that may wait for its first frame. */
internal class StartupPhaseCoordinator(
    private val scope: CoroutineScope,
    private val criticalPhase: suspend () -> Unit,
    private val postFramePhase: suspend () -> Unit,
) {
    private var criticalJob: Deferred<Unit>? = null
    private var postFrameStarted = false

    val isCriticalReady: Boolean
        get() = criticalJob?.isCompleted == true

    suspend fun awaitCriticalReady() {
        val active = criticalJob ?: scope.async { criticalPhase() }.also { criticalJob = it }
        active.await()
    }

    fun startPostFrameWarmup() {
        if (postFrameStarted) return
        postFrameStarted = true
        scope.launch {
            awaitCriticalReady()
            postFramePhase()
        }
    }
}

object StartupPreloader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var profileCachePreloaded = false
    private val phases = StartupPhaseCoordinator(scope, ::preloadCriticalPhase, ::preloadPostFramePhase)

    val hasPreloadedProfileCache: Boolean
        get() = profileCachePreloaded
    val isCriticalReady: Boolean
        get() = phases.isCriticalReady

    suspend fun awaitCriticalReady() {
        if (withTimeoutOrNull(SlowPreloadWarningMs) { phases.awaitCriticalReady() } == null) {
            InAppLogger.warn(LogTag, "critical preload slower than ${SlowPreloadWarningMs}ms, still waiting")
            phases.awaitCriticalReady()
        }
    }

    fun startPostFrameWarmup() {
        phases.startPostFrameWarmup()
    }

    private suspend fun preloadCriticalPhase() {
        val started = TimeSource.Monotonic.markNow()
        coroutineScope {
            val downloadsPlatform = async(Dispatchers.IO) {
                step("downloadsPlatform") { DownloadsPlatformDownloader.prepareForStartup() }
            }
            profileCachePreloaded = step("profiles") { ProfileRepository.loadCachedProfiles() }
            runStartupPreloadWork(
                dispatcher = Dispatchers.IO,
                sequential = {
                    // Both repositories initialize the shared tracking-provider registry.
                    step("watched") { WatchedRepository.ensureLoaded() }
                    step("watchProgress") { WatchProgressRepository.ensureLoaded() }
                },
                independent = listOf(
                    { step("continueWatching") { ContinueWatchingPreferencesRepository.ensureLoaded() } },
                    { step("homeSnapshot") { HomeRepository.preloadSnapshot() } },
                ),
            )
            downloadsPlatform.await()
        }
        InAppLogger.info(LogTag, "critical preload completed in ${started.elapsedNow().inWholeMilliseconds}ms")
    }

    private suspend fun preloadPostFramePhase() {
        val started = TimeSource.Monotonic.markNow()
        coroutineScope {
            val downloadsWarmup = async {
                runDownloadsWarmup(
                    dispatcher = Dispatchers.IO,
                    preloadTransferStore = {
                        tracePostFrameWarmup("downloadsTransferStore") {
                            step("downloadsTransferStore") { DownloadsPlatformDownloader.preloadTransferStore() }
                        }
                    },
                    ensureRepositoryLoaded = {
                        tracePostFrameWarmup("downloadsRepository") {
                            step("downloadsRepository") { DownloadsRepository.ensureLoaded() }
                        }
                    },
                )
            }
            runStartupPreloadWork(
                dispatcher = Dispatchers.IO,
                sequential = {},
                independent = listOf(
                    { tracePostFrameWarmup("liveTv") { step("liveTv") { LiveTvRepository.preloadLocalSettings() } } },
                    { tracePostFrameWarmup("playerSettings") { step("playerSettings") { PlayerSettingsRepository.ensureLoaded() } } },
                    { tracePostFrameWarmup("p2pSettings") { step("p2pSettings") { P2pSettingsRepository.ensureLoaded() } } },
                    { tracePostFrameWarmup("servers") { step("servers") { ServerRepository.ensureLoaded() } } },
                    { tracePostFrameWarmup("metaScreen") { step("metaScreen") { MetaScreenSettingsRepository.ensureLoaded() } } },
                    { tracePostFrameWarmup("library") { step("library") { LibraryRepository.ensureLoaded() } } },
                ),
            )
            downloadsWarmup.await()
        }
        InAppLogger.info(LogTag, "post-frame warmup completed in ${started.elapsedNow().inWholeMilliseconds}ms")
    }

    private inline fun <T> step(name: String, block: () -> T): Boolean =
        try {
            block()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            InAppLogger.warn(LogTag, "$name failed: ${InAppLogger.throwableSummary(error)}")
            false
        }
}

internal fun shouldLoadProfileCacheFromAppGate(startupPreloadCompleted: Boolean): Boolean =
    !startupPreloadCompleted
