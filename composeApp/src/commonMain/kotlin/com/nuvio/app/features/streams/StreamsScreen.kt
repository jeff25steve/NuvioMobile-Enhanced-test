package com.nuvio.app.features.streams

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.LocalOnBackdrop
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSearchField
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.shouldDrawNuvioInputFieldOutline
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.backdropControlColor
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.collectCurrentMetaDetailsUiState
import com.nuvio.app.features.details.parseRuntimeMinutes
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.shimmer
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.centeredVerticalBarPadding
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.servers.serverDownloadMessage
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.navigation.LocalUseNativeNavigation
import com.nuvio.app.navigation.LocalNativeNavigationBarHidden
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.details.metadataOwnershipChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassBackdropReady
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.ui.glass.liquidGlassIconTint
import com.nuvio.app.core.ui.NuvioTokens
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.i18n.localizedEpisodeTitle

// ---------------------------------------------------------------------------
// Streams Screen
// ---------------------------------------------------------------------------

@Composable
fun StreamsScreen(
    type: String,
    videoId: String,
    parentMetaId: String,
    parentMetaType: String,
    title: String,
    logo: String? = null,
    poster: String? = null,
    background: String? = null,
    seasonNumber: Int? = null,
    episodeNumber: Int? = null,
    episodeTitle: String? = null,
    episodeThumbnail: String? = null,
    episodeOverview: String? = null,
    resumePositionMs: Long? = null,
    resumeProgressFraction: Float? = null,
    manualSelection: Boolean = false,
    startFromBeginning: Boolean = false,
    showLoadingScreen: Boolean = false,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit = { _, _, _ -> },
    onStreamActionOpen: (
        stream: StreamItem,
        openExternally: Boolean,
        resumePositionMs: Long?,
        resumeProgressFraction: Float?,
    ) -> Unit = { _, _, _, _ -> },
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val useNativeNavigation = LocalUseNativeNavigation.current
    val nativeNavigationBarHidden = LocalNativeNavigationBarHidden.current
    val uiState by StreamsRepository.uiState.collectAsStateWithLifecycle()
    val metaDetailsUiState = collectCurrentMetaDetailsUiState()
    val streamDisplaySettings by remember {
        StreamBadgeSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val playerSettings by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val debridSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchProgressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val metaScreenSettings by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    remember {
        DownloadsRepository.ensureLoaded()
    }
    val isEpisode = seasonNumber != null && episodeNumber != null
    val runtimeMinutes = remember(
        metaDetailsUiState.meta,
        parentMetaId,
        parentMetaType,
        videoId,
        seasonNumber,
        episodeNumber,
        isEpisode,
    ) {
        val currentMeta = metaDetailsUiState.meta?.takeIf { meta ->
            meta.id == parentMetaId && meta.type.equals(parentMetaType, ignoreCase = true)
        }
        if (isEpisode) {
            currentMeta?.videos?.firstOrNull { it.id == videoId }?.runtime
                ?: currentMeta?.videos?.firstOrNull {
                    it.season == seasonNumber && it.episode == episodeNumber
                }?.runtime
        } else {
            parseRuntimeMinutes(currentMeta?.runtime)
        }
    }
    val clipboardManager = LocalClipboardManager.current
    val streamLinkCopiedText = stringResource(Res.string.streams_link_copied)
    val downloadedProviderLabel = stringResource(Res.string.provider_downloaded)
    val noDirectStreamLinkText = stringResource(Res.string.streams_no_direct_link)
    var streamActionsTarget by remember(videoId) { mutableStateOf<StreamItem?>(null, referentialEqualityPolicy()) }
    val screenActive = LocalScreenActive.current
    val currentScreenActive by rememberUpdatedState(screenActive)
    val technicalRequestToken = remember(type, videoId, seasonNumber, episodeNumber, manualSelection) {
        StreamsRepository.requestToken(type, videoId, seasonNumber, episodeNumber, manualSelection)
    }
    // A route may be retained while account/profile state changes. Never
    // recapture replacement ownership for an already displayed source row.
    val technicalRouteIdentity = remember(technicalRequestToken, parentMetaId, parentMetaType) {
        listOf(technicalRequestToken, parentMetaId, parentMetaType)
    }
    val technicalRouteOwner = remember(technicalRouteIdentity) { captureMetadataAccessOwner() }
    val technicalLifetime = rememberStreamTechnicalCopyLifetime(technicalRouteIdentity)
    var technicalCopySelection by remember(technicalLifetime, technicalRouteOwner?.key) {
        mutableStateOf<StreamTechnicalCopySelection?>(null)
    }
    val openStreamActions: (StreamItem) -> Unit = { stream ->
        streamActionsTarget = stream
        technicalCopySelection = captureStreamTechnicalCopySelection(
            stream, technicalRouteOwner, technicalLifetime, technicalRequestToken, StreamsRepository.uiState.value,
            screenActive = currentScreenActive,
        )
    }
    val selectedTechnicalCopy = technicalCopySelection
    val canCopyMediaInfo = selectedTechnicalCopy?.isCurrent(uiState, streamActionsTarget, screenActive) == true
    LaunchedEffect(selectedTechnicalCopy, canCopyMediaInfo) {
        if (selectedTechnicalCopy != null && !canCopyMediaInfo && technicalCopySelection === selectedTechnicalCopy) {
            technicalCopySelection = null
        }
    }
    LaunchedEffect(selectedTechnicalCopy) {
        if (selectedTechnicalCopy == null) return@LaunchedEffect
        metadataOwnershipChanges().collect {
            if (technicalCopySelection === selectedTechnicalCopy &&
                !selectedTechnicalCopy.isCurrent(StreamsRepository.uiState.value, streamActionsTarget, currentScreenActive)
            ) technicalCopySelection = null
        }
    }
    val technicalCopyText = if (canCopyMediaInfo && selectedTechnicalCopy != null) {
        selectedTechnicalCopy.info.clipboardText(
            heading = stringResource(Res.string.streams_media_info_source_hints),
            declaredSize = selectedTechnicalCopy.info.declaredBytes?.let {
                stringResource(Res.string.streams_media_info_declared_bytes, it)
            },
        )
    } else null
    val mediaInfoCopiedText = stringResource(Res.string.streams_media_info_copied)
    val mediaInfoCopyFailedText = stringResource(Res.string.streams_media_info_copy_failed)
    var streamSearchQuery by rememberSaveable(videoId) { mutableStateOf("") }
    val downloadScope = rememberCoroutineScope()
    var preferredFilterApplied by remember(videoId) { mutableStateOf(false) }
    val episodeProgress = watchProgressUiState.progressForVideo(
        videoId = videoId,
        parentMetaId = parentMetaId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
    )
    val storedProgress = if (startFromBeginning) {
        null
    } else {
        episodeProgress
    }
    val resumeState = resolveStreamResumeState(
        progress = episodeProgress,
        initialPositionMs = resumePositionMs,
        initialProgressFraction = resumeProgressFraction,
        startFromBeginning = startFromBeginning,
    )
    val effectiveResumePositionMs = resumeState.positionMs
    val effectiveResumeProgressFraction = resumeState.progressFraction

    LaunchedEffect(type, videoId, seasonNumber, episodeNumber, manualSelection) {
        MetaDetailsRepository.trimCachedMetadata()
        StreamsRepository.load(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = seasonNumber,
            episode = episodeNumber,
            manualSelection = manualSelection,
            downloadedProviderLabel = downloadedProviderLabel,
            runtimeMinutes = runtimeMinutes,
        )
    }

    LaunchedEffect(uiState.groups, storedProgress?.providerAddonId, preferredFilterApplied) {
        if (preferredFilterApplied) return@LaunchedEffect
        val preferredAddonId = storedProgress?.providerAddonId ?: return@LaunchedEffect
        if (uiState.groups.any { it.addonId == preferredAddonId }) {
            StreamsRepository.selectFilter(preferredAddonId)
            preferredFilterApplied = true
        }
    }

    val heroArtwork = episodeThumbnail?.takeIf { isEpisode && it.isNotBlank() }
        ?: background?.takeIf { it.isNotBlank() }
        ?: poster?.takeIf { it.isNotBlank() }
    val isEpisodeWatched = episodeProgress?.isEffectivelyCompleted == true || watchedItemKeys(
        type = parentMetaType,
        id = parentMetaId,
        season = seasonNumber,
        episode = episodeNumber,
    ).any(watchedUiState.watchedKeys::contains)
    val blurEpisodeThumbnail = metaScreenSettings.blurUnwatchedEpisodes &&
        isEpisode &&
        !isEpisodeWatched &&
        !episodeThumbnail.isNullOrBlank()
    val reloadStreams: () -> Unit = {
        StreamsRepository.reload(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = seasonNumber,
            episode = episodeNumber,
            manualSelection = manualSelection,
            downloadedProviderLabel = downloadedProviderLabel,
            runtimeMinutes = runtimeMinutes,
        )
    }

    val startStreamDownload: (StreamItem) -> Unit = { stream ->
        suspend fun enqueueDownload(downloadStream: StreamItem) {
            val result = DownloadsRepository.enqueueFromStream(
                contentType = type,
                videoId = videoId,
                parentMetaId = parentMetaId,
                parentMetaType = parentMetaType,
                title = title,
                logo = logo,
                poster = poster,
                background = background,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                episodeThumbnail = episodeThumbnail,
                stream = downloadStream,
                episodeOverview = episodeOverview,
            )
            NuvioToastController.show(result.toastMessage())
        }
        if (stream.needsServerPreparation) {
            downloadScope.launch {
                val prepared = try {
                    ServerStreams.prepareDownload(stream)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    NuvioToastController.show(error.serverDownloadMessage())
                    return@launch
                }
                enqueueDownload(prepared)
            }
        } else if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)) {
            downloadScope.launch {
                val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(
                    stream = stream,
                    season = seasonNumber,
                    episode = episodeNumber,
                )
                when (resolved) {
                    is DirectDebridPlayableResult.Success -> enqueueDownload(resolved.stream)
                    else -> resolved.toastMessage()?.let { NuvioToastController.show(it) }
                }
            }
        } else {
            downloadScope.launch {
                enqueueDownload(stream)
            }
        }
    }

    if (showLoadingScreen) return

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isTabletLayout = maxWidth >= 768.dp

        if (isTabletLayout) {
            TabletStreamsLayout(
                isEpisode = isEpisode,
                runtimeMinutes = runtimeMinutes,
                showSearchField = streamDisplaySettings.showStreamSearch,
                searchQuery = streamSearchQuery,
                onSearchQueryChange = { streamSearchQuery = it },
                title = title,
                logo = logo,
                poster = poster,
                background = background,
                episodeThumbnail = episodeThumbnail,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                uiState = uiState,
                debridEnabled = debridSettings.canResolvePlayableLinks,
                appendInstantServiceToDefaultName = debridSettings.canResolvePlayableLinks && !debridSettings.hasCustomStreamFormatting,
                resumePositionMs = effectiveResumePositionMs,
                resumeProgressFraction = effectiveResumeProgressFraction,
                onStreamSelected = onStreamSelected,
                onStreamLongPress = openStreamActions,
                onRefresh = reloadStreams,
                backgroundMode = streamDisplaySettings.backgroundMode,
            )
        } else {
            MobileStreamsLayout(
                isEpisode = isEpisode,
                runtimeMinutes = runtimeMinutes,
                showSearchField = streamDisplaySettings.showStreamSearch,
                searchQuery = streamSearchQuery,
                onSearchQueryChange = { streamSearchQuery = it },
                backgroundMode = streamDisplaySettings.backgroundMode,
                title = title,
                logo = logo,
                heroArtwork = heroArtwork,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                blurEpisodeThumbnail = blurEpisodeThumbnail,
                uiState = uiState,
                debridEnabled = debridSettings.canResolvePlayableLinks,
                appendInstantServiceToDefaultName = debridSettings.canResolvePlayableLinks && !debridSettings.hasCustomStreamFormatting,
                resumePositionMs = effectiveResumePositionMs,
                resumeProgressFraction = effectiveResumeProgressFraction,
                onStreamSelected = onStreamSelected,
                onStreamLongPress = openStreamActions,
                onRefresh = reloadStreams,
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(LocalVerticalBarPadding.current)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(
                    start = 12.dp,
                    top = if (useNativeNavigation && !nativeNavigationBarHidden) 52.dp else 8.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NuvioBackButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp),
                containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.45f),
                contentColor = MaterialTheme.colorScheme.onBackground,
            )
        }

        StreamActionsSheet(
            stream = streamActionsTarget,
            externalPlayerEnabled = playerSettings.externalPlayerEnabled,
            onDismiss = {
                streamActionsTarget = null
                technicalCopySelection = null
            },
            onCopyMediaInfo = if (technicalCopyText != null && selectedTechnicalCopy != null) {
                {
                    if (technicalCopySelection !== selectedTechnicalCopy ||
                        !selectedTechnicalCopy.isCurrent(
                            StreamsRepository.uiState.value, streamActionsTarget, currentScreenActive,
                        )
                    ) {
                        false
                    } else {
                        val copied = runCatching {
                            clipboardManager.setText(AnnotatedString(technicalCopyText))
                        }.isSuccess
                        NuvioToastController.show(if (copied) mediaInfoCopiedText else mediaInfoCopyFailedText)
                        copied
                    }
                }
            } else null,
            onCopyLink = { stream ->
                val directUrl = stream.playableDirectUrl ?: stream.externalOpenUrl
                if (!directUrl.isNullOrBlank()) {
                    clipboardManager.setText(AnnotatedString(directUrl))
                    NuvioToastController.show(streamLinkCopiedText)
                } else if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)) {
                    downloadScope.launch {
                        val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(
                            stream = stream,
                            season = seasonNumber,
                            episode = episodeNumber,
                        )
                        when (resolved) {
                            is DirectDebridPlayableResult.Success -> {
                                val resolvedUrl = resolved.stream.playableDirectUrl
                                if (!resolvedUrl.isNullOrBlank()) {
                                    clipboardManager.setText(AnnotatedString(resolvedUrl))
                                    NuvioToastController.show(streamLinkCopiedText)
                                } else {
                                    NuvioToastController.show(noDirectStreamLinkText)
                                }
                            }
                            else -> {
                                val message = resolved.toastMessage()
                                if (message != null) {
                                    NuvioToastController.show(message)
                                }
                            }
                        }
                    }
                } else {
                    NuvioToastController.show(noDirectStreamLinkText)
                }
            },
            onDownload = startStreamDownload,
            onOpen = { stream, openExternally ->
                onStreamActionOpen(
                    stream,
                    openExternally,
                    effectiveResumePositionMs,
                    effectiveResumeProgressFraction,
                )
            },
        )
    }
}

