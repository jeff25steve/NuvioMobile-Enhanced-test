package com.nuvio.app.features.home.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.NuvioViewAllPillSize
import com.nuvio.app.core.ui.PosterRowImagePrefetchEffect
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.HomeCatalogPosterShuffleSession
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.homeCatalogTitleColorArgb
import com.nuvio.app.features.home.orderCatalogPosters
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.isIos
import com.nuvio.app.withCatalogDetailsProvider
import com.nuvio.app.withDisplayedArtworkForDetails
import com.nuvio.app.features.player.rememberSubtitleFontFamily
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watching.application.WatchingState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun HomeCatalogRowSection(
    section: HomeCatalogSection,
    modifier: Modifier = Modifier,
    entries: List<MetaPreview> = section.items,
    watchedKeys: Set<String> = emptySet(),
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    sectionPadding: Dp? = null,
    onViewAllClick: (() -> Unit)? = null,
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    shufflePosters: Boolean = false,
) {
    if (sectionPadding != null) {
        HomeCatalogRowSectionContent(
            section = section,
            entries = entries,
            watchedKeys = watchedKeys,
            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
            modifier = modifier.fillMaxWidth(),
            sectionPadding = sectionPadding,
            onViewAllClick = onViewAllClick,
            onPosterClick = onPosterClick,
            onPosterLongClick = onPosterLongClick,
            shufflePosters = shufflePosters,
        )
    } else {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            HomeCatalogRowSectionContent(
                section = section,
                entries = entries,
                watchedKeys = watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                modifier = Modifier.fillMaxWidth(),
                sectionPadding = homeSectionHorizontalPaddingForWidth(maxWidth.value),
                onViewAllClick = onViewAllClick,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                shufflePosters = shufflePosters,
            )
        }
    }
}

