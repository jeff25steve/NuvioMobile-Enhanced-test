package com.nuvio.app.features.catalog

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.size.Scale
import coil3.size.Size
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.max
import kotlin.math.roundToInt

private const val CATALOG_GRID_PREFETCH_ROWS = 2
private const val CATALOG_GRID_PREFETCH_SKIPPED_ROWS = 1
private const val CATALOG_GRID_PREFETCH_MAX_REQUESTS = 8
private val catalogGridHorizontalGutter = 32.dp
private val catalogGridItemSpacing = 12.dp

internal data class CatalogGridPosterPrefetchTarget(
    val imageUrl: String,
    val fallbackImageUrl: String?,
    val size: DpSize,
)

private data class CatalogGridVisibleWindow(
    val firstVisibleIndex: Int,
    val lastVisibleIndex: Int,
    val scrollingBackward: Boolean,
)

private data class ActiveCatalogGridPrefetch(
    val target: CatalogGridPosterPrefetchTarget,
    val disposable: Disposable,
)

/**
 * Computes a bounded image-prefetch window beyond the currently visible grid edge.
 *
 * One complete adjacent row is skipped in either direction to avoid racing the nearest
 * lazy-layout work. The next two rows are considered, capped at eight requests so wide
 * tablet grids do not multiply speculative image work.
 */
internal fun catalogGridPosterPrefetchRange(
    firstVisibleIndex: Int,
    lastVisibleIndex: Int,
    itemCount: Int,
    columnCount: Int,
    scrollingBackward: Boolean,
): IntRange? {
    if (
        itemCount <= 0 ||
        columnCount <= 0 ||
        firstVisibleIndex !in 0 until itemCount ||
        lastVisibleIndex !in firstVisibleIndex until itemCount
    ) {
        return null
    }

    val columns = columnCount.toLong()
    if (scrollingBackward) {
        val firstVisibleRow = firstVisibleIndex.toLong() / columns
        val lastPrefetchRow = firstVisibleRow - CATALOG_GRID_PREFETCH_SKIPPED_ROWS - 1L
        if (lastPrefetchRow < 0L) return null

        val firstPrefetchRow = max(
            0L,
            lastPrefetchRow - CATALOG_GRID_PREFETCH_ROWS + 1L,
        )
        val firstCandidate = firstPrefetchRow * columns
        val lastCandidate = (lastPrefetchRow + 1L) * columns - 1L
        val cappedFirst = max(
            firstCandidate,
            lastCandidate - CATALOG_GRID_PREFETCH_MAX_REQUESTS + 1L,
        )
        return cappedFirst.toInt()..lastCandidate.toInt()
    }

    val lastVisibleRow = lastVisibleIndex.toLong() / columns
    val firstPrefetchRow = lastVisibleRow + CATALOG_GRID_PREFETCH_SKIPPED_ROWS + 1L
    val firstCandidate = firstPrefetchRow * columns
    if (firstCandidate >= itemCount.toLong()) return null

    val requestCount = minOf(
        CATALOG_GRID_PREFETCH_MAX_REQUESTS.toLong(),
        CATALOG_GRID_PREFETCH_ROWS.toLong() * columns,
    )
    val lastCandidate = minOf(
        itemCount.toLong() - 1L,
        firstCandidate + requestCount - 1L,
    )
    return firstCandidate.toInt()..lastCandidate.toInt()
}

/** Calculates the fixed grid cell width using the same gutters and spacing as CatalogScreen. */
internal fun catalogGridPosterCellWidth(
    screenWidth: Dp,
    columnCount: Int,
): Dp? {
    if (columnCount <= 0) return null
    val availableWidth = screenWidth -
        catalogGridHorizontalGutter -
        catalogGridItemSpacing * (columnCount - 1)
    if (availableWidth <= 0.dp) return null
    return availableWidth / columnCount
}

/** Calculates the image bounds for the poster tile's aspect-ratio box. */
internal fun catalogGridPosterImageSize(
    cellWidth: Dp,
    aspectRatio: Float,
): DpSize? {
    if (cellWidth <= 0.dp || !aspectRatio.isFinite() || aspectRatio <= 0f) return null
    return DpSize(width = cellWidth, height = cellWidth / aspectRatio)
}

/**
 * The visible catalogue tile and its speculative request must share this exact cache identity.
 * Keep the fallback URL in Coil's memory-key extras rather than inventing a prefetch-only key.
 */
internal fun catalogPosterFallbackUrl(
    imageUrl: String,
    fallbackImageUrl: String?,
): String? = fallbackImageUrl?.takeIf { it.isNotBlank() && it != imageUrl }

