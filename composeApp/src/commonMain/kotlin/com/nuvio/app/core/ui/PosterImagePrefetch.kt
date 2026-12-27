package com.nuvio.app.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.size.Scale
import coil3.size.Size
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlin.math.roundToInt
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

@OptIn(ExperimentalFoundationApi::class)
internal val ShelfRowCacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f)

private const val ShelfImagePrefetchAheadCount = 6

// The LazyRow cache window prepares nearby items; Coil prefetch starts beyond those immediate neighbours.
private const val ShelfImagePrefetchSkipCount = 2

internal data class ResolvedPosterImageUrls(
    val primaryUrl: String?,
    val fallbackUrl: String?,
)

/**
 * Prefer the current artwork URL, but still try the original artwork when a custom URL is absent
 * or blank. Never feed an empty URL into Coil.
 */
internal fun resolvePosterImageUrls(
    imageUrl: String?,
    fallbackImageUrl: String?,
): ResolvedPosterImageUrls {
    val fallback = fallbackImageUrl?.takeIf { it.isNotBlank() }
    val primary = imageUrl?.takeIf { it.isNotBlank() } ?: fallback
    return ResolvedPosterImageUrls(
        primaryUrl = primary,
        fallbackUrl = fallback?.takeIf { it != primary },
    )
}

internal fun resolvePosterPrefetchFallbackUrl(
    imageUrl: String,
    fallbackImageUrl: String?,
): String? = fallbackImageUrl?.takeIf { it.isNotBlank() && it != imageUrl }

/**
 * Preserve interceptor-based fallback models for non-shelf surfaces that still use this shared
 * helper. Home-shelf prefetch uses separate primary/fallback requests so it can share the visible
 * poster's exact cache identity without adding fallback-key extras.
 */
internal fun posterImageModel(
    platformContext: PlatformContext,
    imageUrl: String,
    fallbackImageUrl: String?,
): Any =
    if (fallbackImageUrl != null) {
        ImageRequest.Builder(platformContext)
            .data(imageUrl)
            .memoryCacheKeyExtras(
                mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackImageUrl),
            )
            .build()
    } else {
        imageUrl
    }

/**
 * Owns every request started for one prefetched item. Disposal is idempotent and safe if a
 * fallback request is created concurrently with the item leaving the prefetch window.
 */
internal class PosterPrefetchRequestGroup<T>(
    private val disposeRequest: (T) -> Unit,
) {
    private val lock = SynchronizedObject()
    private val requests = ArrayList<T>()
    private var disposed = false

    val isDisposed: Boolean
        get() = synchronized(lock) { disposed }

    fun add(request: T) {
        val disposeImmediately = synchronized(lock) {
            if (disposed) {
                true
            } else {
                requests += request
                false
            }
        }
        if (disposeImmediately) disposeRequest(request)
    }

    fun dispose() {
        val pending = synchronized(lock) {
            if (disposed) {
                emptyList()
            } else {
                disposed = true
                requests.toList().also { requests.clear() }
            }
        }
        pending.forEach(disposeRequest)
    }
}

internal data class PosterPrefetchTarget(
    val imageUrl: String,
    val fallbackImageUrl: String?,
    val shape: NuvioPosterShape,
    /** Exact rendered image bounds for cards whose artwork region differs from the poster shape. */
    val sizeDp: DpSize? = null,
    /** Scale used by the displayed artwork composable. */
    val scale: PosterPrefetchScale = PosterPrefetchScale.CROP,
)

/** Return the bounded ahead window beyond the lazy row's own nearby cache window. */
internal fun posterPrefetchRange(lastVisibleIndex: Int, itemCount: Int): IntRange? {
    if (lastVisibleIndex < 0 || itemCount <= 0) return null
    val lastVisible = lastVisibleIndex.toLong()
    val first = lastVisible + 1L + ShelfImagePrefetchSkipCount
    val last = minOf(
        itemCount.toLong() - 1L,
        lastVisible + ShelfImagePrefetchSkipCount + ShelfImagePrefetchAheadCount,
    )
    return if (first <= last) first.toInt()..last.toInt() else null
}

