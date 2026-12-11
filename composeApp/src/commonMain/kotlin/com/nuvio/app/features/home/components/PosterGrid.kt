package com.nuvio.app.features.home.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioPosterWatchedOverlay
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.core.ui.SkeletonPoster
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.posterImageModel
import com.nuvio.app.core.ui.resolvePosterImageUrls
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watching.application.WatchingState

@Composable
internal fun rememberPosterGridColumnCount(
    availableWidth: Dp,
    fontScale: Float = 1f,
    dense: Boolean = false,
): Int = remember(availableWidth, fontScale, dense) {
    posterGridColumnCountForWidth(availableWidth, fontScale, dense)
}

// Keep these in sync with PosterGridRow's 12dp item spacing and Library's 16dp side gutters.
private val posterGridHorizontalGutters = 32.dp
private val posterGridItemSpacing = 12.dp
private val posterGridMinimumReadableCellWidth = 92.dp
private val posterGridDenseMinimumCellWidth = 112.dp

private fun posterGridCellWidth(availableWidth: Dp, columns: Int): Dp =
    (availableWidth - posterGridHorizontalGutters - posterGridItemSpacing * (columns - 1)) / columns

/**
 * Keeps poster tiles readable as the available window grows and as people increase system text.
 *
 * These are content-width breakpoints, not device-type checks: split-screen, rotation and
 * resizable windows naturally select the layout that fits the space actually available.
 */
internal fun posterGridColumnCountForWidth(
    availableWidth: Dp,
    fontScale: Float = 1f,
    dense: Boolean = false,
): Int {
    val widthBasedColumns = when {
        availableWidth >= 1200.dp -> 7
        availableWidth >= 1000.dp -> 6
        availableWidth >= 840.dp -> 5
        availableWidth >= 600.dp -> 4
        else -> 3
    }
    val accessibilityReduction = when {
        fontScale >= 1.6f -> 2
        fontScale >= 1.3f -> 1
        else -> 0
    }
    val accessibilityAdjustedColumns =
        (widthBasedColumns - accessibilityReduction).coerceIn(2, 7)

    // The grid's common phone gutters and inter-card spacing must be accounted for before
    // choosing three columns. At very narrow widths, two recognisable posters beat three
    // thumbnails whose artwork and labels become difficult to scan.
    val readableColumns = generateSequence(accessibilityAdjustedColumns) { columns ->
        (columns - 1).takeIf { it >= 2 }
    }.firstOrNull { columns ->
        posterGridCellWidth(availableWidth, columns) >= posterGridMinimumReadableCellWidth
    } ?: 2

    if (!dense || fontScale >= 1.3f || readableColumns >= 7) {
        return readableColumns
    }

    val denseColumns = readableColumns + 1
    val denseCellWidth = posterGridCellWidth(availableWidth, denseColumns)
    return if (denseCellWidth >= posterGridDenseMinimumCellWidth) denseColumns else readableColumns
}

/**
 * IMDb ratings are optional metadata. Ignore unavailable or malformed values rather than
 * rendering misleading badges (for example "N/A", negative values or values above 10).
 */
internal fun posterGridRatingLabel(rawRating: String?): String? {
    val rating = rawRating?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val numericRating = rating.toDoubleOrNull() ?: return null
    if (!numericRating.isFinite() || numericRating !in 0.0..10.0) return null
    return rating
}