internal fun catalogPosterImageModel(
    context: PlatformContext,
    imageUrl: String,
    fallbackImageUrl: String?,
): Any {
    val fallback = catalogPosterFallbackUrl(imageUrl, fallbackImageUrl)
    return if (fallback == null) {
        imageUrl
    } else {
        ImageRequest.Builder(context)
            .data(imageUrl)
            .memoryCacheKeyExtras(
                mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallback),
            )
            .build()
    }
}

/** Build the same request represented by the visible tile's model, for cache warming. */
internal fun catalogPosterImageRequest(
    context: PlatformContext,
    imageUrl: String,
    fallbackImageUrl: String?,
): ImageRequest = when (val model = catalogPosterImageModel(context, imageUrl, fallbackImageUrl)) {
    is ImageRequest -> model
    else -> ImageRequest.Builder(context).data(model).build()
}

/**
 * Warms only catalogue posters outside the visible grid edge. Requests are retained by
 * index and full target identity, and are cancelled as soon as they leave the useful window.
 */
@Composable
internal fun CatalogGridImagePrefetchEffect(
    state: LazyGridState,
    targets: List<CatalogGridPosterPrefetchTarget?>,
    columnCount: Int,
) {
    if (targets.isEmpty() || columnCount <= 0) return

    val platformContext = LocalPlatformContext.current
    val density = LocalDensity.current
    val latestTargets = rememberUpdatedState(targets)

    LaunchedEffect(state, platformContext, density, columnCount) {
        val imageLoader = SingletonImageLoader.get(platformContext)
        val activeRequests = mutableMapOf<Int, ActiveCatalogGridPrefetch>()

        try {
            snapshotFlow {
                val currentTargets = latestTargets.value
                var firstVisible: Int? = null
                var lastVisible: Int? = null
                state.layoutInfo.visibleItemsInfo.forEach { item ->
                    // LazyGrid may also expose the loading footer. Only poster indexes
                    // participate in the prefetch window.
                    if (item.index in currentTargets.indices) {
                        firstVisible = firstVisible?.let { minOf(it, item.index) } ?: item.index
                        lastVisible = lastVisible?.let { maxOf(it, item.index) } ?: item.index
                    }
                }
                val window = if (firstVisible != null && lastVisible != null) {
                    CatalogGridVisibleWindow(
                        firstVisibleIndex = firstVisible!!,
                        lastVisibleIndex = lastVisible!!,
                        scrollingBackward = state.lastScrolledBackward,
                    )
                } else {
                    null
                }
                window to currentTargets
            }
                .distinctUntilChanged()
                .collect { (window, currentTargets) ->
                    val requiredRange = window?.let {
                        catalogGridPosterPrefetchRange(
                            firstVisibleIndex = it.firstVisibleIndex,
                            lastVisibleIndex = it.lastVisibleIndex,
                            itemCount = currentTargets.size,
                            columnCount = columnCount,
                            scrollingBackward = it.scrollingBackward,
                        )
                    }

                    val iterator = activeRequests.entries.iterator()
                    while (iterator.hasNext()) {
                        val entry = iterator.next()
                        val targetStillMatches = currentTargets.getOrNull(entry.key) == entry.value.target
                        if (requiredRange == null || entry.key !in requiredRange || !targetStillMatches) {
                            iterator.remove()
                            entry.value.disposable.dispose()
                        }
                    }

                    requiredRange?.forEach { index ->
                        val target = currentTargets.getOrNull(index) ?: return@forEach
                        val existing = activeRequests[index]
                        if (existing?.target == target) return@forEach
                        if (existing != null) {
                            activeRequests.remove(index)
                            existing.disposable.dispose()
                        }

                        val (widthPx, heightPx) = with(density) {
                            target.size.width.toPx().roundToInt() to
                                target.size.height.toPx().roundToInt()
                        }
                        if (widthPx <= 0 || heightPx <= 0) return@forEach

                        val request = catalogPosterImageRequest(
                            context = platformContext,
                            imageUrl = target.imageUrl,
                            fallbackImageUrl = target.fallbackImageUrl,
                        )
                            .newBuilder()
                            .size(Size(widthPx, heightPx))
                            .scale(Scale.FILL)
                            .build()

                        activeRequests[index] = ActiveCatalogGridPrefetch(
                            target = target,
                            disposable = imageLoader.enqueue(request),
                        )
                    }
                }
        } finally {
            activeRequests.values.forEach { request -> request.disposable.dispose() }
            activeRequests.clear()
        }
    }
}
