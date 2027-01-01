package com.nuvio.app.features.home.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.Image
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundColor
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.PrefetchArtworkDominantColors
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.centeredVerticalBarPadding
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LiquidGlassStyle
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.heroStretchHeight
import com.nuvio.app.core.ui.heroStretchZoom
import com.nuvio.app.core.ui.platformPhysicalTopInset
import com.nuvio.app.core.ui.rememberDynamicArtworkBackgroundEnabled
import com.nuvio.app.core.ui.withVerticalBar
import com.nuvio.app.core.ui.systemReduceMotionEnabled
import com.nuvio.app.features.details.HeroTrailerAudioState
import com.nuvio.app.features.details.HeroTrailerSurface
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.components.DetailHeroMetaBadge
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import com.nuvio.app.features.details.resolveHomeHeroTrailerPlayback
import com.nuvio.app.features.home.HomeHeroArtworkSource
import com.nuvio.app.features.home.HomeHeroStyle
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.player.MiniPlayerController
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val HERO_BACKGROUND_PARALLAX = 0.04f

// Translate inside the extra margin only while paging. Preserve every pixel at rest.
internal fun heroSwipeScale(offset: Float): Float =
    1f + 2f * HERO_BACKGROUND_PARALLAX * abs(offset).coerceAtMost(1f)

private const val HERO_CONTENT_PARALLAX = 0.09f
private const val HERO_SCROLL_PARALLAX = 0.3f
private const val HERO_SWIPE_THRESHOLD_FRACTION = 0.16f
private const val HERO_SWIPE_VELOCITY_THRESHOLD = 300f
private const val HERO_AUTO_SCROLL_INTERVAL_MS = 8_000L
private const val MOBILE_HERO_VIEWPORT_RATIO = 0.82f
private const val MOBILE_PORTRAIT_HERO_WIDTH_RATIO = 1.5f
private const val MOBILE_HERO_MIN_HEIGHT_DP = 360f
private const val MOBILE_HERO_MAX_HEIGHT_DP = 760f
private const val TABLET_LANDSCAPE_HERO_HEIGHT_MULTIPLIER = 1.5f

internal object HomeHeroTrailerPlaybackController {
    private var stopCallback: (() -> Unit)? = null

    fun register(stop: () -> Unit) {
        stopCallback = stop
    }

    fun unregister(stop: () -> Unit) {
        if (stopCallback === stop) stopCallback = null
    }

    fun forceStop() {
        stopCallback?.invoke()
    }
}

private val HomeHeroTrailerPlaybackPositionStore = HomeHeroTrailerPositionStore()

internal const val TMDB_POSTER_HEIGHT_RATIO = 1.5f

internal const val BACKDROP_HEIGHT_RATIO = 9f / 16f

private const val CARD_WIDE_MAX_VIEWPORT_FRACTION = 0.72f
internal val HERO_CARD_CORNER_RADIUS = 28.dp
internal val HERO_CARD_HORIZONTAL_PADDING = 12.dp
internal val HERO_CARD_TOP_PADDING = 8.dp

internal fun heroUsesWideArtwork(
    maxWidth: Dp,
    viewportHeight: Dp?,
    isTablet: Boolean,
): Boolean = isTablet || (viewportHeight != null && maxWidth > viewportHeight)

internal fun cardHeroHeight(
    maxWidth: Dp,
    viewportHeight: Dp?,
    isTablet: Boolean,
): Dp = if (heroUsesWideArtwork(maxWidth, viewportHeight, isTablet)) {
    val wideHeight = maxWidth * BACKDROP_HEIGHT_RATIO
    if (viewportHeight != null) {
        minOf(wideHeight, viewportHeight * CARD_WIDE_MAX_VIEWPORT_FRACTION)
    } else {
        wideHeight
    }
} else {
    maxWidth * TMDB_POSTER_HEIGHT_RATIO
}