@Composable
internal fun PosterGridRow(
    items: List<MetaPreview>,
    columns: Int,
    modifier: Modifier = Modifier,
    watchedKeys: Set<String> = emptySet(),
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    cellOverride: (@Composable (index: Int, modifier: Modifier) -> (@Composable () -> Unit)?)? = null,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        items.forEachIndexed { index, item ->
            val cellModifier = Modifier.weight(1f)
            val onItemClick = onPosterClick?.let { callback -> { callback(item) } }
            val overrideContent = cellOverride?.invoke(index, cellModifier)
            if (overrideContent != null) {
                overrideContent()
            } else PosterGridTile(
                item = item,
                cornerRadiusDp = posterCardStyle.cornerRadiusDp,
                hideLabels = posterCardStyle.hideLabelsEnabled,
                modifier = cellModifier,
                watchedKeys = watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                onClick = onItemClick,
                onTitleClick = onItemClick,
                onLongClick = onPosterLongClick?.let { { it(item) } },
            )
        }
        repeat((columns - items.size).coerceAtLeast(0)) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun PosterGridSkeletonRow(
    columns: Int,
    modifier: Modifier = Modifier,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(columns) {
            SkeletonPoster(
                modifier = Modifier.weight(1f),
                cornerRadius = posterCardStyle.cornerRadiusDp.dp,
                showLabels = !posterCardStyle.hideLabelsEnabled,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterGridTile(
    item: MetaPreview,
    cornerRadiusDp: Int,
    hideLabels: Boolean,
    modifier: Modifier = Modifier,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onClick: (() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val posterKeys = remember(item.type, item.id) {
        watchedItemKeys(type = item.type, id = item.id)
    }
    val isWatched = WatchingState.isPosterWatchedByKeys(
        watchedKeys = watchedKeys,
        posterKeys = posterKeys,
        itemType = item.type,
        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
    )
    val posterImageUrls = remember(item.poster, item.rawPosterUrl) {
        resolvePosterImageUrls(item.poster, item.rawPosterUrl)
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(item.posterShape.posterGridAspectRatio())
                .clip(RoundedCornerShape(cornerRadiusDp.dp))
                .background(MaterialTheme.colorScheme.surface)
                .nuvioCardDepth(
                    shape = RoundedCornerShape(cornerRadiusDp.dp),
                    surface = NuvioCardDepthSurface.Posters,
                )
                .posterCardClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                    zoomImageUrl = posterImageUrls.primaryUrl,
                    zoomCornerRadius = cornerRadiusDp.dp,
                ),
        ) {
            val posterUrl = posterImageUrls.primaryUrl
            // Keep a useful title fallback underneath the request. It remains visible if artwork
            // is missing or both a custom poster and its original URL fail to load.
            Text(
                text = item.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .then(
                        if (posterUrl == null && hideLabels && onTitleClick != null) {
                            // The no-artwork fallback remains visible when labels are hidden.
                            // Keep that fallback actionable as well as the surrounding poster.
                            Modifier.clickable(role = Role.Button, onClick = onTitleClick)
                        } else if (posterUrl == null && hideLabels) {
                            Modifier
                        } else {
                            Modifier.clearAndSetSemantics { }
                        },
                    ),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (posterUrl != null) {
                val platformContext = coil3.compose.LocalPlatformContext.current
                val fallbackUrl = posterImageUrls.fallbackUrl
                val imageModel = remember(posterUrl, fallbackUrl, platformContext) {
                    posterImageModel(
                        platformContext = platformContext,
                        imageUrl = posterUrl,
                        fallbackImageUrl = fallbackUrl,
                    )
                }
                AsyncImage(
                    model = imageModel,
                    contentDescription = item.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            NuvioPosterWatchedOverlay(
                isWatched = isWatched,
                isInLibrary = LocalLibraryMembershipLookup.current.contains(item.id, item.type),
            )
        }
        if (!hideLabels) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = FontFamily.Default,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 22.sp,
                    letterSpacing = 0.sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxWidth().then(
                    if (onTitleClick != null) {
                        Modifier.clickable(role = Role.Button, onClick = onTitleClick)
                    } else {
                        Modifier
                    },
                ).testTag("poster_grid_title_${item.id}"),
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = item.releaseInfo?.let { formatReleaseDateForDisplay(it) }
            val ratingLabel = posterGridRatingLabel(item.imdbRating)
            if (detail != null || ratingLabel != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (detail != null) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (ratingLabel != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "IMDb $ratingLabel",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

private fun PosterShape.posterGridAspectRatio(): Float =
    when (this) {
        PosterShape.Poster -> 0.68f
        PosterShape.Square -> 1f
        PosterShape.Landscape -> 1.78f
    }
