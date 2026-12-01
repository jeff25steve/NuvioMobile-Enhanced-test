package com.nuvio.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.systemReduceMotionEnabled
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerTitleArtwork
import com.nuvio.app.features.voice.VoiceSearchCandidate
import com.nuvio.app.features.voice.formatVoiceSearchImdbRating
import com.nuvio.app.features.voice.normalizeVoiceSearchMediaType
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.rating_imdb
import nuvio.composeapp.generated.resources.voice_search_cancel
import nuvio.composeapp.generated.resources.voice_search_closest_match
import nuvio.composeapp.generated.resources.voice_search_choose_title
import nuvio.composeapp.generated.resources.voice_search_filter_all
import nuvio.composeapp.generated.resources.voice_search_filter_movies
import nuvio.composeapp.generated.resources.voice_search_filter_tv
import nuvio.composeapp.generated.resources.voice_search_local_search_prompt
import nuvio.composeapp.generated.resources.voice_search_media_movie
import nuvio.composeapp.generated.resources.voice_search_media_tv_show
import nuvio.composeapp.generated.resources.voice_search_more_matches
import nuvio.composeapp.generated.resources.voice_search_no_filtered_results
import nuvio.composeapp.generated.resources.voice_search_results_loading
import nuvio.composeapp.generated.resources.voice_search_results_subtitle
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal enum class VoiceSearchChoiceFilter {
    All,
    Movies,
    TvShows,
}

internal data class VoiceSearchChoiceCounts(
    val all: Int,
    val movies: Int,
    val tvShows: Int,
)

internal fun voiceSearchChoiceCounts(
    choices: List<VoiceSearchCandidate>,
): VoiceSearchChoiceCounts = VoiceSearchChoiceCounts(
    all = choices.size,
    movies = choices.count { normalizeVoiceSearchMediaType(it.mediaType) == "movie" },
    tvShows = choices.count { normalizeVoiceSearchMediaType(it.mediaType) == "series" },
)

internal fun filterVoiceSearchChoices(
    choices: List<VoiceSearchCandidate>,
    filter: VoiceSearchChoiceFilter,
): List<VoiceSearchCandidate> = when (filter) {
    VoiceSearchChoiceFilter.All -> choices
    VoiceSearchChoiceFilter.Movies ->
        choices.filter { normalizeVoiceSearchMediaType(it.mediaType) == "movie" }
    VoiceSearchChoiceFilter.TvShows ->
        choices.filter { normalizeVoiceSearchMediaType(it.mediaType) == "series" }
}

internal fun isVoiceSearchMovie(mediaType: String): Boolean =
    normalizeVoiceSearchMediaType(mediaType) == "movie"

internal fun shouldShowVoiceSearchContinuationSkeleton(
    visibleChoiceCount: Int,
    isSearchingConnectedSources: Boolean,
): Boolean = visibleChoiceCount > 0 && isSearchingConnectedSources

internal enum class VoiceSearchArtworkLoadState {
    Missing,
    Loading,
    Loaded,
    Failed,
}

internal data class VoiceSearchArtworkPresentation(
    val showImage: Boolean,
    val showProgress: Boolean,
    val showFallback: Boolean,
)

internal fun nextVoiceSearchArtworkIndex(urls: List<String>, currentIndex: Int): Int? =
    (currentIndex + 1).takeIf { it in urls.indices }