/** Cancel prefetched requests as soon as their items leave the current ahead window. */
internal fun <T> disposePosterPrefetchRequestsOutsideWindow(
    activeRequests: MutableMap<Int, T>,
    requiredIndexes: IntRange?,
    dispose: (T) -> Unit,
) {
    var staleRequests: ArrayList<T>? = null
    val iterator = activeRequests.entries.iterator()
    while (iterator.hasNext()) {
        val entry = iterator.next()
        if (requiredIndexes == null || entry.key !in requiredIndexes) {
            val requests = staleRequests ?: ArrayList<T>().also { staleRequests = it }
            requests.add(entry.value)
            iterator.remove()
        }
    }
    staleRequests?.forEach(dispose)
}

@Composable
internal fun PosterRowImagePrefetchEffect(
    state: LazyListState,
    targets: List<PosterPrefetchTarget?>,
) {
    if (targets.isEmpty()) return
    val platformContext = LocalPlatformContext.current
    val density = LocalDensity.current
    val basePosterWidthDp = rememberPosterCardStyleUiState().widthDp

    LaunchedEffect(state, platformContext, density, basePosterWidthDp, targets) {
        val imageLoader = SingletonImageLoader.get(platformContext)
        val activeRequests = mutableMapOf<Int, PosterPrefetchRequestGroup<Disposable>>()
        try {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .filter { it >= 0 }
                .distinctUntilChanged()
                .collect { lastVisible ->
                    val items = targets
                    val requestedRange = posterPrefetchRange(lastVisible, items.size)
                    disposePosterPrefetchRequestsOutsideWindow(
                        activeRequests = activeRequests,
                        requiredIndexes = requestedRange,
                        dispose = { requestGroup -> requestGroup.dispose() },
                    )
                    requestedRange?.forEach { index ->
                        if (activeRequests.containsKey(index)) return@forEach
                        val target = items.getOrNull(index) ?: return@forEach
                        val (widthPx, heightPx) = target.sizeDp?.let { sizeDp ->
                            with(density) { sizeDp.width.toPx() to sizeDp.height.toPx() }
                        } ?: run {
                            val width = with(density) { target.shape.cardWidth(basePosterWidthDp).toPx() }
                            width to (width / target.shape.aspectRatio)
                        }
                        if (widthPx <= 0f || heightPx <= 0f) return@forEach
                        val requestSize = Size(widthPx.roundToInt(), heightPx.roundToInt())
                        val requestScale = when (target.scale) {
                            PosterPrefetchScale.CROP -> Scale.FILL
                            PosterPrefetchScale.FIT -> Scale.FIT
                        }
                        val requestGroup = PosterPrefetchRequestGroup<Disposable> { request ->
                            request.dispose()
                        }
                        activeRequests[index] = requestGroup

                        val fallbackUrl = resolvePosterPrefetchFallbackUrl(
                            imageUrl = target.imageUrl,
                            fallbackImageUrl = target.fallbackImageUrl,
                        )
                        val primaryRequest = ImageRequest.Builder(platformContext)
                            .data(target.imageUrl)
                            .configurePlatformPosterImageRequest(
                                imageUrl = target.imageUrl,
                                animateIfPossible = false,
                            )
                            .size(requestSize)
                            .scale(requestScale)
                            .listener(onError = { _, _ ->
                                // Displayed poster cards show static artwork. Use the same
                                // request policy and a separate cache identity for the fallback.
                                if (fallbackUrl != null && !requestGroup.isDisposed) {
                                    val fallbackRequest = ImageRequest.Builder(platformContext)
                                        .data(fallbackUrl)
                                        .configurePlatformPosterImageRequest(
                                            imageUrl = fallbackUrl,
                                            animateIfPossible = false,
                                        )
                                        .size(requestSize)
                                        .scale(requestScale)
                                        .build()
                                    requestGroup.add(imageLoader.enqueue(fallbackRequest))
                                }
                            })
                            .build()
                        requestGroup.add(imageLoader.enqueue(primaryRequest))
                    }
                }
        } finally {
            activeRequests.values.forEach { requestGroup -> requestGroup.dispose() }
            activeRequests.clear()
        }
    }
}
