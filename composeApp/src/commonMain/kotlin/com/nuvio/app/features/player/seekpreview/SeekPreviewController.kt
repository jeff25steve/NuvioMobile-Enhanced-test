package com.nuvio.app.features.player.seekpreview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.isIos
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.time.TimeSource
import kotlin.time.TimeSource.Monotonic.ValueTimeMark

private const val DefaultFrameWidthPx = 320

// Both Android grabbers keep their first Presentation until release. Pick one
// resolution per density tier, independent of slider motion and window resizing.
internal fun seekPreviewDecodeWidthPx(density: Float): Int =
    if (density > 2f) 384 else DefaultFrameWidthPx

private const val MaxCachedFrames = 100
private const val MaxCachedPreviewBytes = 24L * 1024L * 1024L

private const val MinBucketMs = 1_000L
private const val MaxBucketMs = 2_000L
private const val MaxCachedPreviewDistanceMs = MaxBucketMs
private const val BucketsPerTitle = 1_000L

private const val MaxInitialFailures = 3

private const val WarmUpDelayMs = 1_200L
private const val IdleReleaseMs = 30_000L

private const val ThumbnailAskMs = 80L
private const val ThumbnailFallbackMs = 15_000L

private const val WarmAttempts = 3
private const val WarmRetryMs = 11_000L

private const val PrefetchCount = 48
private const val PrefetchMinStepMs = 30_000L
private const val PrefetchDelayMs = 3_000L
private const val PrefetchGapMs = 250L
private const val PrefetchStepTimeoutMs = 20_000L
private const val PrefetchBufferingPollMs = 500L
private const val PrecisionScrubDebounceMs = 160L
private const val PrecisionResumeSettleMs = 750L

private const val LogTag = "Player/SeekPreview"

internal fun canUseSeekPreviewSource(generation: Int, currentGeneration: Int, disposed: Boolean): Boolean =
    generation == currentGeneration && !disposed

internal fun isSeekPreviewSourceCancellationStale(generation: Int, currentGeneration: Int): Boolean =
    generation != currentGeneration

internal fun isSeekPreviewFrameCachedAtExactPosition(
    cachedPositionMs: Long?,
    requestedPositionMs: Long,
): Boolean = cachedPositionMs == requestedPositionMs

internal class SeekPreviewFrame(val positionMs: Long, val bitmap: ImageBitmap)