internal data class HomeHeroLayout(
    val isTablet: Boolean,
    val heroHeight: Dp,
    val contentMaxWidth: Dp,
    val contentWidthFraction: Float,
    val contentHorizontalPadding: Dp,
    val contentVerticalPadding: Dp,
    val bottomFadeHeight: Dp,
    val logoWidthFraction: Float,
)

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun HomeHeroSection(
    items: List<MetaPreview>,
    modifier: Modifier = Modifier,
    viewportHeight: Dp? = null,
    mobileBelowSectionHeightHint: Dp? = null,
    heroStyle: HomeHeroStyle = HomeHeroStyle.FULL_BLEED,
    listState: LazyListState? = null,
    stretchPx: () -> Float = { 0f },
    trailerPlaybackEnabled: Boolean = false,
    trailerStartDelaySeconds: Int = 0,
    trailerStartUnmuted: Boolean = false,
    showImdbRating: Boolean = true,
    showMdbListRatings: Boolean = false,
    ratingOrder: List<String> = emptyList(),
    onItemClick: ((MetaPreview) -> Unit)? = null,
    onActiveArtworkChange: ((String?) -> Unit)? = null,
    onArtworkSettled: (() -> Unit)? = null,
    // Opaque local UI-session epoch only; never proof of a feed item's source owner.
    selectionSessionEpoch: Long? = null,
    isSelectionSessionCurrent: (Long?) -> Boolean = { true },
) {
    if (items.isEmpty()) return
    val currentOnArtworkSettled by rememberUpdatedState(onArtworkSettled)

    val itemKeys = remember(items) { items.map(MetaPreview::stableKey) }
    val selection = remember(selectionSessionEpoch) { HomeHeroSelectionMemory() }
    // A changed identity order is a new pager mapping. Retain only the
    // settled media identity inside a known, unchanged presentation session.
    val pagerState = key(selectionSessionEpoch, itemKeys) {
        rememberPagerState(
            initialPage = homeHeroInitialPage(itemKeys, selection.selectedKey),
            pageCount = { if (items.size > 1) Int.MAX_VALUE else 1 },
        )
    }
    val coroutineScope = key(pagerState) { rememberCoroutineScope() }
    val autoScrollPage = pagerState.settledPage
    SideEffect {
        selection.selectedKey = if (selectionSessionEpoch != null) {
            itemKeys[autoScrollPage % itemKeys.size]
        } else null
    }
    val reducedMotion = coroutineScope.homeHeroReduceMotionEnabled()
    val latestReducedMotion by rememberUpdatedState(reducedMotion)
    val heroIsRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val physicalSwipeDirection = if (heroIsRtl) -1f else 1f
    var indicatorFocused by remember(selectionSessionEpoch) { mutableStateOf(false) }
    val effectiveTrailerPlaybackEnabled = LocalScreenActive.current && trailerPlaybackEnabled &&
        AppFeaturePolicy.heroTrailerPlaybackSupported &&
        AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP &&
        !MiniPlayerController.isActive

    LaunchedEffect(pagerState) {
        pagerState.scrollToPage(pagerState.currentPage)
    }

    ScreenActivityEffect(pagerState) { active ->
        if (!active) {
            pagerState.stopScroll(MutatePriority.PreventUserInput)
            pagerState.scrollToPage(pagerState.currentPage)
        }
    }

    var touchDwell by remember(selectionSessionEpoch) { mutableStateOf(HomeHeroTouchDwell()) }
    ScreenActivityEffect(pagerState, autoScrollPage, items.size, effectiveTrailerPlaybackEnabled, touchDwell, indicatorFocused) { active ->
        val scheduledGeneration = touchDwell.generation
        if (!active || items.size <= 1 || effectiveTrailerPlaybackEnabled || indicatorFocused ||
            !touchDwell.canAdvance(scheduledGeneration)
        ) return@ScreenActivityEffect

        while (true) {
            // Only the pending dwell observes the live motion policy. A change
            // to reduced motion cancels this timeout and re-enabling starts a
            // fresh interval. It must not cancel an already started pager
            // animation at a fractional offset: Compose's window duration
            // scale will finish that animation on its next frame at scale 0.
            snapshotFlow {
                val composedPreference = latestReducedMotion
                val currentPreference = coroutineScope.homeHeroReduceMotionEnabled()
                composedPreference || currentPreference
            }.transformLatest { reduce ->
                if (!reduce) {
                    delay(HERO_AUTO_SCROLL_INTERVAL_MS)
                    while (pagerState.isScrollInProgress) {
                        if (!touchDwell.canAdvance(scheduledGeneration)) return@transformLatest
                        delay(100L)
                    }
                    emit(Unit)
                }
            }.buffer(0).first()

            // A quick tap can finish within one composition frame; the generation
            // still invalidates the timeout even when the finger is off the screen.
            if (indicatorFocused || !touchDwell.canAdvance(scheduledGeneration)) return@ScreenActivityEffect
            // If preference changed exactly as the dwell became eligible,
            // wait for another fresh dwell rather than advancing or going idle.
            if (!latestReducedMotion && !coroutineScope.homeHeroReduceMotionEnabled()) break
        }

        // No motion-policy effect key or active observer here. Route, feed,
        // touch, focus and settled-page keys still have their existing
        // cancellation semantics, and the pager has only one animation clock.
        val nextPage = pagerState.currentPage + 1
        pagerState.animateScrollToPage(nextPage, animationSpec = tween(durationMillis = 720))
    }

    val isCardStyle = heroStyle == HomeHeroStyle.CARD
    val motion = homeHeroMotionProfile(reducedMotion = reducedMotion, cardStyle = isCardStyle)
    val heroStretch = if (reducedMotion) { { 0f } } else stretchPx
    val statusBarTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val useNativeNavigation = LocalUseNativeNavigation.current
    val cardInsetModifier = if (isCardStyle) {
        Modifier.padding(
            top = statusBarTopPadding + HERO_CARD_TOP_PADDING,
            start = HERO_CARD_HORIZONTAL_PADDING,
            end = HERO_CARD_HORIZONTAL_PADDING,
        )
    } else {
        Modifier
    }
    val heroShape = if (isCardStyle) {
        RoundedCornerShape(HERO_CARD_CORNER_RADIUS)
    } else {
        RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
    }

    Column(
        modifier = modifier.fillMaxWidth()
            .observeHomeHeroTouch(selectionSessionEpoch, items.size) { touching ->
                touchDwell = touchDwell.withTouch(touching)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .then(cardInsetModifier)
                .homeHeroPagerGesture(
                    pagerState = pagerState,
                    itemCount = items.size,
                    coroutineScope = coroutineScope,
                    isRtl = heroIsRtl,
                )
                .clip(heroShape),
        ) {
            val baseLayout = homeHeroLayout(
                maxWidthDp = maxWidth.value,
                viewportHeightDp = viewportHeight?.value,
                mobileBelowSectionHeightHintDp = mobileBelowSectionHeightHint?.value,
            )
            val layout = if (isCardStyle) {
                baseLayout.copy(
                    heroHeight = cardHeroHeight(
                        maxWidth = maxWidth,
                        viewportHeight = viewportHeight,
                        isTablet = baseLayout.isTablet,
                    ),
                )
            } else {
                baseLayout
            }
            val effectiveArtworkSource = when {
                !isCardStyle -> HomeHeroArtworkSource.BACKDROP
                heroUsesWideArtwork(maxWidth, viewportHeight, baseLayout.isTablet) ->
                    HomeHeroArtworkSource.BACKDROP
                else -> HomeHeroArtworkSource.POSTER
            }
            val density = LocalDensity.current
            val heroWidthPx = with(density) { maxWidth.toPx() }
            val baseHeroHeightPx = with(density) { layout.heroHeight.toPx() }
            val verticalBarPadding = LocalVerticalBarPadding.current
            val layoutDirection = LocalLayoutDirection.current
            val (logoHorizontalStartPaddingPx, logoHorizontalEndPaddingPx) = if (layout.isTablet) {
                with(density) {
                    (layout.contentHorizontalPadding + verticalBarPadding.calculateStartPadding(layoutDirection)).toPx() to
                        (layout.contentHorizontalPadding + verticalBarPadding.calculateEndPadding(layoutDirection)).toPx()
                }
            } else {
                val centeredPaddingPx = with(density) {
                    maxOf(
                        layout.contentHorizontalPadding,
                        verticalBarPadding.calculateStartPadding(layoutDirection),
                        verticalBarPadding.calculateEndPadding(layoutDirection),
                    ).toPx()
                }
                centeredPaddingPx to centeredPaddingPx
            }
            val availableContentPx = (heroWidthPx - logoHorizontalStartPaddingPx - logoHorizontalEndPaddingPx) *
                layout.contentWidthFraction
            val compactMeta = availableContentPx < with(density) { 328.sp.toPx() }
            val logoContentWidthPx = minOf(availableContentPx, with(density) { layout.contentMaxWidth.toPx() })
            val logoPresentation = heroLogoPresentation(
                contentWidthPx = logoContentWidthPx,
                preferredWidthFraction = layout.logoWidthFraction,
                density = density.density,
                fontScale = density.fontScale,
                heroHeightDp = layout.heroHeight.value,
                isTablet = layout.isTablet,
                compactMeta = compactMeta,
            )
            val heroLogoSize = if (isCardStyle) null else heroPrefetchSize(
                widthPx = logoContentWidthPx * logoPresentation.widthFraction,
                heightPx = with(density) { logoPresentation.heightDp.dp.toPx() },
            )
            val currentPage = pagerState.currentPage
            val visiblePages = remember(currentPage, items.size) {
                heroVisiblePageIndexes(currentPage, items.size)
                    .map { page -> HeroPageLayer(page = page, itemIndex = page % items.size) }
            }
            val currentItem = items[currentPage % items.size]

            // The wash follows the same current page as the sole title and its action.
            // Lookahead remains in palette prefetch, not in the visible wash owner.
            val activeArtworkUrl = heroArtworkUrl(currentItem, effectiveArtworkSource)
            LaunchedEffect(onActiveArtworkChange, activeArtworkUrl) {
                onActiveArtworkChange?.invoke(activeArtworkUrl)
            }
            if (onActiveArtworkChange != null && rememberDynamicArtworkBackgroundEnabled()) {
                val heroArtworkUrls = remember(items, effectiveArtworkSource) {
                    items.mapNotNull { item -> heroArtworkUrl(item, effectiveArtworkSource) }
                }
                PrefetchArtworkDominantColors(heroArtworkUrls)
            }

            // Project only artwork identity out of MetaPreview. Hero metadata hydration
            // updates titles, ratings and synopses without invalidating these value keys.
            val prefetchArtworkInputs = remember(items, effectiveArtworkSource, isCardStyle) {
                heroPrefetchArtworkInputs(
                    items = items,
                    includeLogo = !isCardStyle,
                ) { item ->
                    heroArtworkUrl(item, effectiveArtworkSource)
                }
            }
            val heroTrailerItemKey = "${currentItem.type}:${currentItem.id}"
            val latestSelectionSessionCurrent by rememberUpdatedState(isSelectionSessionCurrent)
            val trailerRequest = rememberHomeHeroTrailerRequest(
                effectiveTrailerPlaybackEnabled, currentItem.type, currentItem.id, trailerStartDelaySeconds,
                selectionSessionEpoch, isSelectionSessionCurrent,
            )
            DisposableEffect(selectionSessionEpoch) {
                HomeHeroTrailerPlaybackPositionStore.activate(selectionSessionEpoch, latestSelectionSessionCurrent)
                onDispose {
                    HomeHeroTrailerPlaybackPositionStore.retireIfStale(selectionSessionEpoch, latestSelectionSessionCurrent)
                }
            }
            val latestTrailerRequest by rememberUpdatedState(trailerRequest)
            var heroTrailerPresentation by remember(trailerRequest) {
                mutableStateOf<HomeHeroTrailerPresentation?>(null)
            }
            var heroTrailerFinished by remember(trailerRequest) { mutableStateOf(false) }

            val heroTrailerMuted by HeroTrailerAudioState
                .muted(HeroTrailerSurface.Home)
                .collectAsStateWithLifecycle()

            LaunchedEffect(trailerStartUnmuted) {
                HeroTrailerAudioState.applyStartMuted(HeroTrailerSurface.Home, !trailerStartUnmuted)
            }

            val latestForceStopTrailer = rememberUpdatedState {
                trailerRequest.retire()
                if (heroTrailerPresentation != null || !heroTrailerFinished) {
                    heroTrailerPresentation = null
                    heroTrailerFinished = true
                }
            }
            DisposableEffect(Unit) {
                val callback: () -> Unit = { latestForceStopTrailer.value.invoke() }
                HomeHeroTrailerPlaybackController.register(callback)
                onDispose { HomeHeroTrailerPlaybackController.unregister(callback) }
            }

            LaunchedEffect(trailerRequest) {
                if (!effectiveTrailerPlaybackEnabled) return@LaunchedEffect
                val resolutionJob = currentCoroutineContext()[Job] ?: return@LaunchedEffect
                if (!trailerRequest.begin { resolutionJob.cancel() }) return@LaunchedEffect
                try {
                    val resolvedSource = async {
                        if (!trailerRequest.canPublish(latestTrailerRequest)) return@async null
                        val meta = runCatching {
                            if (selectionSessionEpoch != null) {
                                MetaDetailsRepository.fetchForHomeTrailerSession(
                                    currentItem.type, currentItem.id, selectionSessionEpoch,
                                )
                            } else {
                                // Standalone/legacy composition only; production denies an unavailable owner.
                                MetaDetailsRepository.fetch(currentItem.type, currentItem.id)
                            }
                        }.getOrNull()
                        currentCoroutineContext().ensureActive()
                        if (!trailerRequest.canPublish(latestTrailerRequest)) return@async null
                        val trailers = meta?.trailers ?: return@async null
                        resolveHomeHeroTrailerPlayback(trailers, AppFeaturePolicy.youTubeTrailerPlaybackEnabled)
                    }
                    if (trailerStartDelaySeconds > 0) {
                        delay(trailerStartDelaySeconds.toLong() * 1000L)
                    }
                    val source = resolvedSource.await()
                    currentCoroutineContext().ensureActive()
                    if (!trailerRequest.canPublish(latestTrailerRequest)) return@LaunchedEffect
                    if (source == null) {
                        heroTrailerFinished = true
                    } else {
                        heroTrailerPresentation = HomeHeroTrailerPresentation(source)
                    }
                } finally {
                    trailerRequest.complete()
                }
            }

            // Tablet-width split-screen and landscape windows can have very
            // little height. At accessible font scales, measure actual
            // foreground needs regardless of width; keep the normal base
            // geometry as the floor rather than clipping facts or pagination.
            val adaptiveForeground = !isCardStyle && density.fontScale >= 1.3f
            val heroFadeColorState = LocalDynamicArtworkBackgroundColor.current
            val themeBackground = MaterialTheme.colorScheme.background
            // The typography and logo request policy remain keyed to the
            // original responsive layout. Only the measured artwork field
            // grows when an accessible foreground needs more actual room.
            val backgroundContent: @Composable (Dp) -> Unit = { fieldHeight ->
                val heroHeightPx = with(density) { fieldHeight.toPx() }
                val scrollOffsetPx by remember(listState, heroHeightPx) {
                    derivedStateOf {
                        when {
                            listState == null -> 0f
                            listState.firstVisibleItemIndex > 0 -> heroHeightPx
                            else -> listState.firstVisibleItemScrollOffset.toFloat()
                        }
                    }
                }
                val isHeroScrolledAway by remember(listState, heroHeightPx) {
                    derivedStateOf { scrollOffsetPx >= heroHeightPx * 0.6f }
                }
                val artworkSize = heroPrefetchSize(heroWidthPx, heroHeightPx)
                val heroPrefetchTargetsByItem = remember(
                    prefetchArtworkInputs,
                    heroWidthPx,
                    heroHeightPx,
                    heroLogoSize,
                    isCardStyle,
                ) {
                    prefetchArtworkInputs.map { input ->
                        homeHeroPrefetchTargets(
                            artworkUrl = input.artworkUrl,
                            logoUrl = input.logoUrl,
                            isCardStyle = isCardStyle,
                            artworkSize = artworkSize,
                            logoSize = heroLogoSize,
                        )
                    }
                }
                val platformContext = LocalPlatformContext.current
                LaunchedEffect(pagerState, heroPrefetchTargetsByItem, platformContext) {
                    val imageLoader = SingletonImageLoader.get(platformContext)
                    val activeRequests = mutableMapOf<HeroPrefetchTarget, Disposable>()
                    try {
                        // snapshotFlow emits the initial settled page and subsequent changes.
                        // Keep work for pages that remain adjacent; cancel requests outside the
                        // two-page lookahead window instead of letting stale decodes compete.
                        snapshotFlow { pagerState.settledPage }.collect { settled ->
                            // Keep a prefetched request alive when its page becomes visible,
                            // but only enqueue artwork for pages that are still neighbours.
                            val neighbourTargets = heroNeighbourPrefetchTargets(
                                settledPage = settled,
                                targetsByItem = heroPrefetchTargetsByItem,
                            )
                            val retainedTargets = heroActivePrefetchTargets(
                                settledPage = settled,
                                targetsByItem = heroPrefetchTargetsByItem,
                                neighbourTargets = neighbourTargets,
                            )
                            disposeHeroPrefetchRequestsOutsideWindow(
                                activeRequests = activeRequests,
                                requiredTargets = retainedTargets,
                                dispose = { request -> request.dispose() },
                            )
                            neighbourTargets.forEach { target ->
                                if (activeRequests.containsKey(target)) return@forEach
                                val scale = when (target.scale) {
                                    HeroPrefetchScale.CROP -> Scale.FILL
                                    HeroPrefetchScale.FIT -> Scale.FIT
                                }
                                val request = ImageRequest.Builder(platformContext)
                                    .data(target.url)
                                    .size(target.size.widthPx, target.size.heightPx)
                                    .scale(scale)
                                    // Match AsyncImagePainter's effective precision: prefetch must
                                    // not upscale smaller sources before the visible draw.
                                    .precision(Precision.INEXACT)
                                    .build()
                                activeRequests[target] = imageLoader.enqueue(request)
                            }
                        }
                    } finally {
                        activeRequests.values.forEach { request -> request.dispose() }
                        activeRequests.clear()
                    }
                }


                Box(Modifier.fillMaxSize()) {
                    // The hidden layout belongs to this exact pager mapping.
                    key(pagerState) {
                        HorizontalPager(
                            state = pagerState,
                            userScrollEnabled = false,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = 0.01f },
                        ) {
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(fieldHeight)
                                .heroStretchZoom(heroStretch),
                        ) {
                            visiblePages.forEach { layer ->
                                val item = items[layer.itemIndex]
                                val artworkUrl = heroArtworkUrl(item, effectiveArtworkSource)
                                val isCurrentLayer = layer.page == currentPage
                                key(pagerState, layer.page, effectiveArtworkSource, item.type, item.id, artworkUrl) {
                                    HomeHeroArtwork(
                                        artworkUrl = artworkUrl,
                                        active = isCurrentLayer,
                                        isCardStyle = isCardStyle,
                                        isTablet = layout.isTablet,
                                        heroWidthPx = heroWidthPx,
                                        heroHeightPx = heroHeightPx,
                                        decodeSize = artworkSize,
                                        motion = motion,
                                        pageOffset = { heroPageOffset(pagerState, layer.page) * physicalSwipeDirection },
                                        scrollOffsetPx = { scrollOffsetPx },
                                        backdropColor = { heroFadeColorState?.value ?: themeBackground },
                                    )
                                }
                            }

                            val presentation = heroTrailerPresentation
                            val heroTrailerSourceUrl = presentation?.source?.videoUrl
                                ?.takeIf { it.isNotBlank() && effectiveTrailerPlaybackEnabled && !heroTrailerFinished &&
                                    trailerRequest.canPublish(latestTrailerRequest) }
                            if (presentation != null && heroTrailerSourceUrl != null) key(presentation, adaptiveForeground) {
                                // Identify this actual player composition, not just its URL.
                                // Moving between ordinary and measured frames can remount it.
                                val mount = remember { HomeHeroTrailerMount() }
                                DisposableEffect(presentation, mount) {
                                    if (trailerRequest.canPublish(latestTrailerRequest) &&
                                        presentation === heroTrailerPresentation && !heroTrailerFinished
                                    ) {
                                        presentation.attach(mount)
                                    }
                                    onDispose { presentation.detach(mount) }
                                }
                                val trailerReadyAlpha by animateFloatAsState(
                                    targetValue = if (presentation.isCurrentMount(heroTrailerPresentation, mount) &&
                                        mount.outputReady
                                    ) 1f else 0f,
                                    animationSpec = tween(durationMillis = 300),
                                    label = "home_hero_trailer_alpha",
                                )
                                HeroTrailerPlayerSurface(
                                    sourceUrl = heroTrailerSourceUrl,
                                    sourceAudioUrl = presentation.source.audioUrl,
                                    playWhenReady = !heroTrailerFinished && !isHeroScrolledAway,
                                    muted = heroTrailerMuted,
                                    startPositionMs = remember(heroTrailerItemKey, selectionSessionEpoch) {
                                        HomeHeroTrailerPlaybackPositionStore.get(
                                            selectionSessionEpoch, heroTrailerItemKey, latestSelectionSessionCurrent,
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val currentPageOffset = pagerState.currentPageOffsetFraction
                                            val currentPageVisibility = (1f - abs(currentPageOffset)).coerceIn(0f, 1f)
                                            alpha = trailerReadyAlpha * currentPageVisibility
                                            val scale = (motion.artworkSwipeScale(currentPageOffset) *
                                                motion.scrollScale(scrollOffsetPx, heroHeightPx)).coerceAtMost(1.08f)
                                            val marginX = heroWidthPx * (scale - 1f) / 2f
                                            val marginY = heroHeightPx * (scale - 1f) / 2f
                                            translationX = (motion.artworkSwipeOffsetFraction(currentPageOffset) * heroWidthPx * physicalSwipeDirection)
                                                .coerceIn(-marginX, marginX)
                                            translationY = motion.scrollTranslationY(scrollOffsetPx, heroHeightPx)
                                                .coerceIn(-marginY, marginY)
                                            scaleX = scale
                                            scaleY = scale
                                        },
                                    onReady = {
                                        if (trailerRequest.canPublish(latestTrailerRequest) && !heroTrailerFinished) {
                                            presentation.publishReady(heroTrailerPresentation, mount, true)
                                        }
                                    },
                                    onEnded = {
                                        if (trailerRequest.canPublish(latestTrailerRequest) &&
                                            presentation.isCurrentMount(heroTrailerPresentation, mount) && !heroTrailerFinished
                                        ) {
                                            presentation.publishReady(heroTrailerPresentation, mount, false)
                                            heroTrailerFinished = true
                                            HomeHeroTrailerPlaybackPositionStore.clear(
                                                selectionSessionEpoch, heroTrailerItemKey, latestSelectionSessionCurrent,
                                            )
                                        }
                                    },
                                    onError = {
                                        if (trailerRequest.canPublish(latestTrailerRequest) &&
                                            presentation.isCurrentMount(heroTrailerPresentation, mount) && !heroTrailerFinished
                                        ) {
                                            presentation.publishReady(heroTrailerPresentation, mount, false)
                                            heroTrailerFinished = true
                                            HomeHeroTrailerPlaybackPositionStore.clear(
                                                selectionSessionEpoch, heroTrailerItemKey, latestSelectionSessionCurrent,
                                            )
                                        }
                                    },
                                    onPositionUpdate = { positionMs ->
                                        HomeHeroTrailerPlaybackPositionStore.set(
                                            selectionSessionEpoch, heroTrailerItemKey, positionMs, latestSelectionSessionCurrent,
                                        )
                                    },
                                    onOutputReadyChanged = { ready ->
                                        if (trailerRequest.canPublish(latestTrailerRequest) && !heroTrailerFinished) {
                                            presentation.publishReady(heroTrailerPresentation, mount, ready)
                                        }
                                    },
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                // Full bleed already has an accessible title action below.
                                // Keep artwork taps, without a second unlabeled focus target.
                                .then(
                                    if (isCardStyle) Modifier.semantics { contentDescription = currentItem.name }
                                    else Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {},
                                )
                                .then(
                                    if (isCardStyle) {
                                        Modifier.clickable(enabled = onItemClick != null, role = Role.Button) {
                                            onItemClick?.invoke(currentItem)
                                        }
                                    } else {
                                        // This duplicate artwork hit area also receives horizontal swipes.
                                        // A native press ripple can paint over the cinematic scene even
                                        // after drag cancellation; the visible title retains its own feedback.
                                        Modifier.clickable(
                                            interactionSource = null,
                                            indication = null,
                                            enabled = onItemClick != null,
                                            role = Role.Button,
                                        ) { onItemClick?.invoke(currentItem) }
                                    },
                                ),
                        )
                        if (!isCardStyle) {
                            // Keep status icons legible over sky and other bright highlights.
                            Box(
                                Modifier.fillMaxWidth()
                                    .height(statusBarTopPadding + 36.dp)
                                    .drawWithCache {
                                        val shade = Brush.verticalGradient(
                                            listOf(Color.Black.copy(alpha = 0.36f), Color.Transparent),
                                        )
                                        onDrawBehind { drawRect(shade) }
                                    },
                            )
                        }
                    }
                }
            }

            val foregroundContent: @Composable (Modifier) -> Unit = { placementModifier ->
                Column(
                    modifier = placementModifier
                        .fillMaxWidth()
                        .drawWithCache {
                            val backdrop = heroFadeColorState?.value ?: themeBackground
                            val feather = minOf(layout.bottomFadeHeight.toPx() * 0.8f, baseHeroHeightPx * 0.26f)
                            val clear = themeBackground.copy(alpha = 0f)
                            val top = -feather
                            val area = Size(size.width, size.height + feather)
                            if (layout.isTablet) {
                                // An elliptical pool of contrast follows the reading edge.
                                // Leave the opposite side open for faces and scenery.
                                val anchor = Offset(
                                    if (layoutDirection == LayoutDirection.Ltr) 0f else size.width,
                                    size.height,
                                )
                                val radius = size.width * 1.06f
                                val shade = Brush.radialGradient(
                                    0f to themeBackground.copy(alpha = 0.96f),
                                    0.54f to themeBackground.copy(alpha = 0.82f),
                                    0.76f to themeBackground.copy(alpha = 0.56f),
                                    1f to clear,
                                    center = anchor,
                                    radius = radius,
                                )
                                val base = Brush.verticalGradient(
                                    colors = listOf(backdrop.copy(alpha = 0f), backdrop),
                                    startY = size.height - feather * 0.72f,
                                )
                                onDrawBehind {
                                    scale(1f, area.height / radius, anchor) {
                                        drawRect(shade, Offset(0f, size.height - radius), Size(size.width, radius))
                                    }
                                    drawRect(base)
                                }
                            } else {
                                // Keep the photo clear to the title, then deepen the fade
                                // under the smaller metadata.
                                val titleShade = 0.56f
                                val lift = feather * 0.68f
                                val transition = lift / (size.height + lift)
                                val shade = Brush.verticalGradient(
                                    0f to clear,
                                    transition * 0.5f to themeBackground.copy(alpha = titleShade * 0.24f),
                                    transition to themeBackground.copy(alpha = titleShade),
                                    transition + (1f - transition) * 0.42f to themeBackground.copy(alpha = 0.80f),
                                    0.89f to backdrop.copy(alpha = 0.98f),
                                    1f to backdrop,
                                    startY = -lift,
                                    endY = size.height,
                                )
                                onDrawBehind {
                                    drawRect(shade, Offset(0f, -lift), Size(size.width, size.height + lift))
                                }
                            }
                        }
                        .padding(
                            if (layout.isTablet) {
                                PaddingValues(horizontal = layout.contentHorizontalPadding).withVerticalBar()
                            } else {
                                centeredVerticalBarPadding(layout.contentHorizontalPadding)
                            },
                        )
                        .padding(vertical = layout.contentVerticalPadding),
                    horizontalAlignment = if (layout.isTablet) Alignment.Start else Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = layout.contentMaxWidth / layout.contentWidthFraction)
                            .fillMaxWidth(layout.contentWidthFraction),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        visiblePages.forEach { layer ->
                            val layerItem = items[layer.itemIndex]
                            key(pagerState, layer.page, layerItem.stableKey()) {
                                val active = layer.page == currentPage
                                Box(
                                    modifier = Modifier
                                        .then(if (active) Modifier else Modifier.clearAndSetSemantics {})
                                        .graphicsLayer {
                                            val offset = heroPageOffset(pagerState, layer.page)
                                            // Use the very same owner as semantics and the click action.
                                            // Never fade both titles away or show two labels at the handoff.
                                            alpha = heroTitleOpacity(active)
                                            translationX = motion.activeTitleSwipeOffsetFraction(offset) * heroWidthPx * physicalSwipeDirection
                                        },
                                ) {
                                    HeroContentBlock(
                                        item = layerItem,
                                        layout = layout,
                                        showImdbRating = showImdbRating,
                                        showMdbListRatings = showMdbListRatings,
                                        ratingOrder = ratingOrder,
                                        compactMeta = compactMeta,
                                        logoDecodeSize = heroLogoSize,
                                        logoPresentation = logoPresentation,
                                        reducedMotion = reducedMotion,
                                        onItemClick = if (active) onItemClick else null,
                                    )
                                }
                            }
                        }
                    }

                    if (items.size > 1) key(selectionSessionEpoch) {
                        HeroPageIndicator(
                            itemCount = items.size,
                            pagerState = pagerState,
                            coroutineScope = coroutineScope,
                            reducedMotion = reducedMotion,
                            onFocusChanged = { indicatorFocused = it },
                            onSelectionInteraction = { touchDwell = touchDwell.restart() },
                        )
                    }
                }
            }

            val overlayContent: @Composable (Dp) -> Unit = { fieldHeight ->
                // Use the same measured field and 60% scroll-away threshold as video.
                val heroHeightPx = with(density) { fieldHeight.toPx() }
                val isHeroScrolledAway by remember(listState, heroHeightPx) {
                    derivedStateOf {
                        listState != null && (listState.firstVisibleItemIndex > 0 ||
                            listState.firstVisibleItemScrollOffset.toFloat() >= heroHeightPx * 0.6f)
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    val mutePresentation = heroTrailerPresentation
                    val muteMount = mutePresentation?.currentMount
                    if (mutePresentation != null && muteMount != null && muteMount.outputReady &&
                        effectiveTrailerPlaybackEnabled && !heroTrailerFinished && !isHeroScrolledAway &&
                        trailerRequest.canPublish(latestTrailerRequest)
                    ) {
                        val muteIconSize = 20.dp
                        val muteActionLabel = stringResource(if (heroTrailerMuted) Res.string.home_hero_trailer_unmute else Res.string.home_hero_trailer_mute)
                        val muteTopPadding = when {
                            isCardStyle -> 12.dp
                            useNativeNavigation -> platformPhysicalTopInset() + 8.dp
                            else -> statusBarTopPadding + 12.dp
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(
                                    top = muteTopPadding,
                                    end = if (layout.isTablet) 32.dp else 18.dp,
                                )
                                .size(48.dp)
                                .semantics { contentDescription = muteActionLabel }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClickLabel = muteActionLabel,
                                ) {
                                    if (trailerRequest.canPublish(latestTrailerRequest) &&
                                        mutePresentation.isCurrentMount(heroTrailerPresentation, muteMount) &&
                                        muteMount.outputReady && !heroTrailerFinished && !isHeroScrolledAway
                                    ) {
                                        HeroTrailerAudioState.toggleMuted(HeroTrailerSurface.Home)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (heroTrailerMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(muteIconSize),
                                )
                            }
                        }
                    }
                }
            }

            if (adaptiveForeground) {
                // Preserve the existing clear status/top-art band and the
                // existing scrim lift, without guessing a larger font height.
                // The foreground itself supplies its exact natural height.
                val sceneClearance = statusBarTopPadding + 36.dp +
                    minOf(layout.bottomFadeHeight * 0.8f, layout.heroHeight * 0.26f) * 0.68f
                MeasuredHomeHeroFrame(
                    baseHeight = layout.heroHeight,
                    sceneClearance = sceneClearance,
                    stretchPx = heroStretch,
                    background = backgroundContent,
                    foreground = { foregroundContent(Modifier) },
                    overlay = overlayContent,
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .heroStretchHeight(layout.heroHeight, heroStretch),
                ) {
                    backgroundContent(layout.heroHeight)
                    if (!isCardStyle) foregroundContent(Modifier.align(Alignment.BottomCenter))
                    overlayContent(layout.heroHeight)
                }
            }
        }

        if (isCardStyle && items.size > 1) key(selectionSessionEpoch) {
            HeroPageIndicator(
                itemCount = items.size,
                pagerState = pagerState,
                coroutineScope = coroutineScope,
                reducedMotion = reducedMotion,
                onFocusChanged = { indicatorFocused = it },
                onSelectionInteraction = { touchDwell = touchDwell.restart() },
            )
        }
    }
}

@Composable
private fun HeroPageIndicator(
    itemCount: Int,
    pagerState: PagerState,
    coroutineScope: CoroutineScope,
    reducedMotion: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onSelectionInteraction: () -> Unit,
) {
    if (itemCount <= 1) return
    val selected = pagerState.settledPage % itemCount
    val surface = LiquidGlassSurface.HOME_HERO_INDICATOR
    val material = LiquidGlassSettings.surfaceOverrides.forSurface(surface).material ?: surface.defaultMaterial
    val useGlass = isLiquidGlassSurfaceEffectivelyEnabled(
        surface, platformSupported = isLiquidGlassAvailable(),
    ) && LiquidGlassStyle(material = material).usesBackdrop
    val fadeColor = LocalDynamicArtworkBackgroundColor.current
    val themeBackground = MaterialTheme.colorScheme.background
    val onBackground = MaterialTheme.colorScheme.onBackground
    val stripBackdrop = if (useGlass) rememberHeroIndicatorTonalBackdrop(
        baseColor = { fadeColor?.value ?: themeBackground },
        onBackground = onBackground,
    ) else null

    // The bottom of the full-bleed hero already fades into the same local wash
    // that surrounds the card hero. Draw the same small tonal strip directly
    // into the local lens; never sample the large image, video or navigation.
    // 16dp of horizontal margin on each side supports the lens sampling.
    Box(
        modifier = Modifier.width((maxOf(48f, heroIndicatorSpan(itemCount)) + 32f).dp).height(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (stripBackdrop != null) {
            Box(
                Modifier.matchParentSize()
                    .heroIndicatorProceduralSource(stripBackdrop),
            )
        }
        AccessibleHeroPageIndicator(
            itemCount = itemCount,
            selectedIndex = selected,
            currentPage = { pagerState.currentPage },
            currentOffset = { pagerState.currentPageOffsetFraction },
            contentLabel = stringResource(Res.string.home_hero_carousel_label),
            positionLabel = stringResource(Res.string.home_hero_carousel_position, selected + 1, itemCount),
            previousLabel = stringResource(Res.string.action_previous),
            nextLabel = stringResource(Res.string.action_next),
            onSelect = { index ->
                // Direct touch, keyboard and accessibility actions all renew dwell,
                // including a tap on the already selected page.
                onSelectionInteraction()
                coroutineScope.launch {
                    val target = heroPageForItem(pagerState.currentPage, index, itemCount)
                    if (coroutineScope.homeHeroReduceMotionEnabled()) pagerState.scrollToPage(target)
                    else pagerState.animateScrollToPage(target)
                }
            },
            onFocusChanged = onFocusChanged,
            backdrop = stripBackdrop,
            reduceMotion = reducedMotion,
            gestureIdentity = pagerState,
            neutralBackground = fadeColor?.let { state -> { state.value } },
        )
    }
}

/**
 * Home hero only renders the settled page and its immediate neighbours. The
 * pager is unbounded for multi-item carousels, so preserve page numbers for
 * parallax while mapping them back to item identities at the call site.
 */
internal fun heroVisiblePageIndexes(currentPage: Int, itemCount: Int): List<Int> {
    if (itemCount <= 0) return emptyList()
    if (itemCount == 1) return listOf(0)

    val page = currentPage.coerceIn(0, Int.MAX_VALUE - 1)
    return listOf(
        (page - 1).coerceAtLeast(0),
        (page + 1).coerceAtMost(Int.MAX_VALUE - 1),
        page,
    ).distinct()
}

private data class HeroPageLayer(
    val page: Int,
    val itemIndex: Int,
)

private fun heroArtworkUrl(item: MetaPreview, source: HomeHeroArtworkSource): String? =
    selectHomeHeroArtworkUrl(item.poster, item.banner, source)

private fun heroPageOffset(
    pagerState: PagerState,
    page: Int,
): Float = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction

internal fun heroItemVisibility(page: Int, offset: Float, index: Int, count: Int): Float {
    val progress = abs(offset).coerceIn(0f, 1f)
    val neighbour = if (offset > 0) page + 1 else page - 1
    return when (index) {
        page % count -> 1f - progress
        neighbour % count -> progress
        else -> 0f
    }
}

internal fun heroPageForItem(currentPage: Int, itemIndex: Int, itemCount: Int): Int {
    val page = currentPage.toLong() - currentPage % itemCount + itemIndex
    return listOf(page - itemCount, page, page + itemCount)
        .filter { it in 0L until Int.MAX_VALUE.toLong() }
        .minBy { abs(it - currentPage) }
        .toInt()
}

@Composable
internal fun HomeHeroReservedSpace(
    modifier: Modifier = Modifier,
    viewportHeight: Dp? = null,
    mobileBelowSectionHeightHint: Dp? = null,
    heroStyle: HomeHeroStyle = HomeHeroStyle.FULL_BLEED,
) {
    val isCardStyle = heroStyle == HomeHeroStyle.CARD
    val statusBarTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isCardStyle) {
                    Modifier.padding(
                        top = statusBarTopPadding + HERO_CARD_TOP_PADDING,
                        start = HERO_CARD_HORIZONTAL_PADDING,
                        end = HERO_CARD_HORIZONTAL_PADDING,
                    )
                } else {
                    Modifier
                },
            )
            .clip(
                if (isCardStyle) {
                    RoundedCornerShape(HERO_CARD_CORNER_RADIUS)
                } else {
                    RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
                },
            ),
    ) {
        val baseLayout = homeHeroLayout(
            maxWidthDp = maxWidth.value,
            viewportHeightDp = viewportHeight?.value,
            mobileBelowSectionHeightHintDp = mobileBelowSectionHeightHint?.value,
        )
        val heroHeight = if (isCardStyle) {
            cardHeroHeight(
                maxWidth = maxWidth,
                viewportHeight = viewportHeight,
                isTablet = baseLayout.isTablet,
            )
        } else {
            baseLayout.heroHeight
        }

        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight),
        )
    }
}