@Composable
private fun MobileStreamsLayout(
    isEpisode: Boolean,
    runtimeMinutes: Int?,
    showSearchField: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    backgroundMode: StreamBackgroundMode,
    title: String,
    logo: String?,
    heroArtwork: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    blurEpisodeThumbnail: Boolean,
    uiState: StreamsUiState,
    debridEnabled: Boolean,
    appendInstantServiceToDefaultName: Boolean,
    resumePositionMs: Long?,
    resumeProgressFraction: Float?,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit,
    onStreamLongPress: (StreamItem) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cinematic = backgroundMode == StreamBackgroundMode.Cinematic && heroArtwork != null
    val streamsGlassBackdrop = rememberNuvioBackdrop()
    Box(modifier = modifier.fillMaxSize()) {
        if (cinematic) {
            ArtworkBackdrop(
                image = rememberArtworkBackdrop(heroArtwork),
                modifier = Modifier.nuvioBackdropSource(streamsGlassBackdrop),
                scrim = SolidColor(Color.Black.copy(alpha = if (isEpisode) 0.48f else 0.36f)),
            )
        }

        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides if (cinematic) streamsGlassBackdrop else null,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (isEpisode && seasonNumber != null && episodeNumber != null) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        EpisodeHeaderArtwork(
                            imageUrl = heroArtwork,
                            blurred = blurEpisodeThumbnail,
                            modifier = Modifier.matchParentSize(),
                        )
                        EpisodeHeroBlock(
                            seasonNumber = seasonNumber,
                            episodeNumber = episodeNumber,
                            episodeTitle = episodeTitle ?: title,
                            showTitle = title,
                        )
                    }
                } else {
                    MovieHeroBlock(
                        title = title,
                        logo = logo,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    if ((resumePositionMs != null && resumePositionMs > 0L) || (resumeProgressFraction != null && resumeProgressFraction > 0f)) {
                        ResumeBanner(
                            positionMs = resumePositionMs,
                            progressFraction = resumeProgressFraction,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    ProviderFilterRow(
                        groups = uiState.groups,
                        selectedFilter = uiState.selectedFilter,
                        onFilterSelected = { addonId -> StreamsRepository.selectFilter(addonId) },
                        onRefresh = onRefresh,
                    )
                    val listUiState = rememberStreamSearchResult(uiState, searchQuery, showSearchField)
                    val smartStreams = rememberSmartStreams(
                        listState = listUiState.uiState,
                        allState = uiState,
                        debridEnabled = debridEnabled,
                        isEpisode = isEpisode,
                        runtimeMinutes = runtimeMinutes,
                    )
                    SmartStreamControls(
                        state = smartStreams,
                        onPlay = { stream -> onStreamSelected(stream, resumePositionMs, resumeProgressFraction) },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )

                    if (showSearchField) {
                        StreamSearchField(
                            query = searchQuery,
                            onQueryChange = onSearchQueryChange,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }

                    if (listUiState.isEmptyBecauseOfSearch) {
                        StreamSearchEmptyBlock(modifier = Modifier.weight(1f))
                        return@Column
                    }
                    if (smartStreams.result?.emptyBecauseOfFilters == true) {
                        SmartFiltersEmptyBlock(modifier = Modifier.weight(1f))
                        return@Column
                    }

                    StreamList(
                        uiState = smartStreams.result?.listState ?: listUiState.uiState,
                        smartStreams = smartStreams.result?.sortedStreams,
                        bestStream = smartStreams.result?.best?.stream,
                        debridEnabled = debridEnabled,
                        appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                        onStreamSelected = onStreamSelected,
                        onStreamLongPress = onStreamLongPress,
                        resumePositionMs = resumePositionMs,
                        resumeProgressFraction = resumeProgressFraction,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

internal data class StreamResumeState(
    val positionMs: Long? = null,
    val progressFraction: Float? = null,
)

internal fun resolveStreamResumeState(
    progress: WatchProgressEntry?,
    initialPositionMs: Long?,
    initialProgressFraction: Float?,
    startFromBeginning: Boolean,
): StreamResumeState {
    if (startFromBeginning || progress?.isResumable == false) return StreamResumeState()
    val fraction = (if (progress != null) progress.progressPercent?.div(100f) else initialProgressFraction)
        ?.takeIf { it > 0f }?.coerceIn(0f, 1f)
    val position = if (fraction != null) null
        else (progress?.lastPositionMs ?: initialPositionMs)?.takeIf { it > 0L }
    return StreamResumeState(positionMs = position, progressFraction = fraction)
}

@Composable
internal fun ResumeBanner(
    positionMs: Long?,
    progressFraction: Float? = null,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
) {
    val resumeText = when {
        progressFraction != null && progressFraction > 0f -> stringResource(
            Res.string.streams_resume_from_percent,
            (progressFraction * 100f).roundToInt(),
        )
        positionMs != null && positionMs > 0L -> stringResource(
            Res.string.streams_resume_from_time,
            positionMs.toPlaybackClock(),
        )
        else -> null
    } ?: return

    val defaultShape = RoundedCornerShape(18.dp)
    val glassAllowed = isLiquidGlassSurfaceEffectivelyEnabled(
        LiquidGlassSurface.STREAM_SELECTION,
        preview = preview,
        platformSupported = isLiquidGlassSupported(),
    )
    val shape = if (glassAllowed) {
        liquidGlassShape(LiquidGlassSurface.STREAM_SELECTION, defaultShape, preview = preview)
    } else {
        defaultShape
    }
    val fallback = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    LiquidGlassTextContrastScope(enabled = glassAllowed) {
    Box(
        modifier = modifier
            .then(
                if (glassAllowed) {
                    Modifier
                        .clip(shape)
                        .liquidGlassForSurface(
                            surface = LiquidGlassSurface.STREAM_SELECTION,
                            shape = shape,
                            tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.38f),
                            fallback = fallback,
                            blurRadius = 14.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 12.dp,
                            preview = preview,
                        )
                } else {
                    Modifier.clip(shape).background(fallback, shape)
                },
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = resumeText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
    }
    }
}

// ---------------------------------------------------------------------------
// Movie Hero
// ---------------------------------------------------------------------------

@Composable
private fun MovieHeroBlock(
    title: String,
    logo: String?,
    modifier: Modifier = Modifier,
) {
    var logoLoadError by remember(logo) { mutableStateOf(false) }
    val logoUrl = logo?.takeIf { it.isNotBlank() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(centeredVerticalBarPadding())
            .height(140.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
        contentAlignment = Alignment.Center,
    ) {
        if (logoUrl != null && !logoLoadError) {
            AsyncImage(
                model = logoUrl,
                contentDescription = title,
                modifier = Modifier
                    .height(80.dp)
                    .fillMaxWidth(0.85f),
                contentScale = ContentScale.Fit,
                onError = { logoLoadError = true },
            )
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.5).sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

@Composable
private fun EpisodeHeaderArtwork(
    imageUrl: String?,
    blurred: Boolean,
    modifier: Modifier,
) {
    Box(
        modifier = modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Black,
                        0.45f to Color.Black,
                        0.65f to Color.Black.copy(alpha = 0.8f),
                        0.8f to Color.Black.copy(alpha = 0.45f),
                        0.92f to Color.Black.copy(alpha = 0.15f),
                        1.0f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (blurred) Modifier.blur(18.dp) else Modifier),
                contentScale = ContentScale.Crop,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.1f)),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.5f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.42f),
                    ),
                ),
        )
    }
}

@Composable
private fun EpisodeHeroBlock(
    seasonNumber: Int,
    episodeNumber: Int,
    episodeTitle: String,
    showTitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(LocalVerticalBarPadding.current)
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(
            text = stringResource(Res.string.streams_episode_badge, seasonNumber, episodeNumber),
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = localizedEpisodeTitle(episodeTitle, episodeNumber) ?: episodeTitle,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = showTitle,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------------------
// Stream List
// ---------------------------------------------------------------------------

@Composable
internal fun StreamList(
    uiState: StreamsUiState,
    debridEnabled: Boolean,
    appendInstantServiceToDefaultName: Boolean,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit,
    onStreamLongPress: (StreamItem) -> Unit,
    resumePositionMs: Long?,
    resumeProgressFraction: Float?,
    modifier: Modifier = Modifier,
    smartStreams: List<StreamItem>? = null,
    bestStream: StreamItem? = null,
    header: (@Composable () -> Unit)? = null,
) {
    val filteredGroups = uiState.filteredGroups
    val hasGroups = filteredGroups.isNotEmpty()
    val hasAnyStreams = filteredGroups.any { it.streams.isNotEmpty() }
    val anyLoading = filteredGroups.any { it.isLoading }
    val torrentNotSupportedText = stringResource(Res.string.streams_torrent_not_supported)
    val fetchingText = stringResource(Res.string.streams_fetching)
    val findingStreamsText = stringResource(Res.string.streams_finding_streams)
    val checkingMoreAddonsText = stringResource(Res.string.streams_checking_more_addons)
    val formatStreamSize = rememberStreamSizeLabelFormat()
    val sharedStream = LocalSharedStream.current
    val streamBadgeSettings by remember {
        StreamBadgeSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val pinnedSourceIds by rememberPinnedStreamSourceIds()
    val pinnedFirst = remember { PinnedStreamGroupingCache() }
        .get(filteredGroups, pinnedSourceIds, hasSmartStreams = smartStreams != null)

    val listState = rememberLazyListState()
    // As on TV, picking another addon filter starts at the top of its results. Only a change of
    // filter does it, so the position kept when coming back from the player stays.
    var shownFilter by remember { mutableStateOf(uiState.selectedFilter) }
    LaunchedEffect(uiState.selectedFilter) {
        if (uiState.selectedFilter == shownFilter) return@LaunchedEffect
        shownFilter = uiState.selectedFilter
        listState.scrollToItem(0)
    }

    CompositionLocalProvider(LocalStreamSizeLabelFormat provides formatStreamSize) {
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            horizontal = 12.dp,
            vertical = 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        header?.let { listHeader ->
            item(key = "list_header", contentType = "list_header") { listHeader() }
        }
        sharedStream?.let { shared ->
            item(key = "shared_stream", contentType = STREAM_SHARED_CONTENT_TYPE) {
                Column {
                    StreamSectionHeader(
                        group = AddonStreamGroup(
                            addonName = shared.label,
                            addonId = "party-shared-stream",
                            streams = emptyList(),
                        ),
                        fetchingText = fetchingText,
                    )
                    StreamCard(
                        stream = shared.stream,
                        enabled = true,
                        appendInstantServiceToDefaultName = false,
                        showFileSizeBadges = streamBadgeSettings.showFileSizeBadges,
                        showAddonLogo = streamBadgeSettings.showAddonLogo,
                        badgePlacement = streamBadgeSettings.badgePlacement,
                        onClick = { onStreamSelected(shared.stream, resumePositionMs, resumeProgressFraction) },
                        outlined = true,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
        }
        when {
            hasGroups && anyLoading && !hasAnyStreams -> {
                item(key = "loading_state", contentType = STREAM_LOADING_STATE_CONTENT_TYPE) {
                    LoadingStateBlock(findingStreamsText = findingStreamsText)
                }
            }

            !hasAnyStreams && !uiState.isAnyLoading -> {
                if (sharedStream == null) {
                    item(key = "empty_state", contentType = STREAM_EMPTY_STATE_CONTENT_TYPE) {
                        EmptyStateBlock(reason = uiState.emptyStateReason)
                    }
                }
            }

            else -> {
                pinnedFirst.pinnedGroups.forEachIndexed { pinnedIndex, section ->
                    val group = section.group
                    streamSection(
                        sectionKey = "pinned:" + streamSectionRenderKey(groupIndex = pinnedIndex, group = group),
                        group = group,
                        sourceGroups = section.sources,
                        showHeader = true,
                        debridEnabled = debridEnabled,
                        appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                        showFileSizeBadges = streamBadgeSettings.showFileSizeBadges,
                        showAddonLogo = streamBadgeSettings.showAddonLogo,
                        badgePlacement = streamBadgeSettings.badgePlacement,
                        torrentNotSupportedText = torrentNotSupportedText,
                        fetchingText = fetchingText,
                        onStreamSelected = onStreamSelected,
                        onStreamLongPress = onStreamLongPress,
                        resumePositionMs = resumePositionMs,
                        resumeProgressFraction = resumeProgressFraction,
                    )
                }
                pinnedFirst.remainingGroups.forEachIndexed { groupIndex, section ->
                    val group = section.group
                    streamSection(
                        sectionKey = streamSectionRenderKey(groupIndex = groupIndex, group = group),
                        group = group,
                        sourceGroups = section.sources,
                        showHeader = uiState.selectedFilter == null,
                        debridEnabled = debridEnabled,
                        appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                        showFileSizeBadges = streamBadgeSettings.showFileSizeBadges,
                        showAddonLogo = streamBadgeSettings.showAddonLogo,
                        badgePlacement = streamBadgeSettings.badgePlacement,
                        torrentNotSupportedText = torrentNotSupportedText,
                        fetchingText = fetchingText,
                        onStreamSelected = onStreamSelected,
                        onStreamLongPress = onStreamLongPress,
                        resumePositionMs = resumePositionMs,
                        resumeProgressFraction = resumeProgressFraction,
                    )
                }
                if (smartStreams != null) {
                    smartSortedStreamSection(
                        streams = smartStreams,
                        bestStream = bestStream,
                        debridEnabled = debridEnabled,
                        appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                        showFileSizeBadges = streamBadgeSettings.showFileSizeBadges,
                        showAddonLogo = streamBadgeSettings.showAddonLogo,
                        badgePlacement = streamBadgeSettings.badgePlacement,
                        torrentNotSupportedText = torrentNotSupportedText,
                        onStreamSelected = onStreamSelected,
                        onStreamLongPress = onStreamLongPress,
                        resumePositionMs = resumePositionMs,
                        resumeProgressFraction = resumeProgressFraction,
                    )
                }
                if (anyLoading) {
                    item(key = "loading_footer", contentType = STREAM_LOADING_FOOTER_CONTENT_TYPE) {
                        FooterLoadingBlock(checkingMoreAddonsText = checkingMoreAddonsText)
                    }
                }
                item(key = "bottom_spacer", contentType = STREAM_BOTTOM_SPACER_CONTENT_TYPE) {
                    Spacer(modifier = Modifier.height(nuvioSafeBottomPadding(80.dp)))
                }
            }
        }
    }
    }
}

private fun LazyListScope.streamSection(
    sectionKey: String,
    group: AddonStreamGroup,
    sourceGroups: StreamSourceGroups,
    showHeader: Boolean,
    debridEnabled: Boolean,
    appendInstantServiceToDefaultName: Boolean,
    showFileSizeBadges: Boolean,
    showAddonLogo: Boolean,
    badgePlacement: StreamBadgePlacement,
    torrentNotSupportedText: String,
    fetchingText: String,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit,
    onStreamLongPress: (StreamItem) -> Unit,
    resumePositionMs: Long?,
    resumeProgressFraction: Float?,
) {
    if (group.streams.isEmpty() && !group.isLoading) return

    if (showHeader) {
        item(key = "header_$sectionKey", contentType = STREAM_GROUP_HEADER_CONTENT_TYPE) {
            StreamSectionHeader(
                group = group,
                fetchingText = fetchingText,
            )
        }
    }

    val streamsBySource = sourceGroups.streamsBySource
    val sortedSources = sourceGroups.sortedSourceNames
    val showSourceHeaders = sortedSources.size > 1

    sortedSources.forEachIndexed { sourceIndex, sourceName ->
        val sourceStreams = streamsBySource[sourceName].orEmpty()
        if (showSourceHeaders) {
            item(key = "source_${sectionKey}_$sourceIndex", contentType = STREAM_SOURCE_HEADER_CONTENT_TYPE) {
                StreamSourceHeader(
                    sourceName = sourceName,
                    pinTarget = PinTarget(
                        key = PinnedStreamSourcesRepository.sourceKeyFor(
                            addonId = group.addonId,
                            sourceName = sourceStreams.firstOrNull()?.sourceName,
                        ),
                        label = sourceName,
                    ).takeIf {
                        sourceStreams.none { stream ->
                            stream.isAddonDebridCandidate && stream.isDirectDebridStream
                        }
                    },
                )
            }
        }

        itemsIndexed(
            items = sourceStreams,
            key = { index, stream ->
                streamCardRenderKey(
                    sectionKey = sectionKey,
                    sourceIndex = sourceIndex,
                    itemIndex = index,
                    stream = stream,
                )
            },
            contentType = { _, _ -> STREAM_CARD_CONTENT_TYPE },
        ) { _, stream ->
            val isDownloaded = stream.isLocalDownload
            val isSelectable = stream.isSelectableForPlayback(debridEnabled)
            val isUnsupportedTorrentStream =
                stream.needsLocalDebridResolve &&
                    !AppFeaturePolicy.p2pEnabled &&
                    !(debridEnabled && stream.isAddonDebridCandidate)
            StreamCard(
                stream = stream,
                enabled = isSelectable || isUnsupportedTorrentStream || isDownloaded,
                appendInstantServiceToDefaultName = appendInstantServiceToDefaultName,
                showFileSizeBadges = showFileSizeBadges,
                showAddonLogo = showAddonLogo,
                badgePlacement = badgePlacement,
                isCurrent = isDownloaded,
                currentLabel = if (isDownloaded) stringResource(Res.string.provider_downloaded) else null,
                outlined = isDownloaded,
                onClick = {
                    if (isSelectable || isDownloaded) {
                        onStreamSelected(stream, resumePositionMs, resumeProgressFraction)
                    } else if (isUnsupportedTorrentStream) {
                        NuvioToastController.show(torrentNotSupportedText)
                    }
                },
                onLongClick = {
                    if (stream.playableDirectUrl != null || stream.shouldOpenExternally || stream.isAddonDebridCandidate) {
                        onStreamLongPress(stream)
                    }
                },
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

internal fun streamSectionRenderKey(
    groupIndex: Int,
    group: AddonStreamGroup,
): String = "$groupIndex:${group.addonId}"

internal fun streamCardRenderKey(
    sectionKey: String,
    sourceIndex: Int,
    itemIndex: Int,
    stream: StreamItem,
): String = buildString {
    append(sectionKey)
    append(':')
    append(sourceIndex)
    append(':')
    append(itemIndex)
    append(':')
    append(stream.url ?: stream.infoHash ?: stream.clientResolve?.infoHash ?: stream.streamLabel)
    stream.externalUrl?.let {
        append(':')
        append(it)
    }
}

// ---------------------------------------------------------------------------
// Stream Section Header
// ---------------------------------------------------------------------------

@Composable
private fun StreamSectionHeader(
    group: AddonStreamGroup,
    fetchingText: String,
    modifier: Modifier = Modifier,
) {
    val isLoading = group.isLoading
    val pinnedSourceIds by rememberPinnedStreamSourceIds()
    val pinTarget = remember(group) { group.soleSourcePin() }
    val isPinned = pinTarget?.key in pinnedSourceIds
    var pinSheetVisible by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = { if (pinTarget != null) pinSheetVisible = true },
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isPinned) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = stringResource(Res.string.streams_pinned_source),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = group.displayName(),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.9f),
            )
        }
        AnimatedVisibility(visible = isLoading, enter = fadeIn(), exit = fadeOut()) {
            Text(
                text = fetchingText,
                modifier = Modifier.shimmer(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }

    StreamSourcePinSheet(
        target = pinTarget?.takeIf { pinSheetVisible },
        onDismiss = { pinSheetVisible = false },
    )
}

@Composable
private fun StreamSourceHeader(
    sourceName: String,
    pinTarget: PinTarget? = null,
    modifier: Modifier = Modifier,
) {
    val pinnedSourceIds by rememberPinnedStreamSourceIds()
    val isPinned = pinTarget?.key in pinnedSourceIds
    var pinSheetVisible by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = { if (pinTarget != null) pinSheetVisible = true },
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isPinned) {
            Icon(
                imageVector = Icons.Rounded.PushPin,
                contentDescription = stringResource(Res.string.streams_pinned_source),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(12.dp),
            )
        }
        Text(
            text = sourceName,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    StreamSourcePinSheet(
        target = pinTarget?.takeIf { pinSheetVisible },
        onDismiss = { pinSheetVisible = false },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamActionsSheet(
    stream: StreamItem?,
    externalPlayerEnabled: Boolean,
    onDismiss: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onCopyMediaInfo: (() -> Boolean)?,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    if (stream == null) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    NuvioModalBottomSheet(
        onDismissRequest = {
            coroutineScope.launch {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            }
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = nuvioSafeBottomPadding(16.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stream.streamLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                stream.streamSubtitle
                    ?.takeIf { it.isNotBlank() }
                    ?.let { subtitle ->
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
            }

            if (stream.addonId.isNotBlank() && !stream.isDirectDebridStream) {
                val pinnedSourceIds by rememberPinnedStreamSourceIds()
                val sourceKey = PinnedStreamSourcesRepository.sourceKeyFor(stream)
                val isPinned = sourceKey in pinnedSourceIds
                NuvioBottomSheetDivider()
                NuvioBottomSheetActionRow(
                    icon = Icons.Rounded.PushPin,
                    title = stringResource(
                        if (isPinned) Res.string.streams_unpin_source else Res.string.streams_pin_source,
                    ),
                    onClick = {
                        PinnedStreamSourcesRepository.setPinned(sourceKey, !isPinned)
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }

            NuvioBottomSheetDivider()
            NuvioBottomSheetActionRow(
                icon = Icons.Rounded.ContentCopy,
                title = stringResource(Res.string.streams_copy_link),
                onClick = {
                    onCopyLink(stream)
                    coroutineScope.launch {
                        dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                    }
                },
            )
            StreamTechnicalCopyAction(onCopyMediaInfo?.let { copy ->
                {
                    if (copy()) {
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    }
                }
            })
            NuvioBottomSheetActionRow(
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                title = stringResource(
                    if (externalPlayerEnabled) {
                        Res.string.streams_open_internal_player
                    } else {
                        Res.string.streams_open_external_player
                    },
                ),
                onClick = {
                    onOpen(stream, !externalPlayerEnabled)
                    coroutineScope.launch {
                        dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                    }
                },
            )
            if (!stream.isLocalDownload) {
                NuvioBottomSheetActionRow(
                    icon = Icons.Rounded.Download,
                    title = stringResource(Res.string.streams_download_file),
                    onClick = {
                        onDownload(stream)
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun rememberStreamTechnicalCopyLifetime(routeIdentity: Any): StreamTechnicalCopyLifetime {
    val lifetime = remember(routeIdentity) { StreamTechnicalCopyLifetime() }
    DisposableEffect(lifetime) {
        onDispose { lifetime.revoke() }
    }
    return lifetime
}

/** Existing contextual sheet row; absent when no current recognized facts remain. */
@Composable
internal fun StreamTechnicalCopyAction(onCopy: (() -> Unit)?) {
    if (onCopy == null) return
    NuvioBottomSheetActionRow(
        icon = Icons.Rounded.Info,
        title = stringResource(Res.string.streams_copy_media_info),
        onClick = onCopy,
    )
}

private fun Long.toPlaybackClock(): String {
    val totalSeconds = (this / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        buildString {
            append(hours)
            append(':')
            append(minutes.toString().padStart(2, '0'))
            append(':')
            append(seconds.toString().padStart(2, '0'))
        }
    } else {
        buildString {
            append(minutes)
            append(':')
            append(seconds.toString().padStart(2, '0'))
        }
    }
}

// ---------------------------------------------------------------------------
// State blocks
// ---------------------------------------------------------------------------

@Composable
private fun LoadingStateBlock(
    findingStreamsText: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = findingStreamsText,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .shimmer(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.primary,
        )
        repeat(4) {
            StreamCardSkeleton()
        }
    }
}

@Composable
private fun EmptyStateBlock(
    reason: StreamsEmptyStateReason?,
    modifier: Modifier = Modifier,
) {
    val title: String
    val message: String

    when (reason) {
        StreamsEmptyStateReason.NoAddonsInstalled,
        StreamsEmptyStateReason.NoCompatibleAddons -> {
            title = stringResource(Res.string.playback_unavailable)
            message = stringResource(Res.string.playback_unavailable_message)
        }

        StreamsEmptyStateReason.StreamFetchFailed -> {
            title = stringResource(Res.string.streams_empty_load_failed_title)
            message = stringResource(Res.string.streams_empty_load_failed_message)
        }

        StreamsEmptyStateReason.NoStreamsFound, null -> {
            title = stringResource(Res.string.compose_player_no_streams_found)
            message = stringResource(Res.string.streams_empty_no_streams_message)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SearchOff,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = liquidGlassIconTint(LiquidGlassSurface.STREAM_SELECTION, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FooterLoadingBlock(
    checkingMoreAddonsText: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = checkingMoreAddonsText,
            modifier = Modifier.shimmer(),
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

internal data class StreamSearchResult(
    val uiState: StreamsUiState,
    val isEmptyBecauseOfSearch: Boolean,
)

@Composable
internal fun rememberStreamSearchResult(
    uiState: StreamsUiState,
    query: String,
    enabled: Boolean,
): StreamSearchResult {
    val indexCache = remember { StreamSearchIndexCache() }
    val normalizedQuery = if (enabled) query.trim().lowercase() else ""
    val terms = remember(normalizedQuery) {
        normalizedQuery.split(' ').filter(String::isNotEmpty)
    }
    val filteredGroups = indexCache.filter(uiState.groups, terms)

    if (terms.isEmpty()) {
        return StreamSearchResult(uiState, isEmptyBecauseOfSearch = false)
    }

    val filtered = uiState.copy(groups = filteredGroups)
    return StreamSearchResult(
        uiState = filtered,
        isEmptyBecauseOfSearch = uiState.hasAnyStreams && !filtered.hasAnyStreams,
    )
}

@Composable
internal fun StreamSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    nativeGlassEnabled: Boolean? = null,
) {
    val useNativeGlassSearch = isNativeLiquidGlassControlsAvailable() &&
        (nativeGlassEnabled ?: isLiquidGlassSurfaceEffectivelyEnabled(
            LiquidGlassSurface.STREAM_SELECTION,
            preview = preview,
            platformSupported = true,
        ))
    if (useNativeGlassSearch) {
        NuvioNativeLiquidGlassSearchField(
            value = query,
            placeholder = stringResource(Res.string.streams_search_placeholder),
            accessibilityLabel = stringResource(Res.string.streams_search_placeholder),
            onValueChange = onQueryChange,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }
    val trailingContent: (@Composable () -> Unit)? = if (query.isEmpty()) null else {
        {
            IconButton(onClick = { onQueryChange("") }) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(Res.string.streams_search_clear),
                    tint = liquidGlassIconTint(
                        LiquidGlassSurface.STREAM_SELECTION,
                        MaterialTheme.nuvio.colors.textMuted,
                        preview = preview,
                    ),
                )
            }
        }
    }
    val glassAllowed = isLiquidGlassSurfaceEffectivelyEnabled(
        LiquidGlassSurface.STREAM_SELECTION,
        preview = preview,
    ) && (preview || isLiquidGlassSupported())
    if (!glassAllowed) {
        NuvioInputField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = stringResource(Res.string.streams_search_placeholder),
            modifier = modifier,
            trailingContent = trailingContent,
        )
        return
    }
    val tokens = MaterialTheme.nuvio
    val fieldShape = liquidGlassShape(
        LiquidGlassSurface.STREAM_SELECTION,
        RoundedCornerShape(NuvioTokens.Radius.lg),
        preview = preview,
    )
    val glassRimCanRender = glassAllowed && isLiquidGlassBackdropReady(LocalLiquidGlassBackdrop.current)
    val drawNativeOutline = shouldDrawNuvioInputFieldOutline(
        glassSurfaceEnabled = glassAllowed,
        glassRimCanRender = glassRimCanRender,
    )
    LiquidGlassTextContrastScope(enabled = glassAllowed) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(fieldShape)
            .liquidGlassForSurface(
                surface = LiquidGlassSurface.STREAM_SELECTION,
                shape = fieldShape,
                tint = Color.White.copy(alpha = 0.05f).compositeOver(Color.Black.copy(alpha = StreamGlassTintAlpha)).copy(alpha = 0.38f),
                fallback = tokens.colors.surfaceCard,
                blurRadius = 14.dp,
                refractionHeight = 8.dp,
                refractionAmount = 12.dp,
                preview = preview,
            ),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = fieldShape,
            placeholder = {
                Text(
                    text = stringResource(Res.string.streams_search_placeholder),
                    color = tokens.colors.textMuted,
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = tokens.colors.textPrimary),
            trailingIcon = trailingContent,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (drawNativeOutline) tokens.colors.borderFocus else Color.Transparent,
                unfocusedBorderColor = if (drawNativeOutline) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                disabledBorderColor = if (drawNativeOutline) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                cursorColor = tokens.colors.accent,
            ),
        )
    }
    }
}

@Composable
internal fun StreamSearchEmptyBlock(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.streams_search_no_results),
            color = MaterialTheme.nuvio.colors.textMuted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(24.dp),
        )
    }
}

/** The source name to show; the downloaded copy is labelled here because it's built outside composition. */
@Composable
internal fun AddonStreamGroup.displayName(): String =
    displayAddonName(addonId, addonName)

@Composable
internal fun StreamItem.displayAddonName(): String =
    displayAddonName(addonId, addonName)

@Composable
internal fun displayAddonName(addonId: String, addonName: String): String =
    if (addonId == DOWNLOADED_ADDON_ID) stringResource(Res.string.provider_downloaded) else addonName


private const val STREAM_SHARED_CONTENT_TYPE = "stream_shared"
private const val STREAM_LOADING_STATE_CONTENT_TYPE = "stream_loading_state"
private const val STREAM_EMPTY_STATE_CONTENT_TYPE = "stream_empty_state"
private const val STREAM_GROUP_HEADER_CONTENT_TYPE = "stream_group_header"
private const val STREAM_SOURCE_HEADER_CONTENT_TYPE = "stream_source_header"
private const val STREAM_CARD_CONTENT_TYPE = "stream_card"
private const val STREAM_LOADING_FOOTER_CONTENT_TYPE = "stream_loading_footer"
private const val STREAM_BOTTOM_SPACER_CONTENT_TYPE = "stream_bottom_spacer"
