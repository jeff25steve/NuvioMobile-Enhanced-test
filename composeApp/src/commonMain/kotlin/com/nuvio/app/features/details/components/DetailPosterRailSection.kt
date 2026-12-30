package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.PosterCardStyleUiState
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect

@Composable
fun DetailPosterRailSection(
    title: String,
    items: List<MetaPreview>,
    watchedKeys: Set<String>,
    modifier: Modifier = Modifier,
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    showHeader: Boolean = true,
    headerHorizontalPadding: Dp = 0.dp,
    horizontalScrollPadding: Dp = 0.dp,
    sourceLabel: String? = null,
    onViewAllClick: (() -> Unit)? = null,
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    allowLocalizedBackdrop: Boolean = true,
) {
    if (items.isEmpty()) return
    val posterCardStyle = rememberPosterCardStyleUiState()
    val tmdbSettings by remember {
        TmdbSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    // Bind optional enrichment to the first ready owner captured by this rail.
    // Do not re-admit a replacement owner on a changed item list while an
    // existing rail is still leaving composition.
    val railOwner = remember { captureMetadataAccessOwner() }
    var ownerCurrent by remember(railOwner?.key) { mutableStateOf(railOwner?.isCurrent() == true) }
    LaunchedEffect(railOwner?.key) {
        if (railOwner == null) return@LaunchedEffect
        metadataOwnershipChanges().collect {
            if (!railOwner.isCurrent()) ownerCurrent = false
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        NuvioShelfSection(
            title = if (showHeader) title else "",
            entries = items,
            headerHorizontalPadding = headerHorizontalPadding,
            rowContentPadding = PaddingValues(
                horizontal = headerHorizontalPadding + horizontalScrollPadding,
            ),
            rowModifier = Modifier.nuvioHorizontalScrollBleed(horizontalScrollPadding),
            onViewAllClick = onViewAllClick.takeIf { showHeader },
            key = { item -> item.stableKey() },
        ) { item ->
            val landscape = posterCardStyle.catalogLandscapeModeEnabled || item.posterShape == PosterShape.Landscape
            val language = tmdbSettings.language
            val localizedEnabled = allowLocalizedBackdrop && landscape &&
                (item.id.startsWith("tmdb:") || tmdbSettings.enabled && tmdbSettings.useArtwork)
            DetailRailPoster(
                item = item,
                landscape = landscape,
                posterCardStyle = posterCardStyle,
                isWatched = WatchingState.isPosterWatched(
                    watchedKeys = watchedKeys,
                    item = item,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                ),
                language = language,
                localizedBackdropEnabled = localizedEnabled && ownerCurrent,
                owner = railOwner,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                isArtworkPolicyCurrent = {
                    val current = TmdbSettingsRepository.uiState.value
                    current.language == language && allowLocalizedBackdrop &&
                        (item.id.startsWith("tmdb:") || current.enabled && current.useArtwork)
                },
            )
        }

        sourceLabel
            ?.takeIf { it.isNotBlank() }
            ?.let { label ->
                Text(
                    text = label,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = headerHorizontalPadding, top = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
    }
}

/**
 * The title and original click target do not depend on optional artwork.
 * During lookup use the existing local missing-art card rather than starting
 * a potentially redundant network image request for artwork about to change.
 */
@Composable
internal fun DetailRailPoster(
    item: MetaPreview,
    landscape: Boolean,
    posterCardStyle: PosterCardStyleUiState,
    isWatched: Boolean,
    language: String,
    localizedBackdropEnabled: Boolean,
    owner: MetadataAccessOwner?,
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    isArtworkPolicyCurrent: () -> Boolean = { true },
    loadLocalizedBackdrop: suspend (String, String, String) -> String? = TmdbMetadataService::fetchLocalizedBackdrop,
) {
    val canInteract = owner == null || owner.isCurrent()
    val allowed = localizedBackdropEnabled && owner != null && canInteract && isArtworkPolicyCurrent()
    val localizedBackdrop = rememberDetailBackdrop(
        item = item,
        language = language,
        enabled = allowed,
        owner = owner,
        isArtworkPolicyCurrent = isArtworkPolicyCurrent,
        load = loadLocalizedBackdrop,
    )
    val cardItem = remember(item, localizedBackdrop, canInteract) {
        // Revocation also suppresses the retained row's image URLs. Do not
        // replace a cancelled optional lookup with a new old-owner image load.
        detailRailArtworkItem(item, localizedBackdrop.isLoading || !canInteract, localizedBackdrop.url)
    }
    HomePosterCard(
        item = cardItem,
        useLandscapeBackdropMode = landscape,
        showLandscapeOverlay = false,
        posterCardStyle = posterCardStyle,
        isWatched = isWatched,
        onClick = onPosterClick?.takeIf { canInteract }?.let { click ->
            { if (owner == null || owner.isCurrent()) click(item) }
        },
        onLongClick = onPosterLongClick?.takeIf { canInteract }?.let { click ->
            { if (owner == null || owner.isCurrent()) click(item) }
        },
    )
}

internal fun detailRailArtworkItem(item: MetaPreview, pending: Boolean, localizedUrl: String?): MetaPreview =
    if (pending) {
        // Preserve media identity, title, labels, shape and all callbacks.
        // No visible or fallback image URL is admitted until lookup settles.
        item.copy(
            poster = null, banner = null, landscapePoster = null,
            rawPosterUrl = null, rawLandscapePosterUrl = null,
        )
    } else {
        localizedUrl?.let { item.copy(banner = it) } ?: item
    }

@Composable
private fun rememberDetailBackdrop(
    item: MetaPreview,
    language: String,
    enabled: Boolean,
    owner: MetadataAccessOwner?,
    isArtworkPolicyCurrent: () -> Boolean,
    load: suspend (String, String, String) -> String?,
): DetailBackdrop {
    var backdrop by remember(item.id, item.type, language, enabled, owner?.key) {
        mutableStateOf(DetailBackdrop(isLoading = enabled))
    }
    LaunchedEffect(item.id, item.type, language, enabled, owner?.key) {
        if (enabled && owner != null) {
            val url = try {
                if (owner.isCurrent() && isArtworkPolicyCurrent()) load(item.id, item.type, language)
                else null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null // Optional artwork never prevents reaching the existing card.
            }
            currentCoroutineContext().ensureActive()
            backdrop = DetailBackdrop(
                url = url?.takeIf { owner.isCurrent() && isArtworkPolicyCurrent() },
                isLoading = false,
            )
        }
    }
    return backdrop
}

private data class DetailBackdrop(val url: String? = null, val isLoading: Boolean)