/**
 * The accessible foreground is measured once at the real width without a
 * vertical cap. Background, pager and overlay then receive the final exact
 * field in the same layout pass. Home's LazyColumn can scroll a taller hero.
 */
@Composable
private fun MeasuredHomeHeroFrame(
    baseHeight: Dp,
    sceneClearance: Dp,
    stretchPx: () -> Float,
    background: @Composable (Dp) -> Unit,
    foreground: @Composable () -> Unit,
    overlay: @Composable (Dp) -> Unit,
) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val width = constraints.maxWidth
        val content = subcompose("foreground", foreground).single().measure(
            Constraints(minWidth = width, maxWidth = width, minHeight = 0),
        )
        val naturalHeight = maxOf(
            baseHeight.roundToPx(),
            content.height + sceneClearance.roundToPx(),
        ).coerceAtMost(constraints.maxHeight)
        // Same pull-stretch arithmetic as the ordinary hero modifier; no
        // new frame clock or composition-state write during layout.
        val stretchedHeight = (naturalHeight.toLong() +
            stretchPx().coerceAtLeast(0f).roundToInt()).coerceIn(
            constraints.minHeight.toLong(), constraints.maxHeight.toLong(),
        ).toInt()
        val fieldHeight = naturalHeight.toDp()
        val fieldConstraints = Constraints.fixed(width, stretchedHeight)
        val backdrop = subcompose("background") { background(fieldHeight) }.single()
            .measure(fieldConstraints)
        val controls = subcompose("overlay") { overlay(fieldHeight) }.single().measure(fieldConstraints)
        layout(width, stretchedHeight) {
            backdrop.place(0, 0)
            content.place(0, (stretchedHeight - content.height).coerceAtLeast(0))
            controls.place(0, 0)
        }
    }
}

