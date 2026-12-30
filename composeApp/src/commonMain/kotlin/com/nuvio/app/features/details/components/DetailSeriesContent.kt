package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.seasonLabel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.media.isEpisodicType
import com.nuvio.app.core.ui.NuvioAnimatedWatchedBadge
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.backdropControlColor
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.features.ratings.episodeUserRatingTarget
import com.nuvio.app.features.ratings.rememberUserRating
import com.nuvio.app.features.tracking.TrackingRatingTarget
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.EpisodeRatingsVisibility
import com.nuvio.app.features.details.MetaEpisodeCardStyle
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.SeasonViewMode
import com.nuvio.app.features.details.SeasonViewModeStorage
import com.nuvio.app.features.details.formatRuntimeFromMinutes
import com.nuvio.app.features.details.groupedEpisodesForDisplay
import com.nuvio.app.features.details.preferredEpisodeNumberForSeason
import com.nuvio.app.features.details.seasonSortKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import com.nuvio.app.features.watching.application.WatchingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.EpisodeDownloadIndex
import com.nuvio.app.features.downloads.episodeDownloadIndexKey
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadProgressSpinner
import com.nuvio.app.features.downloads.animatedDownloadProgress
import com.nuvio.app.features.downloads.formatDownloadBadgeProgress
import com.nuvio.app.features.downloads.knownProgress

private const val VerticalEpisodesInitialVisibleCount = 15