@Stable
@OptIn(ExperimentalCoroutinesApi::class)
internal class SeekPreviewController(
    private val url: String,
    private val headers: Map<String, String>,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val decodeDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val feedFactory: (
        String, Map<String, String>, (Long, ImageBitmap?, String?) -> Unit,
    ) -> SeekPreviewFeed? = ::openSeekPreviewFeed,
    private val precisionFactory: (String, Map<String, String>) -> SeekPreviewPrecisionSource? =
        ::openSeekPreviewPrecisionSource,
    private val decodeWidthPx: Int = DefaultFrameWidthPx,
) {
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val requests = MutableStateFlow<Long?>(null)

    private val cache = SeekPreviewFrameCache(MaxCachedFrames, MaxCachedPreviewBytes, ImageBitmap::estimatedRgbaBytes)
    private var worker: Job? = null
    private var warmJob: Job? = null
    private var releaseJob: Job? = null
    private var scrubbing = false
    private var consecutiveFailures = 0
    private var hasSucceeded = false

    private val sourceLock = SynchronizedObject()
    @Volatile
    private var source: SeekPreviewFrameSource? = null
    private var sourceOpened = false

    @Volatile
    private var connectionGeneration = 0

    private var feed: SeekPreviewFeed? = null
    private var feedOpened = false
    private var feedFailed = false
    private var feedWanted: Long? = null
    private var feedAskedAt: ValueTimeMark? = null
    private var feedAskJob: Job? = null
    private var feedDurationMs = 0L
    private var feedFallbackJob: Job? = null
    private var feedWarming = false
    private var feedAnchorMs = 0L
    private val feedCache = SeekPreviewFrameCache(MaxCachedFrames, MaxCachedPreviewBytes, ImageBitmap::estimatedRgbaBytes)
    private var feedArrived: CompletableDeferred<Unit>? = null
    private var feedArrivedTargetMs: Long? = null
    private var prefetchJob: Job? = null
    private var prefetchGeneration = 0
    private var speculationAllowed = true
    private var disposed = false

    private var precisionSource: SeekPreviewPrecisionSource? = null
    private var precisionJob: Job? = null
    private var precisionIdleReleaseJob: Job? = null
    private var precisionResumeJob: Job? = null
    private val pendingPrecisionTarget = SeekPreviewPrecisionTargetState()
    private val precisionRequestGate = SeekPreviewPrecisionRequestGate()
    private var precisionUnavailable = false
    private var precisionCacheFrame: SeekPreviewFrame? = null

    @Volatile
    var playbackBuffering = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                cancelPrefetch()
                precisionIdleReleaseJob?.cancel()
                precisionResumeJob?.cancel()
                precisionResumeJob = null
                cancelPrecisionRefinement(keepScrubbingMode = false)
                releasePrecisionSource()
            } else {
                startPrefetch()
                resumePendingPrecisionRefinement()
            }
        }

    fun setSpeculationAllowed(allowed: Boolean) {
        if (speculationAllowed == allowed) return
        speculationAllowed = allowed
        if (!allowed) {
            cancelPrefetch()
            precisionResumeJob?.cancel()
            precisionResumeJob = null
            pendingPrecisionTarget.clear()
            precisionIdleReleaseJob?.cancel()
            cancelPrecisionRefinement(keepScrubbingMode = false)
            releasePrecisionSource()
        } else {
            startPrefetch()
            if (!playbackBuffering) resumePendingPrecisionRefinement()
        }
    }

    var frame by mutableStateOf<SeekPreviewFrame?>(null)
        private set

    var isUnavailable by mutableStateOf(false)
        private set

    fun request(positionMs: Long, durationMs: Long) {
        if (isUnavailable || durationMs <= 0L) return
        if (openFeed() != null) {
            scrubbing = true
            warmJob?.cancel()
            cancelPrefetch()
            feedWarming = false
            feedDurationMs = durationMs
            precisionIdleReleaseJob?.cancel()
            val targetMs = positionMs.coerceIn(0L, durationMs)
            wantFeed(targetMs)
            schedulePrecisionRefinement(targetMs, immediate = false)
            return
        }
        scrubbing = true
        warmJob?.cancel()
        releaseJob?.cancel()
        val bucket = bucketFor(positionMs.coerceIn(0L, durationMs), durationMs)
        val cached = cache.promote(bucket)
        if (cached != null) {
            frame = SeekPreviewFrame(bucket, cached)
        } else {
            frame = nearestCached(bucket)
        }
        requests.value = bucket
        if (worker == null) worker = scope.launch { decodeRequests() }
    }

    fun warmUpFeed(positionMs: Long, durationMs: Long) {
        if (isUnavailable || durationMs <= 0L || scrubbing || playbackBuffering || !speculationAllowed) return
        if (openFeed() != null) warmUp(positionMs, durationMs)
    }

    fun warmUp(positionMs: Long, durationMs: Long) {
        if (isUnavailable || durationMs <= 0L || scrubbing || playbackBuffering || !speculationAllowed) return
        if (openFeed() != null) {
            val target = positionMs.coerceIn(0L, durationMs)
            feedDurationMs = durationMs
            feedAnchorMs = target
            warmJob?.cancel()
            val cached = nearestFeed(target)
            if (isSeekPreviewCacheHitUsable(cached?.positionMs, target, MaxCachedPreviewDistanceMs)) {
                if (cached != null) frame = cached
                if (hasSucceeded) startPrefetch()
                return
            }
            warmJob = scope.launch {
                if (!hasSucceeded) delay(WarmUpDelayMs)
                repeat(WarmAttempts) {
                    if (scrubbing || feed == null || playbackBuffering || !speculationAllowed) return@launch
                    feedWarming = true
                    feed?.want(target, frame?.positionMs)
                    if (hasSucceeded) return@launch
                    delay(WarmRetryMs)
                    if (hasSucceeded) return@launch
                }
            }
            return
        }
        releaseJob?.cancel()
        warmJob?.cancel()
        warmJob = scope.launch {
            delay(WarmUpDelayMs)
            if (scrubbing || isUnavailable) return@launch
            if (playbackBuffering || !speculationAllowed) {
                scheduleRelease()
                return@launch
            }
            val bucket = bucketFor(positionMs.coerceIn(0L, durationMs), durationMs)
            cache[bucket]?.let { frame = SeekPreviewFrame(bucket, it) }
            requests.value = bucket
            if (worker == null) worker = scope.launch { decodeRequests() }
            scheduleRelease()
        }
    }

    fun endScrub() {
        scrubbing = false
        if (feed != null) {
            val finalTargetMs = feedWanted
            finalTargetMs?.let { feedAnchorMs = it }
            feedWanted = null
            feedAskJob?.cancel()
            feedAskJob = null
            cancelPrecisionRefinement(keepScrubbingMode = false)
            if (finalTargetMs != null) {
                schedulePrecisionRefinement(finalTargetMs, immediate = true)
            } else {
                pendingPrecisionTarget.clear()
                precisionResumeJob?.cancel()
                precisionResumeJob = null
            }
            if (hasSucceeded) startPrefetch()
            schedulePrecisionRelease()
            return
        }
        requests.value = null
        scheduleRelease()
    }

    private fun openFeed(): SeekPreviewFeed? {
        if (feedFailed) return null
        if (!feedOpened) {
            feedOpened = true
            feed = feedFactory(url, headers, ::onFeedThumbnail)
            if (feed == null) feedFailed = true
            InAppLogger.info(
                LogTag,
                "native thumbnails=${feed != null} headers=${headers.size} url=${InAppLogger.redactUrl(url)}",
            )
        }
        return feed
    }

    private fun wantFeed(positionMs: Long) {
        // After a rewind a later scene can be closer in absolute time and
        // incorrectly suppress both the preceding keyframe and refinement.
        val previousTarget = feedWanted
        // A precise picture may legally be slightly after its requested target.
        // Forward motion toward that picture should not flash an older frame.
        if ((previousTarget == null || positionMs < previousTarget) &&
            (frame?.positionMs ?: 0L) > positionMs
        ) {
            frame = null
        }
        feedWanted = positionMs
        // Keep the closest decoded keyframe visible while a more precise one is requested.
        // Native thumbnails resolve to the keyframe at-or-before the target, so this fallback
        // can legitimately be more than two seconds away on long-GOP sources.
        val cached = precisionCacheFrame?.takeIf { it.positionMs == positionMs }
            ?: nearestFeed(positionMs, maxDistanceMs = Long.MAX_VALUE)
        if (cached != null && isCloser(cached.positionMs, positionMs)) frame = cached
        if (isSeekPreviewCacheHitUsable(cached?.positionMs, positionMs, MaxCachedPreviewDistanceMs)) {
            // A frame inside the display tolerance is already useful for this bubble.
            feedAskJob?.cancel()
            feedAskJob = null
            return
        }
        if (feedAskJob?.isActive == true) return
        val waitMs = feedAskedAt?.let { ThumbnailAskMs - it.elapsedNow().inWholeMilliseconds } ?: 0L
        if (waitMs <= 0L) {
            askFeed()
        } else {
            feedAskJob = scope.launch {
                delay(waitMs)
                askFeed()
            }
        }
    }

    private fun askFeed() {
        feedAskJob = null
        feedAskedAt = TimeSource.Monotonic.markNow()
        val wanted = feedWanted ?: return
        feed?.want(wanted, frame?.positionMs)
        if (!hasSucceeded && feedFallbackJob == null) {
            feedFallbackJob = scope.launch {
                delay(ThumbnailFallbackMs)
                if (!hasSucceeded) onFeedThumbnail(-1L, null, "no thumbnail after ${ThumbnailFallbackMs}ms")
            }
        }
    }

    private fun onFeedThumbnail(positionMs: Long, bitmap: ImageBitmap?, error: String?) {
        if (disposed || feed == null) return
        // A decoded black keyframe is a successful feed response, not a source failure.
        val blank = bitmap == null && positionMs >= 0L && error == null
        if (bitmap == null && !blank) {
            InAppLogger.info(LogTag, "no native thumbnails: $error")
            feedFailed = true
            feed?.close()
            feed = null
            feedAskJob?.cancel()
            feedAskJob = null
            feedFallbackJob?.cancel()
            warmJob?.cancel()
            cancelPrefetch()
            precisionResumeJob?.cancel()
            precisionResumeJob = null
            pendingPrecisionTarget.clear()
            cancelPrecisionRefinement(keepScrubbingMode = false)
            releasePrecisionSource()
            feedCache.clear()
            precisionCacheFrame = null
            val wanted = feedWanted
            feedWanted = null
            if (scrubbing && wanted != null) {
                request(wanted, feedDurationMs)
            } else if (feedDurationMs > 0L) {
                warmUp(feedAnchorMs, feedDurationMs)
            }
            return
        }
        hasSucceeded = true
        feedFallbackJob?.cancel()
        val pendingTarget = feedArrivedTargetMs
        val pendingArrival = feedArrived
        val completesPrefetch = pendingTarget != null && pendingArrival != null &&
            isSeekPreviewPrefetchResultForTarget(positionMs, pendingTarget, feedCache.keys)
        if (bitmap != null) feedCache[positionMs] = bitmap
        if (completesPrefetch) {
            pendingArrival.complete(Unit)
            if (feedArrived === pendingArrival) {
                feedArrived = null
                feedArrivedTargetMs = null
            }
        }
        if (bitmap == null) {
            if (!scrubbing) startPrefetch()
            return
        }
        val wanted = feedWanted
        val warmUpAnchor = feedAnchorMs.takeIf { feedWarming && wanted == null }
        if (
            shouldPublishSeekPreviewFrame(positionMs, wanted, warmUpAnchor) &&
            (wanted == null || isCloser(positionMs, wanted))
        ) {
            frame = SeekPreviewFrame(positionMs, bitmap)
            if (warmUpAnchor != null) feedWarming = false
        }
        val pendingPrecision = pendingPrecisionTarget.current()
        val nativeFallbackTargetMs = wanted ?: pendingPrecision?.positionMs
        if (
            nativeFallbackTargetMs != null &&
            isSeekPreviewKeyframeAtOrBeforeTarget(positionMs, nativeFallbackTargetMs) &&
            isSeekPreviewCacheHitUsable(positionMs, nativeFallbackTargetMs, MaxCachedPreviewDistanceMs)
        ) {
            // A sufficiently close native frame also supersedes deferred precision work after
            // the user releases the seek bar, while keeping scrubbing mode enabled during a drag.
            val supersededPendingPrecision = pendingPrecision != null &&
                shouldCancelSeekPreviewResume(
                    pendingPrecisionPositionMs = pendingPrecision.positionMs,
                    nativeFallbackTargetMs = nativeFallbackTargetMs,
                ) &&
                pendingPrecisionTarget.clearIfCurrent(pendingPrecision)
            if (supersededPendingPrecision) {
                precisionResumeJob?.cancel()
                precisionResumeJob = null
                cancelPrecisionRefinement(keepScrubbingMode = scrubbing)
            }
        }
        if (!scrubbing) startPrefetch()
    }

    private fun isCloser(positionMs: Long, wantedMs: Long): Boolean {
        val shown = frame ?: return true
        return abs(positionMs - wantedMs) <= abs(shown.positionMs - wantedMs)
    }

    private fun nearestFeed(
        positionMs: Long,
        maxDistanceMs: Long = MaxCachedPreviewDistanceMs,
    ): SeekPreviewFrame? {
        val key = nearestSeekPreviewCachePositionAtOrBeforeTarget(feedCache.keys, positionMs, maxDistanceMs)
            ?: return null
        val bitmap = feedCache[key] ?: return null
        return SeekPreviewFrame(key, bitmap)
    }

    private fun cancelPrefetch() {
        prefetchGeneration++
        prefetchJob?.cancel()
        prefetchJob = null
        feedArrived?.cancel()
        feedArrived = null
        feedArrivedTargetMs = null
    }

    private fun startPrefetch() {
        if (!shouldRunSeekPreviewSpeculation(
                enabled = speculationAllowed,
                controlsVisible = speculationAllowed,
                playbackBuffering = playbackBuffering,
                scrubbing = scrubbing,
                hasFeed = feed != null && hasSucceeded,
            )
        ) return
        if (prefetchJob?.isActive == true) return
        val durationMs = feedDurationMs
        if (durationMs <= 0L) return
        val anchorMs = feedAnchorMs.coerceIn(0L, durationMs)
        val stepMs = (durationMs / PrefetchCount).coerceAtLeast(PrefetchMinStepMs)
        val generation = ++prefetchGeneration
        prefetchJob = scope.launch {
            delay(PrefetchDelayMs)
            try {
                for (target in prefetchTargets(anchorMs, durationMs, stepMs)) {
                    while (playbackBuffering && !scrubbing && feed != null && speculationAllowed) {
                        delay(PrefetchBufferingPollMs)
                    }
                    if (!shouldRunSeekPreviewSpeculation(
                            enabled = speculationAllowed,
                            controlsVisible = speculationAllowed,
                            playbackBuffering = playbackBuffering,
                            scrubbing = scrubbing,
                            hasFeed = feed != null,
                        )
                    ) return@launch

                    val near = nearestFeed(target)
                    if (isSeekPreviewCacheHitUsable(near?.positionMs, target, MaxCachedPreviewDistanceMs)) {
                        continue
                    }

                    val arrived = CompletableDeferred<Unit>()
                    feedArrived = arrived
                    feedArrivedTargetMs = target
                    try {
                        feed?.want(target, null)
                        withTimeoutOrNull(PrefetchStepTimeoutMs) { arrived.await() }
                    } finally {
                        if (feedArrived === arrived) {
                            feedArrived = null
                            feedArrivedTargetMs = null
                        }
                    }
                    delay(PrefetchGapMs)
                }
            } finally {
                if (feedArrived?.isCompleted != true) {
                    feedArrived?.cancel()
                    feedArrived = null
                    feedArrivedTargetMs = null
                }
                if (prefetchGeneration == generation) prefetchJob = null
            }
        }
    }

    private fun prefetchTargets(anchorMs: Long, durationMs: Long, stepMs: Long): Sequence<Long> =
        seekPreviewPrefetchTargets(anchorMs, durationMs, stepMs)

    private fun schedulePrecisionRefinement(positionMs: Long, immediate: Boolean) {
        if (disposed || precisionUnavailable || feed == null || !speculationAllowed) {
            precisionResumeJob?.cancel()
            precisionResumeJob = null
            pendingPrecisionTarget.clear()
            return
        }
        val target = pendingPrecisionTarget.remember(positionMs, immediate)
        precisionResumeJob?.cancel()
        precisionResumeJob = null
        if (!shouldRunSeekPreviewPrecision(
                enabled = speculationAllowed,
                playbackBuffering = playbackBuffering,
                hasFeed = feed != null,
                disposed = disposed,
            )
        ) return

        val displayed = frame
        if (!shouldSeekPreviewPrecisionRun(displayed?.positionMs, positionMs, MaxCachedPreviewDistanceMs)) {
            cancelPrecisionRefinement(keepScrubbingMode = true)
            pendingPrecisionTarget.clearIfCurrent(target)
            return
        }
        val cachedPrecision = precisionCacheFrame?.takeIf { it.positionMs <= positionMs }
        if (!shouldSeekPreviewPrecisionRun(cachedPrecision?.positionMs, positionMs, MaxCachedPreviewDistanceMs)) {
            if (cachedPrecision != null &&
                (displayed == null || isCloser(cachedPrecision.positionMs, positionMs))
            ) {
                frame = cachedPrecision
            }
            cancelPrecisionRefinement(keepScrubbingMode = true)
            pendingPrecisionTarget.clearIfCurrent(target)
            return
        }

        precisionIdleReleaseJob?.cancel()
        val generation = precisionRequestGate.begin(positionMs)
        precisionJob?.cancel()
        runCatching { precisionSource?.cancel() }
        precisionJob = scope.launch {
            if (!immediate) delay(PrecisionScrubDebounceMs)
            if (
                !precisionRequestGate.isCurrent(generation, positionMs) ||
                disposed ||
                !shouldRunSeekPreviewPrecision(
                    enabled = speculationAllowed,
                    playbackBuffering = playbackBuffering,
                    hasFeed = feed != null,
                    disposed = disposed,
                )
            ) return@launch

            try {
                val activeSource = precisionSource ?: precisionFactory(url, headers)?.also {
                    precisionSource = it
                } ?: run {
                    precisionUnavailable = true
                    pendingPrecisionTarget.clearIfCurrent(target)
                    return@launch
                }
                activeSource.setScrubbingModeEnabled(scrubbing)
                val result = withContext(decodeDispatcher) {
                    activeSource.frameAt(positionMs, decodeWidthPx, generation)
                        .takeIf { it.bitmap.hasPreviewContent() }
                }
                if (
                    !canPublishSeekPreviewPrecisionResult(
                        generation,
                        precisionRequestGate.currentGeneration,
                        disposed,
                    ) ||
                    !precisionRequestGate.isCurrent(generation, positionMs)
                ) {
                    return@launch
                }
                // A completed blank result resolves this attempt too; keep the native
                // fallback and never reopen precision for it after a later buffer transition.
                pendingPrecisionTarget.clearIfCurrent(target)
                if (result == null) return@launch
                val precisionPositionMs = result.presentationTimeUs / 1_000L
                val candidate = SeekPreviewFrame(precisionPositionMs, result.bitmap)
                precisionCacheFrame = candidate
                val shown = frame
                if (
                    shown == null ||
                    abs(precisionPositionMs - positionMs) <= abs(shown.positionMs - positionMs)
                ) {
                    frame = candidate
                }
                InAppLogger.debug(
                    LogTag,
                    "precision frame at ${precisionPositionMs}ms for ${positionMs}ms (generation=${generation})",
                )
            } catch (cancellation: CancellationException) {
                if (!precisionRequestGate.isCurrent(generation, positionMs)) return@launch
                throw cancellation
            } catch (error: Throwable) {
                if (!precisionRequestGate.isCurrent(generation, positionMs) || disposed) return@launch
                InAppLogger.info(
                    LogTag,
                    "precision refinement retained native fallback at ${positionMs}ms: ${error::class.simpleName}: ${error.message}",
                )
                when (error) {
                    is SeekPreviewPrecisionUnsupportedException -> {
                        precisionUnavailable = true
                        releasePrecisionSource()
                    }
                    is SeekPreviewPrecisionSourceFailureException -> releasePrecisionSource()
                }
                pendingPrecisionTarget.clearIfCurrent(target)
            } finally {
                if (precisionRequestGate.isCurrent(generation, positionMs)) precisionJob = null
            }
        }
    }

    private fun resumePendingPrecisionRefinement() {
        val target = pendingPrecisionTarget.current() ?: return
        precisionResumeJob?.cancel()
        precisionResumeJob = scope.launch {
            delay(PrecisionResumeSettleMs)
            if (pendingPrecisionTarget.current() !== target) return@launch
            if (!shouldRunSeekPreviewPrecision(
                    enabled = speculationAllowed,
                    playbackBuffering = playbackBuffering,
                    hasFeed = feed != null,
                    disposed = disposed,
                )
            ) return@launch

            precisionResumeJob = null
            schedulePrecisionRefinement(target.positionMs, target.immediate)
            if (!scrubbing) schedulePrecisionRelease()
        }
    }

    private fun cancelPrecisionRefinement(keepScrubbingMode: Boolean) {
        precisionRequestGate.invalidate()
        precisionJob?.cancel()
        precisionJob = null
        runCatching { precisionSource?.cancel() }
        if (!keepScrubbingMode || !scrubbing) {
            runCatching { precisionSource?.setScrubbingModeEnabled(false) }
        }
    }

    private fun schedulePrecisionRelease() {
        precisionIdleReleaseJob?.cancel()
        precisionIdleReleaseJob = scope.launch {
            delay(IdleReleaseMs)
            if (scrubbing) return@launch
            cancelPrecisionRefinement(keepScrubbingMode = false)
            releasePrecisionSource()
        }
    }

    private fun releasePrecisionSource() {
        val activeSource = precisionSource ?: return
        precisionSource = null
        runCatching { activeSource.setScrubbingModeEnabled(false) }
        runCatching { activeSource.cancel() }
        runCatching { activeSource.close() }
        precisionCacheFrame = null
    }

    private fun scheduleRelease() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(IdleReleaseMs)
            if (scrubbing) return@launch
            requests.value = null
            releaseConnection()
        }
    }

    private fun detachSource(): SeekPreviewFrameSource? = synchronized(sourceLock) {
        connectionGeneration++
        sourceOpened = false
        source.also { source = null }
    }

    private fun closeDetachedSource(activeSource: SeekPreviewFrameSource?) {
        if (activeSource == null) return
        runCatching { activeSource.cancel() }
        CoroutineScope(decodeDispatcher).launch {
            runCatching { activeSource.close() }
            InAppLogger.debug(LogTag, "connection released")
        }
    }

    private fun releaseConnection() {
        closeDetachedSource(detachSource())
    }

    fun dispose() {
        disposed = true
        pendingPrecisionTarget.clear()
        precisionResumeJob?.cancel()
        precisionResumeJob = null
        cancelPrefetch()
        precisionIdleReleaseJob?.cancel()
        cancelPrecisionRefinement(keepScrubbingMode = false)
        releasePrecisionSource()
        feed?.close()
        feed = null
        scope.cancel()
        closeDetachedSource(detachSource())
    }

    private suspend fun decodeRequests() {
        requests.filterNotNull().collect { bucket ->
            if (requests.value != bucket || !shouldDecodeSeekPreview(
                    cached = bucket in cache.keys,
                    scrubbing = scrubbing,
                    buffering = playbackBuffering,
                    speculationAllowed = speculationAllowed,
                )
            ) return@collect
            val started = TimeSource.Monotonic.markNow()
            val generation = connectionGeneration
            var blank = false
            val bitmap = try {
                withContext(decodeDispatcher) {
                    decodeFrame(bucket, generation)?.also { blank = !it.hasPreviewContent() }
                }
            } catch (cancellation: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (isSeekPreviewSourceCancellationStale(generation, connectionGeneration)) return@collect
                throw cancellation
            } catch (error: Throwable) {
                if (!canUseSeekPreviewSource(generation, connectionGeneration, disposed)) return@collect
                onFailure(bucket, started.elapsedNow().inWholeMilliseconds, error)
                return@collect
            }
            if (!canUseSeekPreviewSource(generation, connectionGeneration, disposed)) return@collect
            val elapsedMs = started.elapsedNow().inWholeMilliseconds
            if (bitmap == null) {
                onFailure(bucket, elapsedMs, null)
                return@collect
            }
            InAppLogger.debug(LogTag, "frame at ${bucket}ms ${bitmap.width}x${bitmap.height} in ${elapsedMs}ms")
            hasSucceeded = true
            consecutiveFailures = 0
            if (blank) return@collect
            cache[bucket] = bitmap
            val latest = requests.value
            val shown = frame
            if (latest == bucket || shown == null || shown.positionMs != latest) {
                frame = if (latest == bucket || latest == null) {
                    SeekPreviewFrame(bucket, bitmap)
                } else {
                    nearestCached(latest)
                }
            }
        }
    }

    private fun decodeFrame(positionMs: Long, generation: Int): ImageBitmap? {
        val needsOpen = synchronized(sourceLock) {
            if (generation != connectionGeneration) return null
            !sourceOpened
        }
        if (needsOpen) {
            val openedSource = openSeekPreviewFrameSource(url, headers)
            val accepted = synchronized(sourceLock) {
                if (canUseSeekPreviewSource(generation, connectionGeneration, disposed)) {
                    source = openedSource
                    sourceOpened = true
                    true
                } else {
                    false
                }
            }
            if (!accepted) {
                openedSource?.let {
                    runCatching { it.cancel() }
                    runCatching { it.close() }
                }
                return null
            }
            InAppLogger.info(
                LogTag,
                "source=${openedSource?.let { it::class.simpleName } ?: "none"} headers=${headers.size} " +
                    "url=${InAppLogger.redactUrl(url)}",
            )
        }
        val activeSource = synchronized(sourceLock) {
            if (canUseSeekPreviewSource(generation, connectionGeneration, disposed)) source else null
        } ?: throw UnsupportedSeekPreviewSource
        return activeSource.frameAt(positionMs, decodeWidthPx)
    }

    private fun onFailure(positionMs: Long, elapsedMs: Long, error: Throwable?) {
        consecutiveFailures++
        val reason = error?.let { "${it::class.simpleName}: ${it.message}" } ?: "no frame"
        InAppLogger.warn(LogTag, "frame at ${positionMs}ms failed after ${elapsedMs}ms: $reason")
        if (error === UnsupportedSeekPreviewSource) {
            isUnavailable = true
        } else if (!hasSucceeded && consecutiveFailures >= MaxInitialFailures) {
            InAppLogger.warn(LogTag, "disabled for this stream after $consecutiveFailures failures")
            isUnavailable = true
        }
        if (isUnavailable) {
            frame = null
            worker?.cancel()
            releaseConnection()
        }
    }

    private fun nearestCached(bucket: Long): SeekPreviewFrame? {
        var bestKey: Long? = null
        var bestDistance = Long.MAX_VALUE
        for (key in cache.keys) {
            val distance = abs(key - bucket)
            if (distance < bestDistance) {
                bestDistance = distance
                bestKey = key
            }
        }
        val key = bestKey ?: return null
        if (!isSeekPreviewFrameWithinDistance(key, bucket, MaxCachedPreviewDistanceMs)) return null
        val bitmap = cache[key] ?: return null
        return SeekPreviewFrame(key, bitmap)
    }

    private object UnsupportedSeekPreviewSource : RuntimeException("no frame source for this stream")
}