internal fun heroLogoHeight(width: Int, height: Int, ratio: Float): Int =
    if (ratio.isFinite() && ratio > 0f && height > 0) {
        (width / ratio).roundToInt().coerceIn(1, height)
    } else {
        height
    }

internal fun heroGenres(genres: List<String>): List<String> = buildList {
    for (raw in genres) {
        val genre = raw.trim()
        if (genre.isNotEmpty() && none { it.equals(genre, ignoreCase = true) }) add(genre)
        if (size == 2) break
    }
}

private data class HeroLoadedLogoAnalysis(val widthPx: Int, val heightPx: Int, val ink: HeroLogoInkProfile?)

@Composable
private fun HeroContentBlock(
    item: MetaPreview,
    layout: HomeHeroLayout,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
    ratingOrder: List<String>,
    compactMeta: Boolean,
    logoDecodeSize: HeroPrefetchSize?,
    logoPresentation: HeroLogoPresentation,
    reducedMotion: Boolean,
    onItemClick: ((MetaPreview) -> Unit)?,
) {
    val logoUrl = item.logo?.takeIf { it.isNotBlank() }
    val logoContext = LocalPlatformContext.current
    val logoSlotHeight = logoPresentation.heightDp.dp
    val logoWidthFraction = logoPresentation.widthFraction
    val logoRequest = remember(logoContext, logoUrl, logoDecodeSize) {
        if (logoUrl == null || logoDecodeSize == null) null else ImageRequest.Builder(logoContext)
            .data(logoUrl)
            .size(logoDecodeSize.widthPx, logoDecodeSize.heightPx)
            .scale(Scale.FIT)
            .build()
    }
    val logoDensity = LocalDensity.current
    var logoLoadError by remember(item.type, item.id, logoRequest) { mutableStateOf(false) }
    var logoAnalysisComplete by remember(item.type, item.id, logoRequest) { mutableStateOf(false) }
    var pendingLogo by remember(item.type, item.id, logoRequest) { mutableStateOf<Image?>(null) }
    var logoAnalysis by remember(item.type, item.id, logoRequest) { mutableStateOf<HeroLoadedLogoAnalysis?>(null) }
    LaunchedEffect(item.type, item.id, logoRequest, pendingLogo) {
        val image = pendingLogo ?: return@LaunchedEffect
        // The already loaded bitmap is examined at most once for this model.
        // Both the sample and result belong to the exact keyed request; no
        // additional image request or rasterization of arbitrary drawables.
        val ink = analyzeLoadedHeroLogoInk(image)
        currentCoroutineContext().ensureActive()
        if (pendingLogo !== image || logoLoadError) return@LaunchedEffect
        logoAnalysis = HeroLoadedLogoAnalysis(image.width, image.height, ink)
        logoAnalysisComplete = true
        pendingLogo = null
    }
    val logoReady = logoAnalysis?.let { analysis ->
        logoDecodeSize?.let { size ->
            val fit = heroLogoGeometry(
                contentWidthPx = size.widthPx / logoWidthFraction,
                preferredWidthFraction = logoWidthFraction,
                maxHeightPx = size.heightPx.toFloat(),
                imageWidthPx = analysis.widthPx.toFloat(),
                imageHeightPx = analysis.heightPx.toFloat(),
                isTablet = layout.isTablet,
                originalPhoneLogo = logoPresentation.originalPhoneLogo,
            )
            isReadableHeroLogo(
                ink = analysis.ink,
                fittedWidthPx = fit.imageWidthPx,
                fittedHeightPx = fit.imageHeightPx,
                slotWidthPx = fit.reservedWidthPx,
                slotHeightPx = fit.reservedHeightPx,
                density = logoDensity.density,
                fontScale = logoDensity.fontScale,
            )
        }
    } == true
    val inlineGenre = !layout.isTablet || layout.heroHeight < 420.dp
    val genres = remember(item.genres, inlineGenre) {
        if (inlineGenre) emptyList() else heroGenres(item.genres)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (reducedMotion) Modifier else Modifier.animateContentSize(alignment = Alignment.BottomCenter)),
        horizontalAlignment = if (layout.isTablet) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        if (genres.isNotEmpty()) {
            Text(
                text = remember(genres) { genres.joinToString("   ·   ").uppercase() },
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 0.17.em,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(9.dp))
        }
        Box(
            modifier = Modifier.fillMaxWidth().heightIn(min = logoSlotHeight).then(
                if (onItemClick == null) Modifier else Modifier.clickable { onItemClick(item) },
            ),
            contentAlignment = if (layout.isTablet) Alignment.BottomStart else Alignment.BottomCenter,
        ) {
            if (logoRequest != null && !logoLoadError) {
                key(logoRequest) {
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = if (logoReady) item.name else null,
                        modifier = Modifier
                            .fillMaxWidth(logoWidthFraction)
                            .height(logoSlotHeight)
                            .graphicsLayer { alpha = if (logoReady) 1f else 0f },
                        alignment = if (layout.isTablet) Alignment.BottomStart else Alignment.BottomCenter,
                        contentScale = ContentScale.Inside,
                        onSuccess = { state ->
                            if (!logoAnalysisComplete && pendingLogo == null) {
                                pendingLogo = state.result.image
                            }
                        },
                        onError = {
                            pendingLogo = null
                            logoAnalysis = null
                            logoAnalysisComplete = true
                            logoLoadError = true
                        },
                    )
                }
            }
            if (!logoReady || logoLoadError) {
                Text(
                    text = item.name,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.displaySmall.copy(
                        lineHeight = 1.08.em,
                        lineBreak = LineBreak.Heading,
                        letterSpacing = (-0.025).em,
                        shadow = Shadow(Color.Black.copy(alpha = 0.4f), Offset(0f, 2f), 8f),
                    ),
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 23.sp,
                        maxFontSize = when {
                            layout.isTablet -> 52.sp
                            layout.heroHeight < 500.dp -> 36.sp
                            else -> 42.sp
                        },
                        stepSize = 1.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Bold,
                    textAlign = if (layout.isTablet) TextAlign.Start else TextAlign.Center,
                    maxLines = if (logoDensity.fontScale >= 1.3f) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // HomeHeroMetaRepository provides one shared detail/ratings result for the carousel.
        // Keep this composable presentation-only so adjacent pages do not start duplicate fetches.
        // The Home hero is a visual entry point; the synopsis remains available in Details.
        // Use the same spacing for loaded logos and fallback titles.
        Spacer(modifier = Modifier.height(12.dp))
        HomeHeroMetaRows(
            item = item,
            isTablet = layout.isTablet,
            compact = compactMeta,
            inlineGenre = inlineGenre,
            showImdbRating = showImdbRating,
            showMdbListRatings = showMdbListRatings,
            ratingOrder = ratingOrder,
        )

    }
}

internal fun homeHeroLayout(
    maxWidthDp: Float,
    viewportHeightDp: Float? = null,
    mobileBelowSectionHeightHintDp: Float? = null,
): HomeHeroLayout {
    val isLandscapeViewport = viewportHeightDp?.let { maxWidthDp > it } == true
    val shortestViewportSideDp = viewportHeightDp?.let { minOf(maxWidthDp, it) } ?: maxWidthDp
    val shouldBoostTabletLandscapeHero = isLandscapeViewport && shortestViewportSideDp >= 600f

    return when {
        maxWidthDp >= 1200f -> HomeHeroLayout(
            isTablet = true,
            heroHeight = tabletHeroHeight(
                baseHeight = (maxWidthDp * 0.42f).dp.coerceIn(360.dp, 440.dp),
                boostForLandscape = shouldBoostTabletLandscapeHero,
            ),
            contentMaxWidth = 640.dp,
            contentWidthFraction = 0.56f,
            contentHorizontalPadding = 56.dp,
            contentVerticalPadding = 22.dp,
            bottomFadeHeight = 190.dp,
            logoWidthFraction = 0.58f,
        )
        maxWidthDp >= 840f -> HomeHeroLayout(
            isTablet = true,
            heroHeight = tabletHeroHeight(
                baseHeight = (maxWidthDp * 0.46f).dp.coerceIn(340.dp, 420.dp),
                boostForLandscape = shouldBoostTabletLandscapeHero,
            ),
            contentMaxWidth = 560.dp,
            contentWidthFraction = 0.62f,
            contentHorizontalPadding = 40.dp,
            contentVerticalPadding = 20.dp,
            bottomFadeHeight = 180.dp,
            logoWidthFraction = 0.56f,
        )
        maxWidthDp >= 600f -> HomeHeroLayout(
            isTablet = true,
            heroHeight = tabletHeroHeight(
                baseHeight = (maxWidthDp * 0.58f).dp.coerceIn(320.dp, 380.dp),
                boostForLandscape = shouldBoostTabletLandscapeHero,
            ),
            contentMaxWidth = 520.dp,
            contentWidthFraction = 0.72f,
            contentHorizontalPadding = 32.dp,
            contentVerticalPadding = 18.dp,
            bottomFadeHeight = 170.dp,
            logoWidthFraction = 0.62f,
        )
        else -> HomeHeroLayout(
            isTablet = false,
            heroHeight = mobileHeroHeight(
                maxWidthDp = maxWidthDp,
                viewportHeightDp = viewportHeightDp,
                mobileBelowSectionHeightHintDp = mobileBelowSectionHeightHintDp,
            ),
            contentMaxWidth = 480.dp,
            contentWidthFraction = 1f,
            contentHorizontalPadding = 24.dp,
            contentVerticalPadding = 16.dp,
            bottomFadeHeight = 220.dp,
            logoWidthFraction = 0.76f,
        )
    }
}

private fun tabletHeroHeight(
    baseHeight: Dp,
    boostForLandscape: Boolean,
): Dp {
    if (!boostForLandscape) return baseHeight

    return (baseHeight.value * TABLET_LANDSCAPE_HERO_HEIGHT_MULTIPLIER).dp
}

private fun mobileHeroHeight(
    maxWidthDp: Float,
    viewportHeightDp: Float?,
    mobileBelowSectionHeightHintDp: Float?,
): Dp {
    val isPortraitViewport = viewportHeightDp?.let { it >= maxWidthDp } != false
    val viewportDrivenHeight = viewportHeightDp?.let { (it * MOBILE_HERO_VIEWPORT_RATIO).dp }
    val widthFallbackHeight = (maxWidthDp * 1.16f).dp
    val baseHeight = if (isPortraitViewport) {
        (maxWidthDp * MOBILE_PORTRAIT_HERO_WIDTH_RATIO).dp
    } else {
        viewportDrivenHeight ?: widthFallbackHeight
    }

    val maxAllowedFromViewportDp = if (viewportHeightDp != null && mobileBelowSectionHeightHintDp != null) {
        viewportHeightDp - mobileBelowSectionHeightHintDp
    } else {
        null
    }
    val cappedHeight = if (maxAllowedFromViewportDp != null) {
        val maxAllowedFromViewport = maxAllowedFromViewportDp.dp
        baseHeight.coerceAtMost(maxAllowedFromViewport)
    } else {
        baseHeight
    }
    val minHeight = if (maxAllowedFromViewportDp != null) {
        minOf(MOBILE_HERO_MIN_HEIGHT_DP, maxAllowedFromViewportDp.coerceAtLeast(0f)).dp
    } else {
        MOBILE_HERO_MIN_HEIGHT_DP.dp
    }

    return cappedHeight.coerceIn(minHeight, MOBILE_HERO_MAX_HEIGHT_DP.dp)
}

// Scroll is in physical pixels. Use the same movement at every density, with
// overscroll handled separately by heroStretchZoom on the parent.
internal fun heroBackgroundScrollScale(scrollOffsetPx: Float, heightPx: Float): Float =
    1f + 0.08f * (scrollOffsetPx / heightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)

private fun heroBackgroundScrollTranslationY(scrollOffsetPx: Float): Float {
    return scrollOffsetPx * HERO_SCROLL_PARALLAX
}

// Read the window's observable Compose motion scale even when the platform
// fallback already reports reduced motion. A live scale change must invalidate
// the hero's composition and rearm/cancel its existing dwell policy.
private fun CoroutineScope.homeHeroReduceMotionEnabled(): Boolean {
    val reduceComposeMotion = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    return reduceComposeMotion || systemReduceMotionEnabled
}

// Observe without consuming input: clicks, vertical scrolling and the existing pager
// gesture remain independent. Wait for every finger to lift, not just the first pointer.
internal fun Modifier.observeHomeHeroTouch(
    observerIdentity: Any?,
    itemCount: Int,
    onTouchChanged: (Boolean) -> Unit,
): Modifier {
    if (itemCount <= 1) return this
    // Observe the same physical gesture through a same-session pager remap.
    return pointerInput(observerIdentity) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            onTouchChanged(true)
            try {
                var pressed = true
                while (pressed) {
                    pressed = awaitPointerEvent(pass = PointerEventPass.Initial).changes.any { it.pressed }
                }
            } finally {
                onTouchChanged(false)
            }
        }
    }
}