@Composable
private fun HomeCatalogRowSectionContent(
    section: HomeCatalogSection,
    entries: List<MetaPreview>,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    modifier: Modifier,
    sectionPadding: Dp,
    onViewAllClick: (() -> Unit)?,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    shufflePosters: Boolean,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val rowState = rememberLazyListState()
    val windowInfo = LocalWindowInfo.current
    val rowWindowPosition = remember(rowState) { mutableStateOf(CatalogRowWindowPosition()) }
    val rowWindowPositionModifier = Modifier.onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        val windowSize = windowInfo.containerSize
        val isVisible = coordinates.isAttached &&
            windowInfo.isWindowFocused &&
            windowSize.width > 0 &&
            windowSize.height > 0 &&
            bounds.width > 0f &&
            bounds.height > 0f &&
            bounds.left < windowSize.width.toFloat() &&
            bounds.right > 0f &&
            bounds.top < windowSize.height.toFloat() &&
            bounds.bottom > 0f
        val nextPosition = CatalogRowWindowPosition(
            isVisible = isVisible,
            topPx = bounds.top,
            bottomPx = bounds.bottom,
            leftPx = bounds.left,
            rightPx = bounds.right,
        )
        if (rowWindowPosition.value != nextPosition) {
            rowWindowPosition.value = nextPosition
        }
    }
    val sessionSeed = if (shufflePosters) HomeCatalogPosterShuffleSession.seed else 0L
    val displayEntries = remember(entries, section.key, shufflePosters, sessionSeed) {
        orderCatalogPosters(
            items = entries,
            catalogKey = section.key,
            sessionSeed = sessionSeed,
            enabled = shufflePosters,
            stableKey = { item -> item.stableKey() },
        )
    }
    val titleStyle = section.titleStyle.normalized()
    val titleTokens = MaterialTheme.nuvio.colors
    val darkBackground = titleTokens.textPrimary.luminance() > 0.5f
    val titleColor = homeCatalogTitleColorArgb(titleStyle.colorId, darkBackground)?.let { Color(it) }
    val titleTextStyle = if (titleStyle.isDefault) {
        null
    } else {
        val fontFamily = if (titleStyle.fontId == "default") {
            MaterialTheme.typography.titleLarge.fontFamily
        } else {
            rememberSubtitleFontFamily(titleStyle.fontId)
        }
        MaterialTheme.typography.titleLarge.copy(
            fontFamily = fontFamily,
            fontSize = titleStyle.fontSizeSp.sp,
            fontWeight = if (titleStyle.bold) FontWeight.Bold else FontWeight.SemiBold,
        )
    }
    val prefetchTargets = remember(displayEntries, posterCardStyle) {
        displayEntries.map { item ->
            item.homePosterImages(posterCardStyle, useLandscapeBackdropMode = posterCardStyle.catalogLandscapeModeEnabled)
                .toPrefetchTarget()
        }
    }
    PosterRowImagePrefetchEffect(state = rowState, targets = prefetchTargets)
    val detailsPreview: (MetaPreview) -> MetaPreview = { item ->
        val posterImages = item.homePosterImages(
            posterCardStyle,
            useLandscapeBackdropMode = posterCardStyle.catalogLandscapeModeEnabled,
        )
        item.withDisplayedArtworkForDetails(
            artworkUrl = posterImages.imageUrl,
            fallbackArtworkUrls = listOfNotNull(posterImages.fallbackImageUrl),
        ).withCatalogDetailsProvider(section.target)
    }

    ScreenActivityEffect(
        rowState,
        displayEntries,
        section.target,
        posterCardStyle,
        windowInfo.isWindowFocused,
        onPosterClick != null,
    ) { active ->
        if (!active || isIos || onPosterClick == null || displayEntries.isEmpty()) {
            return@ScreenActivityEffect
        }

        snapshotFlow {
            catalogDetailPrefetchObservation(
                rowState = rowState,
                rowPosition = rowWindowPosition.value,
                windowFocused = windowInfo.isWindowFocused,
                itemCount = displayEntries.size,
            )
        }
            .distinctUntilChanged()
            .collectLatest { observation ->
                observation ?: return@collectLatest
                delay(CATALOG_DETAIL_PREFETCH_DWELL_MS)

                // Re-check the exact visible candidate after the dwell. collectLatest
                // cancels this block whenever the shelf moves, scrolls or loses focus.
                val currentObservation = catalogDetailPrefetchObservation(
                    rowState = rowState,
                    rowPosition = rowWindowPosition.value,
                    windowFocused = windowInfo.isWindowFocused,
                    itemCount = displayEntries.size,
                )
                if (currentObservation != observation) return@collectLatest

                val item = displayEntries.getOrNull(observation.itemIndex)
                    ?: return@collectLatest
                val routePreview = detailsPreview(item)
                MetaDetailsRepository.prefetch(
                    type = routePreview.type,
                    id = routePreview.id,
                    preferredMetaProviderKey = routePreview.preferredMetaProviderKey,
                    catalogMetaProviderKey = routePreview.catalogMetaProviderKey,
                )
            }
    }

    NuvioShelfSection(
        title = section.title,
        titleTextStyle = titleTextStyle,
        titleColor = titleColor,
        entries = displayEntries,
        modifier = modifier,
        headerHorizontalPadding = sectionPadding,
        rowContentPadding = PaddingValues(horizontal = sectionPadding),
        rowModifier = Modifier.testTag("nuvio_benchmark_catalog_row").then(rowWindowPositionModifier),
        onViewAllClick = onViewAllClick,
        viewAllPillSize = NuvioViewAllPillSize.Compact,
        key = { item -> item.stableKey() },
        state = rowState,
    ) { item ->
        HomePosterCard(
            item = item,
            useLandscapeBackdropMode = posterCardStyle.catalogLandscapeModeEnabled,
            posterCardStyle = posterCardStyle,
            isWatched = WatchingState.isPosterWatched(
                watchedKeys = watchedKeys,
                item = item,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
            ),
            onClick = onPosterClick?.let { click -> { click(detailsPreview(item)) } },
            onLongClick = onPosterLongClick?.let { { it(detailsPreview(item)) } },
        )
    }
}

private const val CATALOG_DETAIL_PREFETCH_DWELL_MS = 600L

private data class CatalogRowWindowPosition(
    val isVisible: Boolean = false,
    val topPx: Float = 0f,
    val bottomPx: Float = 0f,
    val leftPx: Float = 0f,
    val rightPx: Float = 0f,
)

private data class CatalogDetailPrefetchObservation(
    val itemIndex: Int,
    val rowTopPx: Float,
    val rowBottomPx: Float,
    val rowLeftPx: Float,
    val rowRightPx: Float,
)

private fun catalogDetailPrefetchObservation(
    rowState: androidx.compose.foundation.lazy.LazyListState,
    rowPosition: CatalogRowWindowPosition,
    windowFocused: Boolean,
    itemCount: Int,
): CatalogDetailPrefetchObservation? {
    if (!rowPosition.isVisible || !windowFocused || rowState.isScrollInProgress) return null
    val layoutInfo = rowState.layoutInfo
    val itemIndex = selectCatalogDetailPrefetchIndex(
        visibleItems = layoutInfo.visibleItemsInfo.map { item ->
            CatalogDetailPrefetchPosition(
                index = item.index,
                offset = item.offset,
                size = item.size,
            )
        },
        viewportStartOffset = layoutInfo.viewportStartOffset,
        viewportEndOffset = layoutInfo.viewportEndOffset,
        itemCount = itemCount,
    ) ?: return null

    return CatalogDetailPrefetchObservation(
        itemIndex = itemIndex,
        rowTopPx = rowPosition.topPx,
        rowBottomPx = rowPosition.bottomPx,
        rowLeftPx = rowPosition.leftPx,
        rowRightPx = rowPosition.rightPx,
    )
}
