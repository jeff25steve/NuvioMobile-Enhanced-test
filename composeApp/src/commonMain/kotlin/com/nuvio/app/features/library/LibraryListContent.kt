package com.nuvio.app.features.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.core.ui.NuvioPosterWatchedOverlay
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.posterImageModel
import com.nuvio.app.core.ui.resolvePosterImageUrls
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.formatDownloadPercent
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watching.application.WatchingState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.downloads_status_downloading
import nuvio.composeapp.generated.resources.downloads_status_failed
import nuvio.composeapp.generated.resources.downloads_status_paused
import nuvio.composeapp.generated.resources.downloads_status_queued
import nuvio.composeapp.generated.resources.library_list_pause_download
import nuvio.composeapp.generated.resources.library_list_resume_download
import nuvio.composeapp.generated.resources.library_list_retry_download
import org.jetbrains.compose.resources.stringResource

internal val LIBRARY_POSTER_LIST_MAX_CONTENT_WIDTH = 1040.dp

internal fun LazyListScope.libraryListContent(
    projection: LibraryVerticalProjection,
    releaseInfoFor: (LibraryItem) -> String,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    posterPattern: String,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)?,
    activeDownloadItemFor: ((LibraryItem) -> ActiveDownloadCard?)? = null,
    onActiveDownloadTogglePause: ((ActiveDownloadCard) -> Unit)? = null,
    onActiveDownloadRetry: ((ActiveDownloadCard) -> Unit)? = null,
    density: LibraryListDensity = LibraryListDensity.COMFORTABLE,
) {
    items(
        items = projection.entries,
        key = { entry -> "library-list:${libraryDisplayItemKey(entry.item)}" },
        contentType = { "library_list_row" },
    ) { entry ->
        val activeDownload = activeDownloadItemFor?.invoke(entry.item)
        val preview = remember(entry, posterPattern, releaseInfoFor) {
            entry.item.toPosterPreview(releaseInfoFor, posterPattern)
        }
        val posterKeys = remember(preview.type, preview.id) {
            watchedItemKeys(type = preview.type, id = preview.id)
        }
        val isWatched = WatchingState.isPosterWatchedByKeys(
            watchedKeys = watchedKeys,
            posterKeys = posterKeys,
            itemType = preview.type,
            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
        )
        val sectionLabel = if (projection.availableSections.size > 1) {
            localizedLibrarySectionTitle(entry.section.type, entry.section.displayTitle)
        } else null
        Box(
            modifier = libraryContentTransitionModifier().fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            LibraryListItemRow(
                preview = preview,
                sectionLabel = sectionLabel,
                isWatched = isWatched,
                activeDownload = activeDownload,
                onClick = onPosterClick?.let { callback -> { callback(entry.item) } },
                onLongClick = onPosterLongClick?.let { callback -> { callback(entry.item, entry.section) } },
                onTogglePause = activeDownload?.let { card -> onActiveDownloadTogglePause?.let { cb -> { cb(card) } } },
                onRetry = activeDownload?.let { card -> onActiveDownloadRetry?.let { cb -> { cb(card) } } },
                density = density,
                modifier = Modifier.widthIn(max = LIBRARY_POSTER_LIST_MAX_CONTENT_WIDTH).fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
    }
}

internal fun LazyListScope.libraryListSkeletonItems(
    density: LibraryListDensity = LibraryListDensity.COMFORTABLE,
) {
    items(count = 6, key = { "library-list-skeleton:$it" }, contentType = { "library_list_skeleton" }) {
        Box(modifier = libraryContentTransitionModifier().fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.widthIn(max = LIBRARY_POSTER_LIST_MAX_CONTENT_WIDTH).fillMaxWidth().padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp),
            ) {
                val compact = density == LibraryListDensity.COMPACT
                val posterWidth = if (compact) 48.dp else 64.dp
                val posterHeight = if (compact) 72.dp else 94.dp
                val rowPadding = if (compact) 8.dp else 12.dp
                Row(Modifier.padding(rowPadding), horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = posterWidth, height = posterHeight).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Box(Modifier.fillMaxWidth(0.7f).height(16.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                        Box(Modifier.fillMaxWidth(0.42f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryListItemRow(
    preview: MetaPreview,
    sectionLabel: String?,
    isWatched: Boolean,
    activeDownload: ActiveDownloadCard?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    onTogglePause: (() -> Unit)?,
    onRetry: (() -> Unit)?,
    density: LibraryListDensity = LibraryListDensity.COMFORTABLE,
    modifier: Modifier = Modifier,
) {
    val posterImages = remember(preview.poster, preview.rawPosterUrl) {
        resolvePosterImageUrls(preview.poster, preview.rawPosterUrl)
    }
    val posterUrl = posterImages.primaryUrl
    val fallbackUrl = posterImages.fallbackUrl
    val platformContext = LocalPlatformContext.current
    val imageModel = remember(posterUrl, fallbackUrl, platformContext) {
        posterUrl?.let { posterImageModel(platformContext = platformContext, imageUrl = it, fallbackImageUrl = fallbackUrl) }
    }
    val details = listOfNotNull(preview.releaseInfo?.takeIf(String::isNotBlank), localizedMediaTypeLabel(preview.type))
        .joinToString(" • ")

    val compact = density == LibraryListDensity.COMPACT
    val posterWidth = if (compact) 48.dp else 64.dp
    val posterHeight = if (compact) 72.dp else 94.dp
    val rowPadding = if (compact) 8.dp else 12.dp

    Surface(
        modifier = modifier.posterCardClickable(
            onClick = onClick,
            onLongClick = onLongClick,
            zoomImageUrl = posterUrl,
            zoomCornerRadius = 10.dp,
        ).heightIn(min = if (compact) 88.dp else 112.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(rowPadding),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(posterWidth).height(posterHeight).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (imageModel != null) {
                    AsyncImage(model = imageModel, contentDescription = preview.name, modifier = Modifier.size(posterWidth, posterHeight), contentScale = ContentScale.Crop)
                } else {
                    Text(preview.name.firstOrNull()?.uppercaseChar()?.toString().orEmpty(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                NuvioPosterWatchedOverlay(isWatched = isWatched)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
                if (!sectionLabel.isNullOrBlank()) {
                    Text(sectionLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(preview.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
                if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                activeDownload?.let { active ->
                    val label = when (active.status) {
                        DownloadStatus.Downloading -> stringResource(Res.string.downloads_status_downloading, formatDownloadPercent(active.progressFraction))
                        DownloadStatus.Queued -> stringResource(Res.string.downloads_status_queued)
                        DownloadStatus.Paused -> stringResource(Res.string.downloads_status_paused, formatDownloadPercent(active.progressFraction))
                        DownloadStatus.Failed -> stringResource(Res.string.downloads_status_failed)
                        DownloadStatus.Completed -> ""
                    }
                    if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (active.status == DownloadStatus.Downloading || active.status == DownloadStatus.Paused) {
                        LinearProgressIndicator(progress = { active.progressFraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            if (activeDownload != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (activeDownload.status != DownloadStatus.Failed && onTogglePause != null) {
                        IconButton(onClick = onTogglePause, modifier = Modifier.size(40.dp)) {
                            Icon(imageVector = if (activeDownload.status == DownloadStatus.Paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = stringResource(if (activeDownload.status == DownloadStatus.Paused) Res.string.library_list_resume_download else Res.string.library_list_pause_download))
                        }
                    }
                    if ((activeDownload.status == DownloadStatus.Failed || activeDownload.failedEpisodeCount > 0) && onRetry != null) {
                        IconButton(onClick = onRetry, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = stringResource(Res.string.library_list_retry_download))
                        }
                    }
                }
            }
        }
    }
}