private fun Modifier.homeHeroPagerGesture(
    pagerState: PagerState,
    itemCount: Int,
    coroutineScope: CoroutineScope,
    isRtl: Boolean,
): Modifier {
    if (itemCount <= 1) return this

    return pointerInput(pagerState, itemCount, isRtl) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val widthPx = size.width.toFloat().takeIf { it > 0f } ?: return@awaitEachGesture
            val velocityTracker = VelocityTracker().apply {
                addPosition(down.uptimeMillis, down.position)
            }
            val startPage = pagerState.currentPage
            var totalDx = 0f
            var totalDy = 0f
            var dragging = false

            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                velocityTracker.addPosition(change.uptimeMillis, change.position)

                if (!change.pressed) {
                    if (dragging && change.isConsumed) {
                        // Compose synthesizes a consumed up on pointer cancellation;
                        // an interrupted swipe is not a committed page selection.
                        pagerState.requestScrollToPage(startPage)
                    } else if (dragging) {
                        val targetPage = resolveHeroTargetPage(
                            startPage = startPage,
                            pageCount = pagerState.pageCount,
                            totalDx = totalDx,
                            velocityX = velocityTracker.calculateVelocity().x,
                            widthPx = widthPx,
                        )
                        coroutineScope.launch {
                            if (coroutineScope.homeHeroReduceMotionEnabled()) pagerState.scrollToPage(targetPage)
                            else pagerState.animateScrollToPage(targetPage)
                        }
                    }
                    break
                }

                val delta = change.position - change.previousPosition
                val logicalDx = if (isRtl) -delta.x else delta.x
                totalDx += logicalDx
                totalDy += delta.y

                if (!dragging) {
                    val horizontalDrag =
                        abs(totalDx) > viewConfiguration.touchSlop && abs(totalDx) > abs(totalDy)
                    val verticalDrag =
                        abs(totalDy) > viewConfiguration.touchSlop && abs(totalDy) > abs(totalDx)

                    when {
                        verticalDrag -> break
                        horizontalDrag -> dragging = true
                        else -> continue
                    }
                }

                pagerState.dispatchRawDelta(-logicalDx)
                change.consume()
            }
        }
    }
}

private fun resolveHeroTargetPage(
    startPage: Int,
    pageCount: Int,
    totalDx: Float,
    velocityX: Float,
    widthPx: Float,
): Int {
    val thresholdPassed = abs(totalDx) > widthPx * HERO_SWIPE_THRESHOLD_FRACTION ||
        abs(velocityX) > HERO_SWIPE_VELOCITY_THRESHOLD
    if (!thresholdPassed) return startPage

    val currentPage = startPage.coerceIn(0, pageCount - 1)
    return when {
        totalDx > 0f -> (currentPage - 1).coerceAtLeast(0)
        totalDx < 0f -> (currentPage + 1).coerceAtMost(pageCount - 1)
        else -> currentPage
    }
}