private fun ImageBitmap.estimatedRgbaBytes(): Long =
    width.toLong().coerceAtLeast(0L) * height.toLong().coerceAtLeast(0L) * 4L

internal fun seekPreviewBucketDurationMs(durationMs: Long): Long =
    (durationMs.coerceAtLeast(0L) / BucketsPerTitle).coerceIn(MinBucketMs, MaxBucketMs)

internal fun bucketFor(positionMs: Long, durationMs: Long): Long {
    val safeDurationMs = durationMs.coerceAtLeast(0L)
    val safePositionMs = positionMs.coerceIn(0L, safeDurationMs)
    if (safePositionMs == safeDurationMs) return safeDurationMs

    val bucketMs = seekPreviewBucketDurationMs(safeDurationMs)
    val lowerBucketIndex = safePositionMs / bucketMs
    val remainderMs = safePositionMs % bucketMs
    val roundsUp = remainderMs >= (bucketMs + 1L) / 2L
    val roundedBucketIndex = lowerBucketIndex + if (roundsUp) 1L else 0L
    val lastFullBucketIndex = safeDurationMs / bucketMs
    return if (roundedBucketIndex > lastFullBucketIndex) {
        safeDurationMs
    } else {
        roundedBucketIndex * bucketMs
    }
}

@Composable
internal fun rememberSeekPreviewController(
    url: String?,
    headers: Map<String, String>,
): SeekPreviewController? {
    val decodeWidth = if (isIos) DefaultFrameWidthPx else seekPreviewDecodeWidthPx(LocalDensity.current.density)
    val controller = remember(url, headers, decodeWidth) {
        url?.let { SeekPreviewController(it, headers, decodeWidthPx = decodeWidth) }
    }
    DisposableEffect(controller) {
        onDispose { controller?.dispose() }
    }
    return controller
}