@Composable
fun DetailSeriesContent(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    horizontalScrollPadding: Dp = 0.dp,
    preferredSeasonNumber: Int? = null,
    preferredEpisodeNumber: Int? = null,
    episodeCardStyle: MetaEpisodeCardStyle = MetaEpisodeCardStyle.Horizontal,
    progressByVideoId: Map<String, WatchProgressEntry> = emptyMap(),
    watchedKeys: Set<String> = emptySet(),
    episodeDownloadFor: (MetaVideo) -> DownloadItem?,
    episodeRatings: Map<Pair<Int, Int>, Double> = emptyMap(),
    episodeRatingsVisibility: EpisodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL,
    blurUnwatchedEpisodes: Boolean = false,
    hideUnwatchedEpisodeText: Boolean = false,
    rewatchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    onEpisodeClick: ((MetaVideo) -> Unit)? = null,
    onEpisodeLongPress: ((MetaVideo) -> Unit)? = null,
    onSeasonLongPress: ((Int) -> Unit)? = null,
    selectedSeason: Int?,
    onSeasonSelected: (Int) -> Unit,
) {
    val hasVideos = meta.videos.isNotEmpty()
    if (meta.type != "series" && !hasVideos) return

    if (meta.videos.isEmpty()) {
        DetailSection(
            title = stringResource(Res.string.settings_meta_episodes),
            modifier = modifier,
            showHeader = showHeader,
        ) {
            Text(
                text = when {
                    meta.status.equals("Not yet aired", ignoreCase = true) || meta.hasScheduledVideos ->
                        stringResource(Res.string.details_series_unpublished)
                    else ->
                        stringResource(Res.string.details_series_no_metadata)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val groupedEpisodes = remember(meta.type, meta.videos) {
        meta.groupedEpisodesForDisplay()
    }

    if (groupedEpisodes.isEmpty()) {
        if (meta.type == "series") {
            DetailSection(
                title = stringResource(Res.string.settings_meta_episodes),
                modifier = modifier,
                showHeader = showHeader,
            ) {
                Text(
                    text = stringResource(Res.string.details_series_missing_numbers),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val seasons = remember(groupedEpisodes) { groupedEpisodes.keys.sortedBy(::seasonSortKey) }
    val defaultSeason = preferredSeasonNumber
        ?.takeIf { it in groupedEpisodes }
        ?: seasons.first()
    val currentSeason = selectedSeason
        ?.takeIf { it in groupedEpisodes }
        ?: defaultSeason


    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val sizing = seriesContentSizing(maxWidth.value)
        val containerWidthDp = maxWidth.value

        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SeriesSeasonSelector(
                meta = meta,
                seasons = seasons,
                groupedEpisodes = groupedEpisodes,
                currentSeason = currentSeason,
                sizing = sizing,
                horizontalScrollPadding = horizontalScrollPadding,
                onSelect = {
                    onSeasonSelected(it)
                },
                onLongPress = onSeasonLongPress,
            )

            AnimatedContent(
                targetState = currentSeason,
                transitionSpec = {
                    val fromIdx = seasons.indexOf(initialState).takeIf { it >= 0 } ?: 0
                    val toIdx = seasons.indexOf(targetState).takeIf { it >= 0 } ?: 0
                    val dir = if (toIdx >= fromIdx) 1 else -1
                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { dir * it / 5 })
                        .togetherWith(
                            fadeOut(tween(170)) + slideOutHorizontally(tween(170)) { -dir * it / 5 },
                        )
                },
                label = "season_episodes",
            ) { seasonForContent ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (seasons.size == 1) {
                        DetailSectionTitle(
                            title = if (meta.type != "series" && seasonForContent <= 0) {
                                stringResource(Res.string.details_videos)
                            } else {
                                seasonLabel(seasonForContent)
                            },
                        )
                    }
                    val seasonEpisodes = groupedEpisodes.getValue(seasonForContent)
                    if (episodeCardStyle == MetaEpisodeCardStyle.Horizontal) {
                        val navigator = rememberEpisodeNavigatorState(meta.id + ":" + seasonForContent)
                        val rowState = rememberLazyListState()
                        val navigatorScope = rememberCoroutineScope()
                        val isWatched: (MetaVideo) -> Boolean = { episode ->
                            meta.isEpisodeWatchedForNavigator(episode, progressByVideoId, watchedKeys)
                        }
                        val shownEpisodes = remember(seasonEpisodes, navigator.query, navigator.sort, progressByVideoId, watchedKeys, hideUnwatchedEpisodeText) {
                            seasonEpisodes.filteredAndSortedForNavigator(navigator.query, navigator.sort, hideEpisodeText = hideUnwatchedEpisodeText, isWatched = isWatched)
                        }
                        val jumpTo: (MetaVideo) -> Unit = { target ->
                            navigatorScope.launch {
                                if (shownEpisodes.none { it.navigatorKey() == target.navigatorKey() }) {
                                    navigator.query = ""
                                    withFrameNanos { }
                                    withFrameNanos { }
                                }
                                val index = seasonEpisodes
                                    .filteredAndSortedForNavigator(navigator.query, navigator.sort, hideEpisodeText = hideUnwatchedEpisodeText, isWatched = isWatched)
                                    .indexOfFirst { it.navigatorKey() == target.navigatorKey() }
                                if (index >= 0) {
                                    rowState.animateScrollToItem(index)
                                    navigator.flashHighlight(target.navigatorKey())
                                }
                            }
                        }
                        var navigatorOrderInitialized by remember { mutableStateOf(false) }
                        LaunchedEffect(navigator.sort, navigator.query) {
                            if (navigatorOrderInitialized) rowState.scrollToItem(0)
                            navigatorOrderInitialized = true
                        }
                        EpisodeNavigatorBar(
                            state = navigator,
                            shownCount = shownEpisodes.size,
                            totalCount = seasonEpisodes.size,
                            onSubmitNumber = { number ->
                                seasonEpisodes.firstOrNull { it.episode == number }?.let(jumpTo)
                            },
                        )
                        if (navigator.goToSheetVisible) {
                            EpisodeGoToSheet(
                                seasonLabel = seasonDisplayLabel(meta, seasonForContent),
                                episodes = seasonEpisodes,
                                isWatched = isWatched,
                                onPick = jumpTo,
                                onDismiss = { navigator.goToSheetVisible = false },
                            )
                        }
                        if (navigator.sortSheetVisible) {
                            EpisodeSortSheet(
                                current = navigator.sort,
                                onSelect = { navigator.sort = it },
                                onDismiss = { navigator.sortSheetVisible = false },
                            )
                        }
                        if (shownEpisodes.isEmpty()) {
                            EpisodeNavigatorEmptyState(query = navigator.query, onClear = { navigator.query = "" })
                        } else EpisodeHorizontalRow(
                            episodes = shownEpisodes,
                            listState = rowState,
                            highlightedKey = navigator.highlightedEpisodeKey,
                            maxWidthDp = containerWidthDp,
                            horizontalScrollPadding = horizontalScrollPadding,
                            parentMetaId = meta.id,
                            metaType = meta.type,
                            watchedKeys = watchedKeys,
                            fallbackImages = listOf(meta.background, meta.poster),
                            userRatingTargetFor = meta::episodeUserRatingTarget,
                            progressByVideoId = progressByVideoId,
                            episodeRatings = episodeRatings,
                            episodeRatingsVisibility = episodeRatingsVisibility,
                            rewatchedEpisodes = rewatchedEpisodes,
                            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                            hideUnwatchedEpisodeText = hideUnwatchedEpisodeText,
                            preferredEpisodeNumber = preferredEpisodeNumberForSeason(
                                displayedSeasonNumber = seasonForContent,
                                preferredSeasonNumber = preferredSeasonNumber,
                                preferredEpisodeNumber = preferredEpisodeNumber,
                            ),
                            episodeDownloadFor = episodeDownloadFor,
                            onEpisodeClick = onEpisodeClick,
                            onEpisodeLongPress = onEpisodeLongPress,
                        )
                    } else {
                        var episodesExpanded by remember(seasonForContent) { mutableStateOf(false) }
                        val visibleEpisodes = if (
                            episodesExpanded || seasonEpisodes.size <= VerticalEpisodesInitialVisibleCount
                        ) {
                            seasonEpisodes
                        } else {
                            seasonEpisodes.take(VerticalEpisodesInitialVisibleCount)
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(sizing.cardGap),
                        ) {
                            visibleEpisodes.forEach { episode ->
                                val episodeVideoId = buildPlaybackVideoId(
                                    parentMetaId = meta.id,
                                    seasonNumber = episode.season,
                                    episodeNumber = episode.episode,
                                    fallbackVideoId = episode.id,
                                )
                                val userRatingTarget = remember(meta, episode) { meta.episodeUserRatingTarget(episode) }
                                EpisodeListCard(
                                    video = episode,
                                    userRating = rememberUserRating(userRatingTarget),
                                    fallbackImages = listOf(meta.background, meta.poster),
                                    progressEntry = progressByVideoId[episodeVideoId],
                                    tmdbRating = episode.tmdbRating,
                                    imdbRating = episode.seasonEpisodeKey()?.let { episodeRatings[it] } ?: episode.imdbRating,
                                    isWatched = progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
                                        WatchingState.isEpisodeWatched(
                                            watchedKeys = watchedKeys,
                                            metaType = meta.type,
                                            metaId = meta.id,
                                            episode = episode,
                                        ),
                                    downloadItem = episodeDownloadFor(episode),
                                    episodeRatingsVisibility = episodeRatingsVisibility,
                                    rewatchedEpisodes = rewatchedEpisodes,
                                    blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                                    hideUnwatchedEpisodeText = hideUnwatchedEpisodeText,
                                    isEpisodic = meta.type.isEpisodicType(),
                                    sizing = sizing,
                                    onClick = { onEpisodeClick?.invoke(episode) },
                                    onLongPress = { onEpisodeLongPress?.invoke(episode) },
                                )
                            }
                            if (!episodesExpanded && seasonEpisodes.size > VerticalEpisodesInitialVisibleCount) {
                                Text(
                                    text = stringResource(
                                        Res.string.details_show_all_episodes,
                                        seasonEpisodes.size,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { episodesExpanded = true }
                                        .padding(vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailSeriesListHeader(
    meta: MetaDetails,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    seasons: List<Int>,
    currentSeason: Int,
    horizontalScrollPadding: Dp,
    onSeasonSelect: (Int) -> Unit,
    onSeasonLongPress: ((Int) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val sizing = seriesContentSizing(maxWidth.value)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SeriesSeasonSelector(
                meta = meta,
                seasons = seasons,
                groupedEpisodes = groupedEpisodes,
                currentSeason = currentSeason,
                sizing = sizing,
                horizontalScrollPadding = horizontalScrollPadding,
                onSelect = onSeasonSelect,
                onLongPress = onSeasonLongPress,
            )
            if (seasons.size == 1) {
                DetailSectionTitle(
                    title = if (meta.type != "series" && currentSeason <= 0) {
                        stringResource(Res.string.details_videos)
                    } else {
                        seasonLabel(currentSeason)
                    },
                )
            }
        }
    }
}

@Composable
internal fun DetailSeriesListEpisode(
    meta: MetaDetails,
    episode: MetaVideo,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    episodeRatings: Map<Pair<Int, Int>, Double>,
    episodeDownloadFor: (MetaVideo) -> DownloadItem?,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    hideUnwatchedEpisodeText: Boolean = false,
    rewatchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    onEpisodeClick: ((MetaVideo) -> Unit)?,
    onEpisodeLongPress: ((MetaVideo) -> Unit)?,
    modifier: Modifier = Modifier,
    highlightQuery: String? = null,
    jumpHighlighted: Boolean = false,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val sizing = seriesContentSizing(maxWidth.value)
        val episodeVideoId = buildPlaybackVideoId(
            parentMetaId = meta.id,
            seasonNumber = episode.season,
            episodeNumber = episode.episode,
            fallbackVideoId = episode.id,
        )
        val userRatingTarget = remember(meta, episode) { meta.episodeUserRatingTarget(episode) }
        val downloadItem = episodeDownloadFor(episode)
        EpisodeListCard(
            video = episode,
            userRating = rememberUserRating(userRatingTarget),
            fallbackImages = listOf(meta.background, meta.poster),
            progressEntry = progressByVideoId[episodeVideoId],
            tmdbRating = episode.tmdbRating,
            imdbRating = episode.seasonEpisodeKey()?.let { episodeRatings[it] } ?: episode.imdbRating,
            isWatched = progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
                WatchingState.isEpisodeWatched(
                    watchedKeys = watchedKeys,
                    metaType = meta.type,
                    metaId = meta.id,
                    episode = episode,
                ),
            downloadItem = downloadItem,
            episodeRatingsVisibility = episodeRatingsVisibility,
            rewatchedEpisodes = rewatchedEpisodes,
            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
            hideUnwatchedEpisodeText = hideUnwatchedEpisodeText,
            isEpisodic = meta.type.isEpisodicType(),
            sizing = sizing,
            modifier = Modifier.episodeJumpHighlight(jumpHighlighted),
            highlightQuery = highlightQuery,
            onClick = { onEpisodeClick?.invoke(episode) },
            onLongPress = { onEpisodeLongPress?.invoke(episode) },
        )
    }
}

internal fun MetaDetails.isEpisodeWatchedForNavigator(
    episode: MetaVideo,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
): Boolean {
    val episodeVideoId = buildPlaybackVideoId(
        parentMetaId = id,
        seasonNumber = episode.season,
        episodeNumber = episode.episode,
        fallbackVideoId = episode.id,
    )
    return progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
        WatchingState.isEpisodeWatched(
            watchedKeys = watchedKeys,
            metaType = type,
            metaId = id,
            episode = episode,
        )
}

@Composable
internal fun seasonDisplayLabel(meta: MetaDetails, season: Int): String =
    if (meta.type != "series" && season <= 0) stringResource(Res.string.details_videos) else seasonLabel(season)

@Composable
private fun SeriesSeasonSelector(
    meta: MetaDetails,
    seasons: List<Int>,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    currentSeason: Int,
    sizing: SeriesContentSizing,
    horizontalScrollPadding: Dp,
    onSelect: (Int) -> Unit,
    onLongPress: ((Int) -> Unit)?,
) {
    if (seasons.size <= 1) return

    var seasonViewMode by remember {
        mutableStateOf(SeasonViewModeStorage.load() ?: SeasonViewMode.Posters)
    }
    val hasSeasonPosters = seasons.any { season ->
        resolveSeasonPoster(
            season = season,
            groupedEpisodes = groupedEpisodes,
            meta = meta,
        ) != null
    }
    Column(
        modifier = Modifier.animateContentSize(animationSpec = tween(280)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.details_seasons),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = sizing.seasonHeaderSize,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (hasSeasonPosters) {
                SeasonViewModeToggle(
                    mode = seasonViewMode,
                    sizing = sizing,
                    onClick = {
                        val next = seasonViewMode.toggled()
                        seasonViewMode = next
                        SeasonViewModeStorage.save(next)
                    },
                )
            }
        }

        if (hasSeasonPosters) {
            Crossfade(
                targetState = seasonViewMode,
                animationSpec = tween(280),
                label = "season_selector_layout",
            ) { mode ->
                when (mode) {
                    SeasonViewMode.Posters -> SeasonPosterScrollRow(
                        seasons = seasons,
                        groupedEpisodes = groupedEpisodes,
                        meta = meta,
                        currentSeason = currentSeason,
                        sizing = sizing,
                        horizontalScrollPadding = horizontalScrollPadding,
                        onSelect = onSelect,
                        onLongPress = onLongPress,
                    )
                    SeasonViewMode.Text -> SeasonTextChipScrollRow(
                        seasons = seasons,
                        currentSeason = currentSeason,
                        sizing = sizing,
                        horizontalScrollPadding = horizontalScrollPadding,
                        onSelect = onSelect,
                        onLongPress = onLongPress,
                    )
                }
            }
        } else {
            SeasonTextChipScrollRow(
                seasons = seasons,
                currentSeason = currentSeason,
                sizing = sizing,
                horizontalScrollPadding = horizontalScrollPadding,
                onSelect = onSelect,
                onLongPress = onLongPress,
            )
        }
    }
}

/**
 * Settings preview that reuses the production season view-mode toggle and horizontally scrolling chips.
 */
@Composable
internal fun DetailGlassChipsPreview(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val sizing = remember(maxWidth) { seriesContentSizing(maxWidth.value) }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(Res.string.details_seasons),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = sizing.seasonHeaderSize,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                SeasonViewModeToggle(
                    mode = SeasonViewMode.Posters,
                    sizing = sizing,
                    onClick = {},
                    preview = true,
                )
            }
            SeasonTextChipScrollRow(
                seasons = listOf(1, 2, 3, 4),
                currentSeason = 2,
                sizing = sizing,
                horizontalScrollPadding = 0.dp,
                onSelect = {},
                onLongPress = null,
                preview = true,
            )
        }
    }
}

@Composable
private fun SeasonViewModeToggle(
    mode: SeasonViewMode,
    sizing: SeriesContentSizing,
    onClick: () -> Unit,
    preview: Boolean = false,
) {
    val isPosters = mode == SeasonViewMode.Posters
    val toggleGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.DETAIL_CHIPS,
        preview = preview,
        platformSupported = if (preview) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    Box(
        modifier = Modifier
            .liquidGlassForSurface(
                surface = LiquidGlassSurface.DETAIL_CHIPS,
                shape = RoundedCornerShape(8.dp),
                tint = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                fallback = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                blurRadius = 10.dp,
                refractionHeight = 4.dp,
                refractionAmount = 6.dp,
                preview = preview,
            )
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.2f),
                shape = liquidGlassShape(LiquidGlassSurface.DETAIL_CHIPS, RoundedCornerShape(8.dp), preview = preview),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassTextContrastScope(enabled = toggleGlassEnabled) {
        Text(
            text = if (isPosters) {
                stringResource(Res.string.details_season_view_posters)
            } else {
                stringResource(Res.string.details_season_view_text)
            },
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = sizing.seasonToggleTextSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonTextChipScrollRow(
    seasons: List<Int>,
    currentSeason: Int,
    sizing: SeriesContentSizing,
    horizontalScrollPadding: Dp,
    onSelect: (Int) -> Unit,
    onLongPress: ((Int) -> Unit)?,
    preview: Boolean = false,
) {
    val seasonListState = rememberLazyListState()
    var hasPositionedSeasonRow by remember(seasons) { mutableStateOf(false) }

    LaunchedEffect(seasons, currentSeason) {
        val currentIndex = seasons.indexOf(currentSeason)
        if (currentIndex >= 0) {
            if (hasPositionedSeasonRow) {
                seasonListState.animateScrollToItem(currentIndex)
            } else {
                seasonListState.scrollToItem(currentIndex)
                hasPositionedSeasonRow = true
            }
        }
    }

    LazyRow(
        state = seasonListState,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        horizontalArrangement = Arrangement.spacedBy(sizing.seasonChipGap),
    ) {
        items(seasons, key = { season -> season }, contentType = { DETAIL_SEASON_CHIP_CONTENT_TYPE }) { season ->
            val isSelected = season == currentSeason
            val seasonChipGlassEnabled = isSelected && isLiquidGlassSurfaceEffectivelyEnabled(
                surface = LiquidGlassSurface.DETAIL_CHIPS,
                preview = preview,
                platformSupported = if (preview) isLiquidGlassAvailable() else isLiquidGlassSupported(),
            )
            val defaultSeasonChipShape = RoundedCornerShape(sizing.seasonChipRadius)
            val seasonChipShape = if (isSelected) {
                liquidGlassShape(LiquidGlassSurface.DETAIL_CHIPS, defaultSeasonChipShape, preview = preview)
            } else {
                defaultSeasonChipShape
            }
            Box(
                modifier = Modifier
                    .clip(seasonChipShape)
                    .then(
                        if (isSelected) {
                            Modifier.liquidGlassForSurface(
                                surface = LiquidGlassSurface.DETAIL_CHIPS,
                                shape = defaultSeasonChipShape,
                                tint = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                fallback = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                blurRadius = 10.dp,
                                refractionHeight = 4.dp,
                                refractionAmount = 6.dp,
                                preview = preview,
                            )
                        } else {
                            Modifier.background(Color.Transparent)
                        },
                    )
                    .combinedClickable(
                        onClick = { onSelect(season) },
                        onLongClick = onLongPress?.let { handler -> { handler(season) } },
                    )
                    .padding(
                        horizontal = sizing.seasonChipHorizontalPadding,
                        vertical = sizing.seasonChipVerticalPadding,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                LiquidGlassTextContrastScope(enabled = seasonChipGlassEnabled) {
                Text(
                    text = seasonLabel(season),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = sizing.seasonChipTextSize,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onBackground
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                }
            }
        }
    }
}

@Composable
private fun SeasonPosterScrollRow(
    seasons: List<Int>,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    meta: MetaDetails,
    currentSeason: Int,
    sizing: SeriesContentSizing,
    horizontalScrollPadding: Dp,
    onSelect: (Int) -> Unit,
    onLongPress: ((Int) -> Unit)?,
) {
    val seasonListState = rememberLazyListState()
    var hasPositionedSeasonRow by remember(seasons) { mutableStateOf(false) }

    LaunchedEffect(seasons, currentSeason) {
        val currentIndex = seasons.indexOf(currentSeason)
        if (currentIndex >= 0) {
            if (hasPositionedSeasonRow) {
                seasonListState.animateScrollToItem(currentIndex)
            } else {
                seasonListState.scrollToItem(currentIndex)
                hasPositionedSeasonRow = true
            }
        }
    }

    LazyRow(
        state = seasonListState,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        horizontalArrangement = Arrangement.spacedBy(sizing.seasonChipGap),
    ) {
        items(seasons, key = { season -> season }, contentType = { DETAIL_SEASON_POSTER_CONTENT_TYPE }) { season ->
            SeasonPosterButton(
                label = seasonLabel(season),
                imageUrl = resolveSeasonPoster(
                    season = season,
                    groupedEpisodes = groupedEpisodes,
                    meta = meta,
                )
                    ?: meta.poster
                    ?: meta.background,
                isSelected = season == currentSeason,
                sizing = sizing,
                onClick = { onSelect(season) },
                onLongClick = onLongPress?.let { handler -> { handler(season) } },
            )
        }
    }
}

private fun resolveSeasonPoster(
    season: Int,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    meta: MetaDetails,
): String? = groupedEpisodes[season]
    .orEmpty()
    .firstNotNullOfOrNull { episode -> episode.seasonPoster?.takeIf(String::isNotBlank) }
    ?: meta.seasonPosters[season]?.takeIf(String::isNotBlank)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonPosterButton(
    label: String,
    imageUrl: String?,
    isSelected: Boolean,
    sizing: SeriesContentSizing,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .width(sizing.seasonPosterWidth)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(sizing.seasonPosterHeight)
                .clip(RoundedCornerShape(sizing.seasonPosterRadius))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.White.copy(alpha = 0.1f)
                    },
                    shape = RoundedCornerShape(sizing.seasonPosterRadius),
                ),
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = label,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = 12.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = sizing.seasonChipTextSize,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            ),
            color = if (isSelected) {
                MaterialTheme.colorScheme.onBackground
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeHorizontalRow(
    episodes: List<MetaVideo>,
    maxWidthDp: Float,
    horizontalScrollPadding: Dp,
    parentMetaId: String,
    metaType: String,
    watchedKeys: Set<String>,
    fallbackImages: List<String?>,
    progressByVideoId: Map<String, WatchProgressEntry>,
    episodeRatings: Map<Pair<Int, Int>, Double>,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    hideUnwatchedEpisodeText: Boolean = false,
    userRatingTargetFor: (MetaVideo) -> TrackingRatingTarget? = { null },
    rewatchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    preferredEpisodeNumber: Int? = null,
    listState: LazyListState = rememberLazyListState(),
    highlightedKey: String? = null,
    episodeDownloadFor: ((MetaVideo) -> DownloadItem?)? = null,
    onEpisodeClick: ((MetaVideo) -> Unit)?,
    onEpisodeLongPress: ((MetaVideo) -> Unit)?,
) {
    val rowMetrics = rememberEpisodeHorizontalCardMetrics(maxWidthDp)
    var positionedFor by remember { mutableStateOf<Int?>(null) }
    var hasPositioned by remember { mutableStateOf(false) }

    LaunchedEffect(episodes, preferredEpisodeNumber) {
        if (hasPositioned && positionedFor == preferredEpisodeNumber) return@LaunchedEffect
        val targetIndex = if (preferredEpisodeNumber != null) {
            episodes.indexOfFirst { it.episode == preferredEpisodeNumber }
        } else {
            -1
        }
        if (targetIndex >= 0) {
            if (hasPositioned) {
                listState.animateScrollToItem(targetIndex)
            } else {
                listState.scrollToItem(targetIndex)
                hasPositioned = true
            }
            positionedFor = preferredEpisodeNumber
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth(),
        contentPadding = PaddingValues(
            horizontal = horizontalScrollPadding + rowMetrics.rowHorizontalPadding,
            vertical = rowMetrics.rowVerticalPadding,
        ),
        horizontalArrangement = Arrangement.spacedBy(rowMetrics.itemSpacing),
    ) {
        itemsIndexed(
            items = episodes,
            key = { index, episode -> "${episode.season}:${episode.episode}:${episode.id}#$index" },
            contentType = { _, _ -> DETAIL_EPISODE_CARD_CONTENT_TYPE },
        ) { _, episode ->
            val episodeVideoId = buildPlaybackVideoId(
                parentMetaId = parentMetaId,
                seasonNumber = episode.season,
                episodeNumber = episode.episode,
                fallbackVideoId = episode.id,
            )
            val userRatingTarget = remember(episode) { userRatingTargetFor(episode) }
            Box(modifier = Modifier.episodeJumpHighlight(episode.navigatorKey() == highlightedKey)) {
            EpisodeHorizontalCard(
                video = episode,
                userRating = rememberUserRating(userRatingTarget),
                fallbackImages = fallbackImages,
                progressEntry = progressByVideoId[episodeVideoId],
                tmdbRating = episode.tmdbRating,
                imdbRating = episode.seasonEpisodeKey()?.let { episodeRatings[it] } ?: episode.imdbRating,
                isWatched = progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
                    WatchingState.isEpisodeWatched(
                        watchedKeys = watchedKeys,
                        metaType = metaType,
                        metaId = parentMetaId,
                        episode = episode,
                    ),
                downloadItem = episodeDownloadFor?.invoke(episode),
                episodeRatingsVisibility = episodeRatingsVisibility,
                rewatchedEpisodes = rewatchedEpisodes,
                blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                hideUnwatchedEpisodeText = hideUnwatchedEpisodeText,
                isEpisodic = metaType.isEpisodicType(),
                metrics = rowMetrics,
                onClick = { onEpisodeClick?.invoke(episode) },
                onLongPress = { onEpisodeLongPress?.invoke(episode) },
            )
            }
        }
    }
}

/**
 * A scaled production episode card used for the independent content-card glass recipe.
 * Geometry is computed by the same responsive metrics used by the real episode list.
 */
@Composable
internal fun DetailGlassContentCardPreview(
    modifier: Modifier = Modifier,
    video: MetaVideo? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val metrics = rememberEpisodeHorizontalCardMetrics(maxWidth.value)
        val scale = minOf(
            (maxWidth.value / metrics.cardWidth.value).coerceAtLeast(0f),
            (maxHeight.value / metrics.cardHeight.value).coerceAtLeast(0f),
            1f,
        )
        val sample = video ?: remember {
            MetaVideo(
                id = "glass-preview-s1e1",
                title = "Pilot",
                released = "2024-09-26",
                season = 1,
                episode = 1,
                overview = "Joanne navigates a new relationship while her friends weigh in.",
                runtime = 27,
                tmdbRating = 7.7,
            )
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            EpisodeHorizontalCard(
                video = sample,
                fallbackImages = emptyList(),
                progressEntry = null,
                tmdbRating = sample.tmdbRating,
                imdbRating = sample.imdbRating,
                isWatched = false,
                isEpisodic = true,
                episodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL,
                blurUnwatchedEpisodes = false,
                metrics = metrics,
                onClick = {},
                onLongPress = {},
                preview = true,
                modifier = Modifier
                    .requiredSize(metrics.cardWidth, metrics.cardHeight)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                    },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeHorizontalCard(
    video: MetaVideo,
    userRating: Int? = null,
    fallbackImages: List<String?>,
    progressEntry: WatchProgressEntry?,
    tmdbRating: Double?,
    imdbRating: Double?,
    isWatched: Boolean,
    downloadItem: DownloadItem? = null,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    hideUnwatchedEpisodeText: Boolean = false,
    rewatchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    isEpisodic: Boolean,
    metrics: EpisodeHorizontalCardMetrics,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    preview: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val browsingText = episodeBrowsingTextForUi(video, hideEpisodeBrowsingText(hideUnwatchedEpisodeText, isEpisodic, isWatched))
    val cardShape = RoundedCornerShape(metrics.cornerRadius)
    val showsRating = episodeRatingsVisibility.showRating(isWatched)
    val tmdbRatingLabel = remember(tmdbRating, showsRating) {
        tmdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val imdbRatingLabel = remember(imdbRating, showsRating) {
        imdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val addonRatingLabel = remember(video.rating, showsRating, tmdbRatingLabel, imdbRatingLabel) {
        video.rating?.takeIf {
            it > 0.0 && showsRating && tmdbRatingLabel == null && imdbRatingLabel == null
        }?.let(::formatEpisodeRating)
    }
    val hasAnyRating = tmdbRatingLabel != null || imdbRatingLabel != null ||
        addonRatingLabel != null || userRating != null
    val formattedDate = remember(video.released) { video.released?.let { formatReleaseDateForDisplay(it) } }
    val runtimeLabel = remember(video.runtime) { video.runtime?.takeIf { it > 0 }?.let(::formatEpisodeRuntime) }
    val episodeImage = rememberEpisodeImageState(video.thumbnail, fallbackImages)
    val imageUrl = episodeImage.url
    val visibleProgressEntry = progressEntry?.takeIf { it.progressFraction > 0f && !it.isEffectivelyCompleted }
    val progressBarHeight = 3.dp
    val progressBarContentSpacing = 6.dp
    val progressBarBottomSpacing = 8.dp
    val contentBottomPadding = if (visibleProgressEntry != null) {
        progressBarContentSpacing + progressBarHeight + progressBarBottomSpacing
    } else {
        metrics.contentBottomPadding
    }
    val cardGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.DETAIL_CONTENT_CARDS,
        preview = preview,
        platformSupported = if (preview) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    LiquidGlassTextContrastScope(enabled = cardGlassEnabled) {
    Box(
        modifier = modifier
            .width(metrics.cardWidth)
            .height(metrics.cardHeight)
            .liquidGlassForSurface(
                surface = LiquidGlassSurface.DETAIL_CONTENT_CARDS,
                shape = cardShape,
                tint = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                fallback = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                blurRadius = 12.dp,
                refractionHeight = 6.dp,
                refractionAmount = 9.dp,
                preview = preview,
            )
            .nuvioCardDepth(
                shape = liquidGlassShape(LiquidGlassSurface.DETAIL_CONTENT_CARDS, cardShape, preview = preview),
                surface = NuvioCardDepthSurface.EpisodeCards,
                fallbackBorderAlpha = 0.12f,
            )
            .posterCardClickable(
                onClick = onClick,
                onLongClick = onLongPress,
                zoomImageUrl = imageUrl,
                zoomCornerRadius = metrics.cornerRadius,
            ),
    ) {
        val shouldBlurArtwork = isEpisodic && blurUnwatchedEpisodes && !isWatched
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = browsingText.artworkDescription,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (shouldBlurArtwork) Modifier.blur(18.dp) else Modifier),
                contentScale = ContentScale.Crop,
                onError = { episodeImage.onError(it.result.request.data, it.result.throwable) },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.42f to Color.Transparent,
                        0.56f to Color.Black.copy(alpha = 0.20f),
                        0.70f to Color.Black.copy(alpha = 0.45f),
                        0.84f to Color.Black.copy(alpha = 0.68f),
                        1f to Color.Black.copy(alpha = 0.92f),
                    ),
                ),
        )

        // The check marks any watched episode. The rewatch marker beside it only appears when the
        // running session has covered this exact episode.
        val isMarkedRewatched = remember(video.season, video.episode, rewatchedEpisodes) {
            video.seasonEpisodeKey()?.let { key -> key in rewatchedEpisodes } ?: false
        }
        NuvioAnimatedEpisodeWatchedBadges(
            isWatched = isWatched,
            isRewatched = isMarkedRewatched,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(metrics.contentPadding),
        )

        EpisodeAvailabilityBadge(
            video = video,
            modifier = Modifier
                .align(if (isWatched) Alignment.TopStart else Alignment.TopEnd)
                .padding(metrics.contentPadding),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(
                    start = metrics.contentPadding,
                    end = metrics.contentPadding,
                    top = metrics.contentPadding,
                    bottom = contentBottomPadding,
                ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isEpisodic) {
                    EpisodeCodeBadge(
                        text = video.episodeBadge(),
                        textSize = metrics.badgeTextSize,
                        radius = metrics.badgeRadius,
                        horizontalPadding = metrics.badgeHorizontalPadding,
                        verticalPadding = metrics.badgeVerticalPadding,
                        backgroundAlpha = 0.42f,
                    )
                }
                if (downloadItem != null) {
                    EpisodeDownloadBadge(downloadItem = downloadItem)
                }
            }

            Text(
                text = browsingText.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = metrics.titleTextSize,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = metrics.titleLineHeight,
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (!browsingText.overview.isNullOrBlank()) {
                Text(
                    text = browsingText.overview,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = metrics.bodyTextSize,
                        lineHeight = metrics.bodyLineHeight,
                    ),
                    color = Color.White.copy(alpha = 0.86f),
                    maxLines = metrics.overviewMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (runtimeLabel != null || hasAnyRating || formattedDate != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    runtimeLabel?.let { runtime ->
                        Text(
                            text = runtime,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.metaTextSize),
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                        )
                    }
                    EpisodeRatingBadges(
                        imdbRating = imdbRatingLabel,
                        tmdbRating = tmdbRatingLabel,
                        addonRating = addonRatingLabel,
                        userRating = userRating,
                        logoSize = metrics.tmdbLogoSize,
                        textSize = metrics.metaTextSize,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    formattedDate?.let { date ->
                        Text(
                            text = date,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.metaTextSize),
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }

        visibleProgressEntry?.let { entry ->
            NuvioProgressBar(
                progress = entry.progressFraction,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = metrics.contentPadding,
                        end = metrics.contentPadding,
                        bottom = progressBarBottomSpacing,
                    ),
                height = progressBarHeight,
                trackColor = Color.Black.copy(alpha = 0.30f),
                fillColor = MaterialTheme.colorScheme.primary,
            )
        }
    }
    }
}

private data class EpisodeHorizontalCardMetrics(
    val rowHorizontalPadding: Dp,
    val rowVerticalPadding: Dp,
    val itemSpacing: Dp,
    val cardWidth: Dp,
    val cardHeight: Dp,
    val cornerRadius: Dp,
    val contentPadding: Dp,
    val contentBottomPadding: Dp,
    val titleTextSize: androidx.compose.ui.unit.TextUnit,
    val titleLineHeight: androidx.compose.ui.unit.TextUnit,
    val bodyTextSize: androidx.compose.ui.unit.TextUnit,
    val bodyLineHeight: androidx.compose.ui.unit.TextUnit,
    val overviewMaxLines: Int,
    val metaTextSize: androidx.compose.ui.unit.TextUnit,
    val badgeTextSize: androidx.compose.ui.unit.TextUnit,
    val badgeRadius: Dp,
    val badgeHorizontalPadding: Dp,
    val badgeVerticalPadding: Dp,
    val tmdbLogoSize: Dp,
)

@Composable
private fun rememberEpisodeHorizontalCardMetrics(maxWidthDp: Float): EpisodeHorizontalCardMetrics {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val userCornerRadius = posterCardStyle.cornerRadiusDp.dp
    return remember(maxWidthDp, userCornerRadius) {
        when {
            maxWidthDp >= 1300f -> EpisodeHorizontalCardMetrics(
                rowHorizontalPadding = 0.dp,
                rowVerticalPadding = 0.dp,
                itemSpacing = 18.dp,
                cardWidth = 420.dp,
                cardHeight = 256.dp,
                cornerRadius = userCornerRadius,
                contentPadding = 16.dp,
                contentBottomPadding = 18.dp,
                titleTextSize = 18.sp,
                titleLineHeight = 24.sp,
                bodyTextSize = 14.sp,
                bodyLineHeight = 20.sp,
                overviewMaxLines = 3,
                metaTextSize = 12.sp,
                badgeTextSize = 11.sp,
                badgeRadius = 8.dp,
                badgeHorizontalPadding = 10.dp,
                badgeVerticalPadding = 5.dp,
                tmdbLogoSize = 14.dp,
            )

            maxWidthDp >= 1000f -> EpisodeHorizontalCardMetrics(
                rowHorizontalPadding = 0.dp,
                rowVerticalPadding = 0.dp,
                itemSpacing = 16.dp,
                cardWidth = 384.dp,
                cardHeight = 236.dp,
                cornerRadius = userCornerRadius,
                contentPadding = 14.dp,
                contentBottomPadding = 16.dp,
                titleTextSize = 17.sp,
                titleLineHeight = 22.sp,
                bodyTextSize = 13.sp,
                bodyLineHeight = 18.sp,
                overviewMaxLines = 3,
                metaTextSize = 12.sp,
                badgeTextSize = 10.sp,
                badgeRadius = 7.dp,
                badgeHorizontalPadding = 9.dp,
                badgeVerticalPadding = 4.dp,
                tmdbLogoSize = 13.dp,
            )

            maxWidthDp >= 760f -> EpisodeHorizontalCardMetrics(
                rowHorizontalPadding = 0.dp,
                rowVerticalPadding = 0.dp,
                itemSpacing = 14.dp,
                cardWidth = 340.dp,
                cardHeight = 212.dp,
                cornerRadius = userCornerRadius,
                contentPadding = 12.dp,
                contentBottomPadding = 14.dp,
                titleTextSize = 16.sp,
                titleLineHeight = 21.sp,
                bodyTextSize = 12.sp,
                bodyLineHeight = 17.sp,
                overviewMaxLines = 2,
                metaTextSize = 11.sp,
                badgeTextSize = 10.sp,
                badgeRadius = 6.dp,
                badgeHorizontalPadding = 8.dp,
                badgeVerticalPadding = 4.dp,
                tmdbLogoSize = 12.dp,
            )

            else -> EpisodeHorizontalCardMetrics(
                rowHorizontalPadding = 0.dp,
                rowVerticalPadding = 0.dp,
                itemSpacing = 12.dp,
                cardWidth = 296.dp,
                cardHeight = 184.dp,
                cornerRadius = userCornerRadius,
                contentPadding = 10.dp,
                contentBottomPadding = 12.dp,
                titleTextSize = 14.sp,
                titleLineHeight = 19.sp,
                bodyTextSize = 11.sp,
                bodyLineHeight = 15.sp,
                overviewMaxLines = 2,
                metaTextSize = 10.sp,
                badgeTextSize = 9.sp,
                badgeRadius = 5.dp,
                badgeHorizontalPadding = 7.dp,
                badgeVerticalPadding = 3.dp,
                tmdbLogoSize = 11.dp,
            )
        }
    }
}

private fun formatEpisodeRuntime(runtimeMinutes: Int): String {
    return formatRuntimeFromMinutes(runtimeMinutes)
}

@Composable
private fun EpisodeCodeBadge(
    text: String,
    textSize: androidx.compose.ui.unit.TextUnit,
    radius: Dp,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    backgroundAlpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .background(Color.Black.copy(alpha = backgroundAlpha))
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.sp,
            ),
            color = Color.White.copy(alpha = 0.9f),
            maxLines = 1,
        )
    }
}

/** Looks up an episode's download for the exact typed title, updating as downloads change. */
@Composable
internal fun rememberEpisodeDownloadLookup(metaId: String, metaType: String): (MetaVideo) -> DownloadItem? {
    val downloadsUiState by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val downloadIndexKey = remember(downloadsUiState.items, metaId, metaType) {
        episodeDownloadIndexKey(downloadsUiState.items, metaId, metaType)
    }
    val index = remember(downloadIndexKey, metaId, metaType) {
        EpisodeDownloadIndex.build(downloadsUiState.items, metaId, metaType)
    }
    return remember(index, downloadsUiState.items) {
        { video ->
            val matchId = index.find(video.season, video.episode, video.id)?.id
            downloadsUiState.items.firstOrNull { it.id == matchId }
        }
    }
}

@Composable
internal fun EpisodeDownloadBadge(
    downloadItem: DownloadItem,
    modifier: Modifier = Modifier,
) {
    if (downloadItem.status == DownloadStatus.Failed) return

    val hasKnownSize = downloadItem.knownProgress != null
    val animatedProgress = animatedDownloadProgress(downloadItem.progressFraction)
    val contentColor = MaterialTheme.colorScheme.onPrimary
    val label = when (downloadItem.status) {
        DownloadStatus.Completed -> stringResource(Res.string.provider_downloaded)
        DownloadStatus.Paused -> stringResource(Res.string.downloads_badge_paused)
        DownloadStatus.Queued -> if (hasKnownSize) {
            formatDownloadBadgeProgress(downloadItem.downloadedBytes, downloadItem.totalBytes)
        } else {
            stringResource(Res.string.downloads_status_queued)
        }
        else -> formatDownloadBadgeProgress(downloadItem.downloadedBytes, downloadItem.totalBytes)
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (downloadItem.status) {
            DownloadStatus.Completed -> Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(11.dp),
            )
            DownloadStatus.Paused -> Icon(
                imageVector = Icons.Rounded.Pause,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(10.dp),
            )
            DownloadStatus.Downloading -> DownloadProgressSpinner(
                progress = animatedProgress.takeIf { hasKnownSize },
                color = contentColor,
            )
            else -> DownloadProgressSpinner(progress = null, color = contentColor.copy(alpha = 0.8f))
        }
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                letterSpacing = 0.2.sp,
            ),
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EpisodeRatingBadges(
    imdbRating: String?,
    tmdbRating: String?,
    addonRating: String? = null,
    logoSize: Dp,
    textSize: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier,
    userRating: Int? = null,
) {
    if (imdbRating == null && tmdbRating == null && addonRating == null && userRating == null) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        imdbRating?.let { rating ->
            TmdbEpisodeRatingBadge(
                rating = rating,
                isImdb = true,
                logoSize = logoSize,
                textSize = textSize,
            )
        }
        tmdbRating?.let { rating ->
            TmdbEpisodeRatingBadge(
                rating = rating,
                isImdb = false,
                logoSize = logoSize,
                textSize = textSize,
            )
        }
        addonRating?.let { rating ->
            AddonEpisodeRatingBadge(rating = rating, iconSize = logoSize, textSize = textSize)
        }
        userRating?.let { rating ->
            UserEpisodeRatingBadge(rating = rating, iconSize = logoSize, textSize = textSize)
        }
    }
}

@Composable
private fun AddonEpisodeRatingBadge(
    rating: String,
    iconSize: Dp,
    textSize: androidx.compose.ui.unit.TextUnit,
) {
    val color = MaterialTheme.nuvio.colors.textMuted
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(iconSize + 2.dp),
        )
        Text(
            text = rating,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun UserEpisodeRatingBadge(
    rating: Int,
    iconSize: Dp,
    textSize: androidx.compose.ui.unit.TextUnit,
) {
    val color = MaterialTheme.nuvio.colors.accent
    val description = stringResource(Res.string.user_rating_action_rated, rating)
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(iconSize + 2.dp),
        )
        Text(
            text = rating.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun TmdbEpisodeRatingBadge(
    rating: String,
    isImdb: Boolean,
    logoSize: Dp,
    textSize: androidx.compose.ui.unit.TextUnit,
) {
    val ratingColor = if (isImdb) Color(0xFFF5C518) else Color(0xFF01B4E4)
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isImdb && !AppFeaturePolicy.imdbRatingLogoEnabled) {
            Text(
                text = stringResource(Res.string.source_imdb),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = textSize,
                    fontWeight = FontWeight.Bold,
                ),
                color = ratingColor,
                maxLines = 1,
            )
        } else {
            Image(
                painter = painterResource(if (isImdb) Res.drawable.rating_imdb else Res.drawable.rating_tmdb),
                contentDescription = stringResource(if (isImdb) Res.string.source_imdb else Res.string.source_tmdb),
                modifier = Modifier.size(logoSize),
                contentScale = ContentScale.Fit,
            )
        }
        Text(
            text = rating,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = ratingColor,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeListCard(
    video: MetaVideo,
    userRating: Int? = null,
    fallbackImages: List<String?>,
    progressEntry: WatchProgressEntry?,
    tmdbRating: Double?,
    imdbRating: Double?,
    isWatched: Boolean,
    downloadItem: DownloadItem? = null,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    hideUnwatchedEpisodeText: Boolean = false,
    rewatchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    isEpisodic: Boolean,
    sizing: SeriesContentSizing,
    modifier: Modifier = Modifier,
    highlightQuery: String? = null,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val matchStyle = episodeMatchStyle()
    // Localized title from upstream, with the fork's search-match highlighting on top.
    val browsingText = episodeBrowsingTextForUi(video, hideEpisodeBrowsingText(hideUnwatchedEpisodeText, isEpisodic, isWatched))
    val displayTitle = browsingText.title
    val titleText = remember(displayTitle, highlightQuery, matchStyle) {
        highlightEpisodeMatches(displayTitle, highlightQuery, matchStyle)
    }
    val overviewText = remember(browsingText.overview, highlightQuery, matchStyle) {
        browsingText.overview?.let { highlightEpisodeMatches(it, highlightQuery, matchStyle) }
    }
    val cornerRadius = rememberPosterCardStyleUiState().cornerRadiusDp.dp
    val cardShape = RoundedCornerShape(cornerRadius)
    val showsRating = episodeRatingsVisibility.showRating(isWatched)
    val tmdbRatingLabel = remember(tmdbRating, showsRating) {
        tmdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val imdbRatingLabel = remember(imdbRating, showsRating) {
        imdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val addonRatingLabel = remember(video.rating, showsRating, tmdbRatingLabel, imdbRatingLabel) {
        video.rating?.takeIf {
            it > 0.0 && showsRating && tmdbRatingLabel == null && imdbRatingLabel == null
        }?.let(::formatEpisodeRating)
    }
    val hasAnyRating = tmdbRatingLabel != null || imdbRatingLabel != null ||
        addonRatingLabel != null || userRating != null
    val formattedDate = remember(video.released) { video.released?.let { formatReleaseDateForDisplay(it) } }
    val cardGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.DETAIL_CONTENT_CARDS,
        platformSupported = isLiquidGlassSupported(),
    )
    LiquidGlassTextContrastScope(enabled = cardGlassEnabled) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(sizing.cardHeight)
            .liquidGlassForSurface(
                surface = LiquidGlassSurface.DETAIL_CONTENT_CARDS,
                shape = cardShape,
                tint = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                fallback = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                blurRadius = 12.dp,
                refractionHeight = 6.dp,
                refractionAmount = 9.dp,
            )
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.1f),
                shape = liquidGlassShape(LiquidGlassSurface.DETAIL_CONTENT_CARDS, cardShape),
            )
            .combinedClickable(
                enabled = onClick != null || onLongPress != null,
                onClick = { onClick?.invoke() },
                onLongClick = onLongPress,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .width(sizing.imageWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = cornerRadius, bottomStart = cornerRadius)),
            ) {
                val episodeImage = rememberEpisodeImageState(video.thumbnail, fallbackImages)
                val imageUrl = episodeImage.url
                val shouldBlurArtwork = isEpisodic && blurUnwatchedEpisodes && !isWatched
                if (imageUrl != null) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = browsingText.artworkDescription,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (shouldBlurArtwork) Modifier.blur(18.dp) else Modifier),
                        contentScale = ContentScale.Crop,
                        onError = { episodeImage.onError(it.result.request.data, it.result.throwable) },
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isEpisodic) {
                        EpisodeCodeBadge(
                            text = video.episodeBadge(),
                            textSize = sizing.badgeTextSize,
                            radius = sizing.badgeRadius,
                            horizontalPadding = sizing.badgeHorizontalPadding,
                            verticalPadding = sizing.badgeVerticalPadding,
                            backgroundAlpha = 0.85f,
                        )
                    }
                    if (downloadItem != null) {
                        EpisodeDownloadBadge(downloadItem = downloadItem)
                    }
                }

                // The check marks any watched episode. The rewatch marker beside it only appears when
                // the running session has covered this exact episode.
                val isMarkedRewatched = remember(video.season, video.episode, rewatchedEpisodes) {
                    video.seasonEpisodeKey()?.let { key -> key in rewatchedEpisodes } ?: false
                }
                NuvioAnimatedEpisodeWatchedBadges(
                    isWatched = isWatched,
                    isRewatched = isMarkedRewatched,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )

                EpisodeAvailabilityBadge(
                    video = video,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = 8.dp,
                            end = 8.dp,
                            bottom = if (progressEntry != null && progressEntry.durationMs > 0L && !progressEntry.isCompleted) {
                                24.dp
                            } else {
                                8.dp
                            },
                        ),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .padding(
                        start = sizing.contentHorizontalPadding,
                        end = sizing.contentHorizontalPadding,
                        top = sizing.contentVerticalPadding,
                        bottom = sizing.contentVerticalPadding,
                    ),
                verticalArrangement = Arrangement.spacedBy(sizing.contentSpacing),
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = sizing.titleTextSize,
                        fontWeight = FontWeight.Bold,
                        lineHeight = sizing.titleLineHeight,
                        letterSpacing = 0.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = sizing.titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )

                if (formattedDate != null || hasAnyRating) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        formattedDate?.let { date ->
                            Text(
                                text = date,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = sizing.metaTextSize,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        EpisodeRatingBadges(
                            imdbRating = imdbRatingLabel,
                            tmdbRating = tmdbRatingLabel,
                            addonRating = addonRatingLabel,
                            userRating = userRating,
                            logoSize = 12.dp,
                            textSize = sizing.metaTextSize,
                        )
                    }
                }

                if (!browsingText.overview.isNullOrBlank() && overviewText != null) {
                    Text(
                        text = overviewText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = sizing.bodyTextSize,
                            lineHeight = sizing.bodyLineHeight,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = sizing.overviewMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        progressEntry
            ?.takeIf { it.progressFraction > 0f && !it.isEffectivelyCompleted }
            ?.let { entry ->
                NuvioProgressBar(
                    progress = entry.progressFraction,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(sizing.imageWidth - 24.dp)
                        .padding(start = 12.dp, bottom = 10.dp),
                    height = 5.dp,
                    trackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.14f),
                    fillColor = MaterialTheme.colorScheme.primary,
                )
            }
    }
    }
}

private data class SeriesContentSizing(
    val seasonHeaderSize: androidx.compose.ui.unit.TextUnit,
    val seasonToggleTextSize: androidx.compose.ui.unit.TextUnit,
    val seasonChipGap: Dp,
    val seasonChipRadius: Dp,
    val seasonChipHorizontalPadding: Dp,
    val seasonChipVerticalPadding: Dp,
    val seasonChipTextSize: androidx.compose.ui.unit.TextUnit,
    val seasonPosterWidth: Dp,
    val seasonPosterHeight: Dp,
    val seasonPosterRadius: Dp,
    val cardHeight: Dp,
    val imageWidth: Dp,
    val cardGap: Dp,
    val contentHorizontalPadding: Dp,
    val contentVerticalPadding: Dp,
    val contentSpacing: Dp,
    val titleTextSize: androidx.compose.ui.unit.TextUnit,
    val titleLineHeight: androidx.compose.ui.unit.TextUnit,
    val titleMaxLines: Int,
    val bodyTextSize: androidx.compose.ui.unit.TextUnit,
    val bodyLineHeight: androidx.compose.ui.unit.TextUnit,
    val overviewMaxLines: Int,
    val metaTextSize: androidx.compose.ui.unit.TextUnit,
    val badgeTextSize: androidx.compose.ui.unit.TextUnit,
    val badgeRadius: Dp,
    val badgeHorizontalPadding: Dp,
    val badgeVerticalPadding: Dp,
)

private fun seriesContentSizing(maxWidthDp: Float): SeriesContentSizing =
    when {
        maxWidthDp >= 1440f -> SeriesContentSizing(
            seasonHeaderSize = 28.sp,
            seasonToggleTextSize = 16.sp,
            seasonChipGap = 20.dp,
            seasonChipRadius = 16.dp,
            seasonChipHorizontalPadding = 20.dp,
            seasonChipVerticalPadding = 16.dp,
            seasonChipTextSize = 16.sp,
            seasonPosterWidth = 140.dp,
            seasonPosterHeight = 210.dp,
            seasonPosterRadius = 16.dp,
            cardHeight = 200.dp,
            imageWidth = 200.dp,
            cardGap = 20.dp,
            contentHorizontalPadding = 20.dp,
            contentVerticalPadding = 18.dp,
            contentSpacing = 8.dp,
            titleTextSize = 18.sp,
            titleLineHeight = 24.sp,
            titleMaxLines = 3,
            bodyTextSize = 15.sp,
            bodyLineHeight = 22.sp,
            overviewMaxLines = 4,
            metaTextSize = 13.sp,
            badgeTextSize = 13.sp,
            badgeRadius = 6.dp,
            badgeHorizontalPadding = 8.dp,
            badgeVerticalPadding = 4.dp,
        )
        maxWidthDp >= 1024f -> SeriesContentSizing(
            seasonHeaderSize = 26.sp,
            seasonToggleTextSize = 15.sp,
            seasonChipGap = 18.dp,
            seasonChipRadius = 14.dp,
            seasonChipHorizontalPadding = 18.dp,
            seasonChipVerticalPadding = 14.dp,
            seasonChipTextSize = 15.sp,
            seasonPosterWidth = 130.dp,
            seasonPosterHeight = 195.dp,
            seasonPosterRadius = 14.dp,
            cardHeight = 180.dp,
            imageWidth = 180.dp,
            cardGap = 18.dp,
            contentHorizontalPadding = 18.dp,
            contentVerticalPadding = 16.dp,
            contentSpacing = 8.dp,
            titleTextSize = 17.sp,
            titleLineHeight = 22.sp,
            titleMaxLines = 3,
            bodyTextSize = 14.sp,
            bodyLineHeight = 20.sp,
            overviewMaxLines = 4,
            metaTextSize = 12.sp,
            badgeTextSize = 12.sp,
            badgeRadius = 5.dp,
            badgeHorizontalPadding = 7.dp,
            badgeVerticalPadding = 3.dp,
        )
        maxWidthDp >= 768f -> SeriesContentSizing(
            seasonHeaderSize = 24.sp,
            seasonToggleTextSize = 14.sp,
            seasonChipGap = 16.dp,
            seasonChipRadius = 12.dp,
            seasonChipHorizontalPadding = 16.dp,
            seasonChipVerticalPadding = 12.dp,
            seasonChipTextSize = 17.sp,
            seasonPosterWidth = 120.dp,
            seasonPosterHeight = 180.dp,
            seasonPosterRadius = 12.dp,
            cardHeight = 160.dp,
            imageWidth = 160.dp,
            cardGap = 16.dp,
            contentHorizontalPadding = 16.dp,
            contentVerticalPadding = 14.dp,
            contentSpacing = 6.dp,
            titleTextSize = 16.sp,
            titleLineHeight = 20.sp,
            titleMaxLines = 3,
            bodyTextSize = 14.sp,
            bodyLineHeight = 20.sp,
            overviewMaxLines = 3,
            metaTextSize = 12.sp,
            badgeTextSize = 11.sp,
            badgeRadius = 4.dp,
            badgeHorizontalPadding = 6.dp,
            badgeVerticalPadding = 2.dp,
        )
        else -> SeriesContentSizing(
            seasonHeaderSize = 18.sp,
            seasonToggleTextSize = 12.sp,
            seasonChipGap = 16.dp,
            seasonChipRadius = 12.dp,
            seasonChipHorizontalPadding = 16.dp,
            seasonChipVerticalPadding = 12.dp,
            seasonChipTextSize = 15.sp,
            seasonPosterWidth = 100.dp,
            seasonPosterHeight = 150.dp,
            seasonPosterRadius = 8.dp,
            cardHeight = 120.dp,
            imageWidth = 120.dp,
            cardGap = 16.dp,
            contentHorizontalPadding = 12.dp,
            contentVerticalPadding = 12.dp,
            contentSpacing = 4.dp,
            titleTextSize = 15.sp,
            titleLineHeight = 18.sp,
            titleMaxLines = 2,
            bodyTextSize = 13.sp,
            bodyLineHeight = 18.sp,
            overviewMaxLines = 2,
            metaTextSize = 12.sp,
            badgeTextSize = 11.sp,
            badgeRadius = 4.dp,
            badgeHorizontalPadding = 6.dp,
            badgeVerticalPadding = 2.dp,
        )
    }

private fun MetaVideo.episodeBadge(): String =
    when {
        episode != null || season != null ->
            localizedSeasonEpisodeCode(seasonNumber = season, episodeNumber = episode).orEmpty()
        else -> runBlocking { getString(Res.string.details_episode_badge_file) }
    }


@Composable
private fun NuvioAnimatedEpisodeWatchedBadges(
    isWatched: Boolean,
    isRewatched: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        NuvioAnimatedWatchedBadge(
            isVisible = isWatched,
            modifier = Modifier.align(Alignment.TopEnd),
        )
        if (isRewatched) {
            Text(
                text = "↻",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .background(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(50),
                    )
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
    }
}

private fun MetaVideo.seasonEpisodeKey(): Pair<Int, Int>? {
    val seasonNumber = season ?: return null
    val episodeNumber = episode ?: return null
    return seasonNumber to episodeNumber
}

private fun formatEpisodeRating(rating: Double): String {
    val roundedTenths = (rating * 10.0).roundToInt()
    val whole = roundedTenths / 10
    val tenth = (roundedTenths % 10).absoluteValue
    return "$whole.$tenth"
}

private class EpisodeImageState(
    val url: String?,
    val onError: (Any, Throwable) -> Unit,
)

internal fun episodeArtworkCandidates(thumbnail: String?, fallbackImages: List<String?>): List<String> =
    buildList {
        thumbnail?.takeIf(String::isNotBlank)?.let(::add)
        for (image in fallbackImages) {
            if (!image.isNullOrBlank() && image !in this) add(image)
        }
    }

internal fun nextEpisodeArtworkIndex(
    candidates: List<String>, currentIndex: Int, failedIndex: Int, requestData: Any, error: Throwable,
): Int = if (error !is CancellationException && currentIndex == failedIndex &&
    candidates.getOrNull(failedIndex) == requestData
) {
    currentIndex + 1
} else currentIndex

@Composable
private fun rememberEpisodeImageState(thumbnail: String?, fallbackImages: List<String?>): EpisodeImageState {
    val candidates = remember(thumbnail, fallbackImages) { episodeArtworkCandidates(thumbnail, fallbackImages) }
    var candidateIndex by remember(candidates) { mutableStateOf(0) }
    val requestedIndex = candidateIndex
    return EpisodeImageState(candidates.getOrNull(requestedIndex)) { requestData, error ->
        // Coil may deliver a result through an updated listener. Match its actual request data.
        candidateIndex = nextEpisodeArtworkIndex(candidates, candidateIndex, requestedIndex, requestData, error)
    }
}


private const val DETAIL_SEASON_CHIP_CONTENT_TYPE = "detail_season_chip"
private const val DETAIL_SEASON_POSTER_CONTENT_TYPE = "detail_season_poster"
private const val DETAIL_EPISODE_CARD_CONTENT_TYPE = "detail_episode_card"