internal fun voiceSearchArtworkPresentation(
    state: VoiceSearchArtworkLoadState,
): VoiceSearchArtworkPresentation = when (state) {
    VoiceSearchArtworkLoadState.Missing ->
        VoiceSearchArtworkPresentation(showImage = false, showProgress = false, showFallback = true)
    VoiceSearchArtworkLoadState.Loading ->
        VoiceSearchArtworkPresentation(showImage = true, showProgress = true, showFallback = false)
    VoiceSearchArtworkLoadState.Loaded ->
        VoiceSearchArtworkPresentation(showImage = true, showProgress = false, showFallback = false)
    VoiceSearchArtworkLoadState.Failed ->
        VoiceSearchArtworkPresentation(showImage = false, showProgress = false, showFallback = true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceSearchChoiceDialog(
    choices: List<VoiceSearchCandidate>,
    transcript: String,
    isSearchingLocalCatalogue: Boolean,
    isSearchingConnectedSources: Boolean,
    onSelect: (VoiceSearchCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf(VoiceSearchChoiceFilter.All) }
    PlayerSettingsRepository.ensureShowPlayerTitleLogoLoaded()
    val showOfficialTitleLogo by PlayerSettingsRepository.showPlayerTitleLogoPreference.collectAsStateWithLifecycle()
    val choiceCounts = remember(choices) { voiceSearchChoiceCounts(choices) }
    val filteredChoices = remember(choices, filter) {
        filterVoiceSearchChoices(choices, filter)
    }
    val closestChoice = filteredChoices.firstOrNull()
    val alternativeChoices = remember(filteredChoices) { filteredChoices.drop(1) }
    val contentState = remember(
        filteredChoices.size,
        isSearchingLocalCatalogue,
        isSearchingConnectedSources,
    ) {
        voiceSearchChoiceContentState(
            visibleChoiceCount = filteredChoices.size,
            isSearchingLocalCatalogue = isSearchingLocalCatalogue,
            isSearchingConnectedSources = isSearchingConnectedSources,
        )
    }
    val reduceMotion = systemReduceMotionEnabled
    val motionProfile = remember(reduceMotion) { voiceSearchMotionProfile(reduceMotion) }
    val gridState = rememberLazyGridState()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    LaunchedEffect(filter) {
        if (motionProfile.animateFilterScroll) {
            gridState.animateScrollToItem(0)
        } else {
            gridState.scrollToItem(0)
        }
    }
    val primary = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary

    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxWidth(),
        showDragHandle = true,
        fullHeight = true,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.voice_search_choose_title),
                        modifier = Modifier.weight(1f),
                        color = primary,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = filteredChoices.size.toString(),
                        modifier = Modifier
                            .animateContentSize(animationSpec = tween(motionProfile.contentFadeMillis))
                        .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .border(
                                BorderStroke(1.dp, accent.copy(alpha = 0.16f)),
                                RoundedCornerShape(12.dp),
                            )
                            .padding(horizontal = 13.dp, vertical = 8.dp),
                        color = primary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (transcript.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f))
                            .border(
                                BorderStroke(1.dp, primary.copy(alpha = 0.055f)),
                                RoundedCornerShape(15.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.13f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = stringResource(Res.string.voice_search_results_subtitle, transcript),
                            modifier = Modifier.weight(1f),
                            color = primary,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.20f))
                    .border(
                        BorderStroke(1.dp, primary.copy(alpha = 0.045f)),
                        RoundedCornerShape(15.dp),
                    )
                    .selectableGroup()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VoiceSearchScopeSegment(
                    text = stringResource(Res.string.voice_search_filter_all),
                    selected = filter == VoiceSearchChoiceFilter.All,
                    count = choiceCounts.all,
                    selectedColor = accent,
                    primary = primary,
                    secondary = secondary,
                    motionProfile = motionProfile,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = VoiceSearchChoiceFilter.All },
                )
                VoiceSearchScopeSegment(
                    text = stringResource(Res.string.voice_search_filter_movies),
                    selected = filter == VoiceSearchChoiceFilter.Movies,
                    count = choiceCounts.movies,
                    selectedColor = accent,
                    primary = primary,
                    secondary = secondary,
                    motionProfile = motionProfile,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = VoiceSearchChoiceFilter.Movies },
                )
                VoiceSearchScopeSegment(
                    text = stringResource(Res.string.voice_search_filter_tv),
                    selected = filter == VoiceSearchChoiceFilter.TvShows,
                    count = choiceCounts.tvShows,
                    selectedColor = accent,
                    primary = primary,
                    secondary = secondary,
                    motionProfile = motionProfile,
                    modifier = Modifier.weight(1f),
                    onClick = { filter = VoiceSearchChoiceFilter.TvShows },
                )
            }

            AnimatedVisibility(
                visible = isSearchingLocalCatalogue || isSearchingConnectedSources,
                enter = if (motionProfile.itemPlacementEnabled) {
                    fadeIn(tween(motionProfile.contentFadeMillis)) +
                        expandVertically(animationSpec = tween(motionProfile.contentFadeMillis))
                } else {
                    fadeIn(tween(motionProfile.contentFadeMillis))
                },
                exit = if (motionProfile.itemPlacementEnabled) {
                    fadeOut(tween(motionProfile.itemFadeOutMillis)) +
                        shrinkVertically(animationSpec = tween(motionProfile.itemFadeOutMillis))
                } else {
                    fadeOut(tween(motionProfile.itemFadeOutMillis))
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f))
                        .border(
                            BorderStroke(1.dp, primary.copy(alpha = 0.05f)),
                            RoundedCornerShape(13.dp),
                        )
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = accent,
                        strokeWidth = 1.8.dp,
                    )
                    Text(
                        text = stringResource(
                            if (isSearchingLocalCatalogue) {
                                Res.string.voice_search_local_search_prompt
                            } else {
                                Res.string.voice_search_results_loading
                            },
                        ),
                        color = primary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            HorizontalDivider(color = primary.copy(alpha = 0.10f))

            AnimatedContent(
                modifier = Modifier.fillMaxWidth().weight(1f),
                targetState = contentState,
                transitionSpec = {
                    fadeIn(tween(motionProfile.contentFadeMillis)) togetherWith
                        fadeOut(tween(motionProfile.contentFadeMillis))
                },
                label = "voice-search-results-content",
            ) { visibleContentState ->
                when (visibleContentState) {
                    VoiceSearchChoiceContentState.Results -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 360.dp),
                            modifier = Modifier.fillMaxSize(),
                            state = gridState,
                            contentPadding = PaddingValues(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            closestChoice?.let { candidate ->
                                item(
                                    key = candidate.identity,
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "voice-search-closest-match",
                                ) {
                                    VoiceSearchChoiceRow(
                                        candidate = candidate,
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = tween(motionProfile.itemFadeInMillis),
                                            placementSpec = if (motionProfile.itemPlacementEnabled) {
                                                spring(stiffness = Spring.StiffnessMediumLow)
                                            } else {
                                                null
                                            },
                                            fadeOutSpec = tween(motionProfile.itemFadeOutMillis),
                                        ),
                                        showOfficialTitleLogo = showOfficialTitleLogo,
                                        motionProfile = motionProfile,
                                        isClosestMatch = voiceSearchChoiceResultEmphasis(0) ==
                                            VoiceSearchChoiceResultEmphasis.ClosestMatch,
                                        onClick = { displayedArtworkUrl ->
                                            onSelect(candidate.copy(artworkUrl = displayedArtworkUrl ?: candidate.artworkUrl))
                                        },
                                    )
                                }
                            }
                            if (alternativeChoices.isNotEmpty()) {
                                item(
                                    key = "voice-search-more-matches",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "voice-search-section-heading",
                                ) {
                                    Text(
                                        text = stringResource(Res.string.voice_search_more_matches),
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = tween(motionProfile.itemFadeInMillis),
                                            placementSpec = if (motionProfile.itemPlacementEnabled) {
                                                spring(stiffness = Spring.StiffnessMediumLow)
                                            } else {
                                                null
                                            },
                                            fadeOutSpec = tween(motionProfile.itemFadeOutMillis),
                                        )
                                            .fillMaxWidth()
                                            .padding(top = 8.dp, bottom = 2.dp),
                                        color = secondary,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                items(
                                    items = alternativeChoices,
                                    key = { it.identity },
                                    contentType = { "voice-search-candidate" },
                                ) { candidate ->
                                    VoiceSearchChoiceRow(
                                        candidate = candidate,
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = tween(motionProfile.itemFadeInMillis),
                                            placementSpec = if (motionProfile.itemPlacementEnabled) {
                                                spring(stiffness = Spring.StiffnessMediumLow)
                                            } else {
                                                null
                                            },
                                            fadeOutSpec = tween(motionProfile.itemFadeOutMillis),
                                        ),
                                        showOfficialTitleLogo = showOfficialTitleLogo,
                                        motionProfile = motionProfile,
                                        onClick = { displayedArtworkUrl ->
                                            onSelect(candidate.copy(artworkUrl = displayedArtworkUrl ?: candidate.artworkUrl))
                                        },
                                    )
                                }
                            }
                            if (shouldShowVoiceSearchContinuationSkeleton(
                                    visibleChoiceCount = filteredChoices.size,
                                    isSearchingConnectedSources = isSearchingConnectedSources,
                                )
                            ) {
                                item(
                                    key = "voice-search-connected-more",
                                    contentType = "voice-search-skeleton",
                                ) {
                                    VoiceSearchChoiceSkeletonRow(modifier = Modifier.animateItem(
                                        fadeInSpec = tween(motionProfile.itemFadeInMillis),
                                        placementSpec = if (motionProfile.itemPlacementEnabled) {
                                            spring(stiffness = Spring.StiffnessMediumLow)
                                        } else {
                                            null
                                        },
                                        fadeOutSpec = tween(motionProfile.itemFadeOutMillis),
                                    ))
                                }
                            }
                        }
                    }
                    VoiceSearchChoiceContentState.InitialLoading -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 360.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                items = listOf(0, 1, 2),
                                key = { "voice-search-skeleton-$it" },
                                contentType = { "voice-search-skeleton" },
                            ) {
                                VoiceSearchChoiceSkeletonRow(modifier = Modifier.animateItem(
                                        fadeInSpec = tween(motionProfile.itemFadeInMillis),
                                        placementSpec = if (motionProfile.itemPlacementEnabled) {
                                            spring(stiffness = Spring.StiffnessMediumLow)
                                        } else {
                                            null
                                        },
                                        fadeOutSpec = tween(motionProfile.itemFadeOutMillis),
                                    ))
                            }
                        }
                    }
                    VoiceSearchChoiceContentState.Empty -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(13.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(62.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = null,
                                        tint = secondary,
                                        modifier = Modifier.size(27.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(Res.string.voice_search_no_filtered_results),
                                    color = primary,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = primary.copy(alpha = 0.10f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.voice_search_cancel),
                        color = primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceSearchScopeSegment(
    text: String,
    selected: Boolean,
    count: Int,
    selectedColor: Color,
    primary: Color,
    secondary: Color,
    motionProfile: VoiceSearchMotionProfile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val selectionDuration = motionProfile.contentFadeMillis
    val backgroundColor by animateColorAsState(
        targetValue = if (selected) selectedColor.copy(alpha = 0.15f) else Color.Transparent,
        animationSpec = tween(selectionDuration),
        label = "voice-search-filter-background",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) selectedColor.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(selectionDuration),
        label = "voice-search-filter-border",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) primary else secondary,
        animationSpec = tween(selectionDuration),
        label = "voice-search-filter-label",
    )
    val countBackground by animateColorAsState(
        targetValue = if (selected) selectedColor.copy(alpha = 0.26f) else primary.copy(alpha = 0.08f),
        animationSpec = tween(selectionDuration),
        label = "voice-search-filter-count-background",
    )
    val countColor by animateColorAsState(
        targetValue = if (selected) primary else secondary,
        animationSpec = tween(selectionDuration),
        label = "voice-search-filter-count",
    )
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(backgroundColor)
            .border(
                BorderStroke(
                    1.dp,
                    borderColor,
                ),
                RoundedCornerShape(11.dp),
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                modifier = Modifier.weight(1f),
                color = labelColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = count.toString(),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        countBackground,
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                color = countColor,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun VoiceSearchChoiceRow(
    candidate: VoiceSearchCandidate,
    showOfficialTitleLogo: Boolean,
    isClosestMatch: Boolean = false,
    modifier: Modifier = Modifier,
    motionProfile: VoiceSearchMotionProfile,
    onClick: (displayedArtworkUrl: String?) -> Unit,
) {
    val isMovie = isVoiceSearchMovie(candidate.mediaType)
    val mediaType = if (isMovie) {
        stringResource(Res.string.voice_search_media_movie)
    } else {
        stringResource(Res.string.voice_search_media_tv_show)
    }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val cardSizeSpec = if (motionProfile.itemPlacementEnabled) tween<Dp>(220) else snap()
    val cardMinHeight by animateDpAsState(
        targetValue = if (isClosestMatch) 224.dp else 180.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-card-height",
    )
    val posterWidth by animateDpAsState(
        targetValue = if (isClosestMatch) 136.dp else 112.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-poster-width",
    )
    val posterHeight by animateDpAsState(
        targetValue = if (isClosestMatch) 190.dp else 160.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-poster-height",
    )
    val cardPadding by animateDpAsState(
        targetValue = if (isClosestMatch) 14.dp else 10.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-card-padding",
    )
    val posterCornerRadius by animateDpAsState(
        targetValue = if (isClosestMatch) 16.dp else 13.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-poster-corners",
    )
    val cardCornerRadius by animateDpAsState(
        targetValue = if (isClosestMatch) 24.dp else 19.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-card-corners",
    )
    val cardSpacing by animateDpAsState(
        targetValue = if (isClosestMatch) 18.dp else 14.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-card-spacing",
    )
    val cardBackground by animateColorAsState(
        targetValue = if (isClosestMatch) accent.copy(alpha = 0.055f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.19f),
        animationSpec = tween(motionProfile.contentFadeMillis),
        label = "voice-search-card-background",
    )
    val cardBorder by animateColorAsState(
        targetValue = if (isClosestMatch) accent.copy(alpha = 0.34f)
            else primary.copy(alpha = 0.075f),
        animationSpec = tween(motionProfile.contentFadeMillis),
        label = "voice-search-card-border",
    )
    val cardBorderWidth by animateDpAsState(
        targetValue = if (isClosestMatch) 1.4.dp else 1.dp,
        animationSpec = cardSizeSpec,
        label = "voice-search-card-border-width",
    )
    val cardShape = RoundedCornerShape(cardCornerRadius)
    val imagePlaceholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
    val artworkUrls = remember(candidate.identity, candidate.artworkUrl, candidate.artworkFallbackUrls) {
        (listOfNotNull(candidate.artworkUrl) + candidate.artworkFallbackUrls)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .take(5)
    }
    var artworkIndex by remember(candidate.identity, artworkUrls) { mutableIntStateOf(0) }
    var artworkState by remember(candidate.identity, artworkUrls) {
        mutableStateOf(
            if (artworkUrls.isEmpty()) VoiceSearchArtworkLoadState.Missing
            else VoiceSearchArtworkLoadState.Loading,
        )
    }
    val artworkUrl = artworkUrls.getOrNull(artworkIndex)
    val platformContext = LocalPlatformContext.current
    val artworkRequest = remember(artworkUrl, platformContext) {
        artworkUrl?.let {
            ImageRequest.Builder(platformContext)
                .data(it)
                .crossfade(true)
                .build()
        }
    }
    val artworkPresentation = voiceSearchArtworkPresentation(artworkState)
    val imdbRating = remember(candidate.imdbRating) {
        formatVoiceSearchImdbRating(candidate.imdbRating)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = cardMinHeight)
            .clip(cardShape)
            .background(cardBackground)
            .border(
                BorderStroke(
                    cardBorderWidth,
                    cardBorder,
                ),
                cardShape,
            )
            .clickable(role = Role.Button, onClick = { onClick(artworkUrl) })
            .padding(cardPadding)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(cardSpacing),
    ) {
        Box(
            modifier = Modifier
                .size(
                    width = posterWidth,
                    height = posterHeight,
                )
                .clip(RoundedCornerShape(posterCornerRadius))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .posterCardClickable(
                    onClick = onClick.takeIf { artworkState == VoiceSearchArtworkLoadState.Loaded }?.let { click ->
                        { click(artworkUrl) }
                    },
                    onLongClick = null,
                    zoomImageUrl = artworkUrl,
                    zoomCornerRadius = posterCornerRadius,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (artworkPresentation.showImage && artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = null,
                    placeholder = imagePlaceholder,
                    error = imagePlaceholder,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    onLoading = { artworkState = VoiceSearchArtworkLoadState.Loading },
                    onSuccess = { artworkState = VoiceSearchArtworkLoadState.Loaded },
                    onError = {
                        val nextIndex = nextVoiceSearchArtworkIndex(artworkUrls, artworkIndex)
                        if (nextIndex == null) {
                            artworkState = VoiceSearchArtworkLoadState.Failed
                        } else {
                            artworkIndex = nextIndex
                            artworkState = VoiceSearchArtworkLoadState.Loading
                        }
                    },
                )
            }
            if (artworkPresentation.showFallback) {
                Icon(
                    imageVector = if (isMovie) Icons.Filled.Movie else Icons.Filled.Tv,
                    contentDescription = null,
                    tint = secondary,
                    modifier = Modifier.size(34.dp),
                )
            }
            if (artworkPresentation.showProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = secondary,
                    strokeWidth = 1.8.dp,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(if (isClosestMatch) 12.dp else 10.dp),
        ) {
            AnimatedVisibility(
                visible = isClosestMatch,
                enter = fadeIn(tween(motionProfile.contentFadeMillis)),
                exit = fadeOut(tween(motionProfile.itemFadeOutMillis)),
            ) {
                Text(
                    text = stringResource(Res.string.voice_search_closest_match),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(accent.copy(alpha = 0.13f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    color = accent,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            // Poster requests start immediately. Official logo loading remains secondary so
            // the poster gets first opportunity to settle before the title artwork is fetched.
            PlayerTitleArtwork(
                title = candidate.title,
                logoUrl = candidate.logoUrl,
                showLogo = showOfficialTitleLogo &&
                    artworkState != VoiceSearchArtworkLoadState.Loading,
                textStyle = (
                    if (isClosestMatch) MaterialTheme.typography.headlineSmall
                    else MaterialTheme.typography.titleLarge
                ).copy(fontWeight = FontWeight.SemiBold),
                textColor = primary,
                maxLines = 2,
                maxLogoHeight = if (isClosestMatch) 58.dp else 48.dp,
                maxLogoWidth = if (isClosestMatch) 320.dp else 280.dp,
                darkLogoTint = primary,
                lightLogoTint = primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = tween(motionProfile.contentFadeMillis)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(primary.copy(alpha = 0.07f))
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (isMovie) Icons.Filled.Movie else Icons.Filled.Tv,
                        contentDescription = null,
                        tint = secondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = buildString {
                            append(mediaType)
                            candidate.releaseYear?.let { append(" · ").append(it) }
                        },
                        color = primary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (imdbRating != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFFFFC107).copy(alpha = 0.13f))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.rating_imdb),
                            contentDescription = "IMDb",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.width(28.dp).height(13.dp),
                        )
                        Text(
                            text = imdbRating,
                            color = primary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceSearchChoiceSkeletonRow(modifier: Modifier = Modifier) {
    val placeholder = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f))
            .border(
                BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.055f)),
                RoundedCornerShape(19.dp),
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 112.dp, height = 160.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(placeholder),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .heightIn(min = 16.dp, max = 16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(placeholder),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.58f)
                    .heightIn(min = 12.dp, max = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(placeholder),
            )
            Box(
                modifier = Modifier
                    .width(104.dp)
                    .heightIn(min = 28.dp, max = 28.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(placeholder),
            )
        }
    }
}
