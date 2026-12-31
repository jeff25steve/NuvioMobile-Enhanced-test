package com.nuvio.app.features.details

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.nuvio.app.core.i18n.localizedShortMonthName
import com.nuvio.app.core.ui.SkeletonPosterRow
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.landscapePosterHeightForWidth
import com.nuvio.app.core.ui.landscapePosterWidth
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.skeleton
import com.nuvio.app.features.details.components.DetailPosterRailSection
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.details.components.ExpandableDescription
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun isPersonAddonAllowedNow(): Boolean {
    val settings = TmdbSettingsRepository.snapshot()
    return settings.useCredits && OpenMetadata.enabled(settings)
}

private sealed interface PersonDetailUiState {
    data object Loading : PersonDetailUiState
    data class Success(val personDetail: PersonDetail, val providerOrderedKeys: List<String>?, val requiresAddonPermission: Boolean, val sourceIsCurrent: () -> Boolean, val independentPublic: PersonDetail? = null, val rawPage: PersonCreditPageData? = null) : PersonDetailUiState
    data class Error(val message: String) : PersonDetailUiState
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
fun PersonDetailScreen(
    personId: Int,
    personName: String,
    initialProfilePhoto: String? = null,
    avatarTransitionKey: String? = null,
    preferCrew: Boolean = false,
    onBack: () -> Unit,
    onOpenMeta: (MetaPreview) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
    creditSource: CreditSource? = null,
    routeIsCurrent: () -> Boolean = { true },
) {
    var retry by remember { mutableStateOf(0) }
    val ownerAccess = rememberCreditPageOwner(listOf(personId, personName, preferCrew, creditSource), retry)
    val owner = ownerAccess.owner
    val filmographyIdentity = remember(personId, personName, preferCrew, creditSource, owner?.key) { Any() }
    var creditGridOpen by remember(filmographyIdentity) { mutableStateOf(false) }
    var creditGridSession by remember(filmographyIdentity) { mutableStateOf(Any(), referentialEqualityPolicy()) }
    fun closeCreditGrid() { creditGridSession = Any(); creditGridOpen = false }
    var uiState by remember(personId, personName, preferCrew, creditSource, owner?.key) {
        mutableStateOf<PersonDetailUiState>(PersonDetailUiState.Loading, referentialEqualityPolicy())
    }
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val resolvedAvatarTransitionKey = avatarTransitionKey ?: castAvatarSharedTransitionKey(personId)
    val tmdbSettings by remember {
        TmdbSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val playerSettings by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val addonAllowed = tmdbSettings.useCredits && !playerSettings.privateViewingEnabled && OpenMetadata.enabled(tmdbSettings)

    val pagingScope = rememberCoroutineScope()
    var pageJob by remember(filmographyIdentity, retry, addonAllowed) { mutableStateOf<Job?>(null) }
    var pageAttempt by remember(filmographyIdentity, retry, addonAllowed) { mutableStateOf<Any?>(null) }
    var failedPage by remember(filmographyIdentity, retry, addonAllowed) { mutableStateOf<PublicCreditPageRequest?>(null) }
    DisposableEffect(filmographyIdentity, retry, addonAllowed) {
        onDispose { pageJob?.cancel() }
    }
    val routeActive = routeIsCurrent()
    LaunchedEffect(routeActive) { if (!routeActive) pageJob?.cancel() }

    fun publish(requestOwner: MetadataAccessOwner, detail: PersonCreditPageData) {
        val needsCreditPermission = detail.requiresAddonPermission || detail.publicPaging != null
        if (!requestOwner.isCurrent() || needsCreditPermission && !isPersonAddonAllowedNow()) return
        val admitted = (if (detail.sourceIsCurrent()) detail else detail.withoutRetiredAddon() ?: return).seedPublicWindow()
        if ((uiState as? PersonDetailUiState.Success)?.rawPage === admitted) return
        val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let { repo ->
            repo.ensureLoaded()
            repo.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
        }
        val nextState = PersonDetailUiState.Success(admitted.person.withCustomPosterUrls(pattern),
            admitted.providerOrderedKeys, admitted.requiresAddonPermission, admitted.sourceIsCurrent,
            admitted.independentPublic?.withCustomPosterUrls(pattern), admitted)
        if (admitted.sourceIsCurrent() && (!needsCreditPermission || isPersonAddonAllowedNow())) {
            requestOwner.readIfCurrent { uiState = nextState }
        }
    }

    fun loadMore(expected: PersonCreditPaging, kind: PersonFilmographyKind) {
        val requestOwner = owner ?: return
        if (!routeIsCurrent() || !requestOwner.isCurrent() || !isPersonAddonAllowedNow() || pageAttempt != null) return
        val state = uiState as? PersonDetailUiState.Success ?: return
        val raw = state.rawPage?.takeIf { it.publicPaging === expected } ?: return
        val request = expected.requestFor(kind) ?: return
        val attempt = Any()
        pageAttempt = attempt
        failedPage = null
        pageJob = pagingScope.launch {
            try {
                fun current() = routeIsCurrent() && requestOwner.isCurrent() && isPersonAddonAllowedNow() &&
                    pageAttempt === attempt && uiState === state
                if (!current()) return@launch
                val page = OpenMetadata.publicCreditPage(expected.source, CreditKind.PERSON, requestOwner, request, isCurrentRoute = ::current)
                if (!current()) return@launch
                val advanced = page?.let { raw.appendPublicPage(request, it) }
                if (advanced != null) publish(requestOwner, advanced)
                else failedPage = request
            } finally {
                if (pageAttempt === attempt) { pageAttempt = null; pageJob = null }
            }
        }
    }

    fun resetWindow(expected: PersonCreditPaging) {
        val requestOwner = owner ?: return
        if (!routeIsCurrent() || !requestOwner.isCurrent() || !isPersonAddonAllowedNow() || pageAttempt != null) return
        val raw = (uiState as? PersonDetailUiState.Success)?.rawPage?.takeIf { it.publicPaging === expected } ?: return
        val reset = raw.resetPublicWindow() ?: return
        failedPage = null
        publish(requestOwner, reset)
    }

    LaunchedEffect(personId, personName, preferCrew, creditSource, owner?.key, retry, addonAllowed) {
        val requestOwner = owner ?: return@LaunchedEffect
        if (!requestOwner.isCurrent()) return@LaunchedEffect
        uiState = PersonDetailUiState.Loading
        val detail = resolveCreditPage(
            preferProvider = personId > 0 && TmdbSettingsRepository.hasEffectiveApiCredential(),
            loadPreferred = {
                TmdbMetadataService.fetchPersonDetail(personId = personId, preferCrewCredits = preferCrew)?.let { PersonCreditPageData(it) }
            },
            loadPublic = {
                resolvePublicPersonCreditPage(
                    loadAddon = {
                        AddonPersonMetadata.fetch(personId, requestOwner)?.let { addon ->
                            PersonCreditPageData(addon.person, addon.orderedCredits.map(MetaPreview::stableKey), sourceIsCurrent = addon.isCurrent)
                        }
                    },
                    loadPublic = { missing ->
                        if (creditSource == null && personId <= 0) null
                        else {
                            val origin = creditSource ?: CreditSource()
                            val source = if (missing == null) {
                                OpenMetadata.resolveCreditSource(origin, CreditKind.PERSON, personId.takeIf { it > 0 }, personName, requestOwner)
                            } else {
                                resolveMissingPersonCreditSource(origin, personId) { stripped, exactId ->
                                    OpenMetadata.resolveCreditSource(stripped, CreditKind.PERSON, exactId, null, requestOwner)
                                }
                            }
                            source?.let { admitted ->
                                val credits = OpenMetadata.credits(admitted, CreditKind.PERSON, requestOwner, missing,
                                    initialPage = PublicCreditPageRequest(300, missing))
                                val fallback = credits.person(admitted, personName)
                                PersonCreditPageData(fallback, publicPaging = PersonCreditPaging.start(admitted, missing,
                                    credits.wikiPage?.nextCursor, credits.titles.size))
                            }?.takeIf { page ->
                                val fallback = page.person
                                creditSource != null || fallback.hasFilmography() || page.publicPaging != null ||
                                    !fallback.biography.isNullOrBlank() || !fallback.birthday.isNullOrBlank() ||
                                    !fallback.deathday.isNullOrBlank() || !fallback.placeOfBirth.isNullOrBlank()
                            }
                        }
                    },
                    ownerIsCurrent = requestOwner::isCurrent,
                    addonIsAllowed = ::isPersonAddonAllowedNow,
                    onPartial = { partial -> publish(requestOwner, partial) },
                )
            },
            hasTitles = { it.person.hasFilmography() },
            mergePreferredHeader = { fallback, preferred ->
                fallback.copy(person = mergePreferredPersonCreditHeader(fallback.person, preferred.person))
            },
            ownerIsCurrent = requestOwner::isCurrent,
        )
        if (detail != null) {
            publish(requestOwner, detail)
        } else if (requestOwner.isCurrent()) {
            val message = getString(Res.string.person_load_failed, personName)
            requestOwner.readIfCurrent { uiState = PersonDetailUiState.Error(message) }
        }
    }

    // Observe real installed-source updates only while this route is composed.
    val installedAddons by AddonRepository.uiState.collectAsStateWithLifecycle()
    val admittedState = installedAddons.let {
        val state = uiState
        if (state !is PersonDetailUiState.Success) state
        else if ((state.requiresAddonPermission || state.rawPage?.publicPaging != null) && !addonAllowed) null
        else if (state.sourceIsCurrent()) state
        else state.independentPublic?.let { independent ->
            PersonDetailUiState.Success(independent, null, false, { true }, rawPage = state.rawPage?.withoutRetiredAddon())
        }
    }
    // Never present a stale owner's local state or permit navigation from it.
    val visibleState = owner?.readIfCurrent { admittedState }
        ?: if (!ownerAccess.admitted) PersonDetailUiState.Error(stringResource(Res.string.person_load_failed, personName))
        else PersonDetailUiState.Loading

    val renderedState = uiState
    val gridVisible = creditGridOpen && visibleState is PersonDetailUiState.Success
    PlatformBackHandler(enabled = gridVisible && routeActive) { closeCreditGrid() }
    LaunchedEffect(visibleState is PersonDetailUiState.Success) {
        if (visibleState !is PersonDetailUiState.Success && creditGridOpen) closeCreditGrid()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        when (val state = visibleState) {
            is PersonDetailUiState.Loading -> PersonDetailSkeleton(
                personId = personId,
                personName = personName,
                profilePhoto = initialProfilePhoto,
                avatarTransitionKey = resolvedAvatarTransitionKey,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
            )
            is PersonDetailUiState.Error -> PersonDetailError(
                message = state.message,
                onRetry = { retry++ },
            )
            is PersonDetailUiState.Success -> {
                val initialGridKeys = remember(state.rawPage?.initialPublicWindow) {
                    state.rawPage?.initialPublicWindow?.person?.let { initial ->
                        personFilmographyCredits(initial.movieCredits, initial.tvCredits).mapTo(mutableSetOf(), MetaPreview::stableKey)
                    }.orEmpty()
                }
                fun currentVisible(): Boolean = uiState === renderedState && routeIsCurrent() &&
                    owner?.isCurrent() == true && state.sourceIsCurrent() &&
                    ((!state.requiresAddonPermission && state.rawPage?.publicPaging == null) || isPersonAddonAllowedNow())
                val renderedGridSession = creditGridSession
                PersonDetailContent(
                    person = state.personDetail,
                    providerOrderedKeys = state.providerOrderedKeys,
                    filmographyIdentity = filmographyIdentity,
                    publicPaging = state.rawPage?.publicPaging,
                    loadingMore = pageAttempt != null,
                    failedPage = failedPage,
                    onLoadMore = { kind -> state.rawPage?.publicPaging?.let { loadMore(it, kind) } },
                    onResetWindow = { state.rawPage?.publicPaging?.let(::resetWindow) },
                    initialGridKeys = initialGridKeys,
                    gridOpen = creditGridOpen,
                    gridSessionIdentity = renderedGridSession,
                    onOpenGrid = { if (currentVisible() && creditGridSession === renderedGridSession) {
                        creditGridSession = Any(); creditGridOpen = true
                    } },
                    onCloseGrid = { if (creditGridSession === renderedGridSession) closeCreditGrid() },
                    surfaceIsCurrent = { creditGridSession === renderedGridSession && currentVisible() },
                    gridIsCurrent = { creditGridOpen && creditGridSession === renderedGridSession && currentVisible() },
                    watchedKeys = watchedUiState.watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    onOpenMeta = { preview -> if (currentVisible()) onOpenMeta(preview) },
                    initialProfilePhoto = initialProfilePhoto,
                    avatarTransitionKey = resolvedAvatarTransitionKey,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
            }

        if (!LocalUseNativeNavigation.current && !gridVisible) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 4.dp, top = 4.dp)
                    .align(Alignment.TopStart),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.action_back),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Exact app-owned callbacks bound to a committed person surface, not framework
 * semantics nodes whose lifecycle or mutable click delegate can change. */
internal class PersonCreditRenderedActions(
    val select: (PersonFilmographyKind) -> Unit,
    val loadMore: (PersonFilmographyKind) -> Unit,
    val resetWindow: () -> Unit,
    val openGrid: () -> Unit,
    val closeGrid: () -> Unit,
    val openGridMeta: (MetaPreview) -> Unit,
    val openPopular: (MetaPreview) -> Unit,
    val openLatest: (MetaPreview) -> Unit,
    val openUpcoming: (MetaPreview) -> Unit,
    val openShelfMeta: (MetaPreview) -> Unit,
)

/** Commit-only admission identity. The screen and tests use the same rendered
 * bindings; callbacks constructed by an abandoned recomposition are not current. */
internal class PersonCreditActionBindings {
    private var epoch: Any? = null
    private var items: List<MetaPreview>? = null
    var current: PersonCreditRenderedActions? = null
        private set

    fun publish(epoch: Any, items: List<MetaPreview>, actions: PersonCreditRenderedActions) {
        this.epoch = epoch
        this.items = items
        current = actions
    }

    fun admits(epoch: Any): Boolean = this.epoch === epoch
    fun admitsGrid(epoch: Any, items: List<MetaPreview>): Boolean = admits(epoch) && this.items === items

    fun clear() {
        epoch = null
        items = null
        current = null
    }
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
internal fun PersonDetailContent(
    person: PersonDetail,
    providerOrderedKeys: List<String>?,
    filmographyIdentity: Any,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    onOpenMeta: (MetaPreview) -> Unit,
    initialProfilePhoto: String? = null,
    avatarTransitionKey: String,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    publicPaging: PersonCreditPaging? = null,
    loadingMore: Boolean = false,
    failedPage: PublicCreditPageRequest? = null,
    onLoadMore: (PersonFilmographyKind) -> Unit = {},
    onResetWindow: () -> Unit = {},
    initialGridKeys: Set<String> = emptySet(),
    gridOpen: Boolean = false,
    gridSessionIdentity: Any = filmographyIdentity,
    onOpenGrid: () -> Unit = {},
    onCloseGrid: () -> Unit = {},
    surfaceIsCurrent: () -> Boolean = { true },
    gridIsCurrent: () -> Boolean = { gridOpen },
    actionBindings: PersonCreditActionBindings = remember(filmographyIdentity) { PersonCreditActionBindings() },
) {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val isLandscapeShelfMode = posterCardStyle.catalogLandscapeModeEnabled
    val skeletonPosterWidth = if (isLandscapeShelfMode) {
        landscapePosterWidth(posterCardStyle.widthDp)
    } else {
        posterCardStyle.widthDp.dp
    }
    val skeletonPosterHeight = if (isLandscapeShelfMode) {
        landscapePosterHeightForWidth(skeletonPosterWidth)
    } else {
        posterCardStyle.heightDp.dp
    }
    val accentColor = MaterialTheme.colorScheme.primary

    val projection = remember(PersonCreditReferenceKey(person.movieCredits), PersonCreditReferenceKey(person.tvCredits)) {
        personFilmographyProjection(person.movieCredits, person.tvCredits)
    }
    val canFilter = projection.canFilter || publicPaging?.let { paging ->
        (person.movieCredits.isNotEmpty() || paging.requestFor(PersonFilmographyKind.Movies) != null) &&
            (person.tvCredits.isNotEmpty() || paging.requestFor(PersonFilmographyKind.Series) != null)
    } == true
    val allowUnloaded = canFilter && !projection.canFilter
    val filmographySelection = rememberPersonFilmographySelection(filmographyIdentity, canFilter)
    val selectedKind = projection.effective(filmographySelection.value, allowUnloaded)
    val allCredits = projection.allCredits

    val todayDate = remember { CurrentDateProvider.todayIsoDate() }

    val popularCredits = remember(PersonCreditReferenceKey(allCredits), providerOrderedKeys) {
        orderPersonCreditPage(allCredits, providerOrderedKeys)
    }
    val providerOrdered = providerOrderedKeys != null

    val latestCredits = remember(PersonCreditReferenceKey(allCredits), todayDate) {
        allCredits
            .filter { credit ->
                val date = credit.rawReleaseDate
                date != null && date <= todayDate
            }
            .sortedByDescending { it.rawReleaseDate ?: "" }
    }

    val upcomingCredits = remember(PersonCreditReferenceKey(allCredits), todayDate) {
        allCredits
            .filter { credit ->
                val date = credit.rawReleaseDate
                date != null && date > todayDate
            }
            .sortedBy { it.rawReleaseDate ?: "" }
    }

    // Filter the existing admitted rails after their established provider/date ordering.
    // The All view reuses the original lists, and switching type never refetches or resorts.
    val visiblePopular = remember(PersonCreditReferenceKey(projection), PersonCreditReferenceKey(popularCredits), selectedKind, allowUnloaded) { projection.filterRail(popularCredits, selectedKind, allowUnloaded) }
    val visibleLatest = remember(PersonCreditReferenceKey(projection), PersonCreditReferenceKey(latestCredits), selectedKind, allowUnloaded) { projection.filterRail(latestCredits, selectedKind, allowUnloaded) }
    val visibleUpcoming = remember(PersonCreditReferenceKey(projection), PersonCreditReferenceKey(upcomingCredits), selectedKind, allowUnloaded) { projection.filterRail(upcomingCredits, selectedKind, allowUnloaded) }

    val canOpenGrid = visiblePopular.size >= 8 || publicPaging?.requestFor(selectedKind) != null ||
        publicPaging?.isOlderWindow == true
    val gridItems = remember(PersonCreditReferenceKey(visiblePopular), publicPaging?.windowGeneration, initialGridKeys) {
        if (publicPaging?.isOlderWindow == true) visiblePopular.filterNot { it.stableKey() in initialGridKeys }
        else visiblePopular
    }
    val actionEpoch = remember(filmographyIdentity, gridSessionIdentity) { PersonCreditActionEpoch() }
    val renderedAction = actionEpoch.capture()
    val renderedGridEpoch = remember(filmographyIdentity, gridSessionIdentity, gridOpen, selectedKind, publicPaging?.windowGeneration,
        PersonCreditReferenceKey(projection)) { Any() }
    val surfaceAlive = remember(filmographyIdentity, actionBindings) { mutableStateOf(true) }
    DisposableEffect(filmographyIdentity, actionBindings) {
        onDispose {
            surfaceAlive.value = false
            actionBindings.clear()
        }
    }
    fun actionCurrent(): Boolean = surfaceAlive.value && surfaceIsCurrent() && actionEpoch.admits(renderedAction) &&
        actionBindings.admits(renderedGridEpoch)
    fun gridActionCurrent(): Boolean = gridOpen && actionCurrent() && gridIsCurrent() && actionBindings.admitsGrid(renderedGridEpoch, gridItems)
    fun shelfActionCurrent(): Boolean = !gridOpen && actionCurrent() && !gridIsCurrent()
    fun selectKind(kind: PersonFilmographyKind) {
        if (filmographySelection.value != kind) {
            actionEpoch.retire()
            filmographySelection.value = kind
        }
    }
    fun currentSurface() = if (gridOpen) gridActionCurrent() else shelfActionCurrent()
    val actions = PersonCreditRenderedActions(
        select = { if (currentSurface()) selectKind(it) },
        loadMore = { if (currentSurface()) onLoadMore(it) },
        resetWindow = { if (currentSurface()) onResetWindow() },
        openGrid = { if (canOpenGrid && shelfActionCurrent()) onOpenGrid() },
        closeGrid = { if (gridActionCurrent()) onCloseGrid() },
        openGridMeta = { item -> if (gridActionCurrent() && gridItems.any { it === item }) onOpenMeta(item) },
        openPopular = { item -> if (shelfActionCurrent() && visiblePopular.any { it === item }) onOpenMeta(item) },
        openLatest = { item -> if (shelfActionCurrent() && visibleLatest.any { it === item }) onOpenMeta(item) },
        openUpcoming = { item -> if (shelfActionCurrent() && visibleUpcoming.any { it === item }) onOpenMeta(item) },
        openShelfMeta = { item -> if (shelfActionCurrent() &&
            (visiblePopular.any { it === item } || visibleLatest.any { it === item } || visibleUpcoming.any { it === item })) onOpenMeta(item) },
    )
    SideEffect { actionBindings.publish(renderedGridEpoch, gridItems, actions) }

    val scrollState = rememberScrollState()
    val haptic = LocalHapticFeedback.current

    // Hero collapse: 0 = fully expanded, 1 = fully collapsed
    val collapseProgress by remember {
        derivedStateOf {
            (scrollState.value / HERO_COLLAPSE_SCROLL_RANGE).coerceIn(0f, 1f)
        }
    }

    val shouldTriggerCatalogHaptic by remember {
        derivedStateOf { scrollState.value >= HAPTIC_TRIGGER_SCROLL_THRESHOLD_PX }
    }
    var didTriggerCatalogHaptic by remember(person.tmdbId) { mutableStateOf(false) }
    LaunchedEffect(shouldTriggerCatalogHaptic, didTriggerCatalogHaptic) {
        if (shouldTriggerCatalogHaptic && !didTriggerCatalogHaptic) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            didTriggerCatalogHaptic = true
        }
    }

    val accentGradient = remember(accentColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to accentColor.copy(alpha = 0.18f),
                0.15f to accentColor.copy(alpha = 0.10f),
                0.30f to accentColor.copy(alpha = 0.04f),
                0.50f to Color.Transparent,
            ),
        )
    }

    key(filmographyIdentity) {
        val shelfState = rememberSaveableStateHolder()
        if (gridOpen) {
            val footer: (@Composable () -> Unit)? = if (publicPaging?.requestFor(selectedKind) != null ||
                publicPaging?.isOlderWindow == true) {
                {
                    PersonCreditLoadMoreControl(publicPaging, selectedKind, loadingMore, failedPage,
                        actions.loadMore, actions.resetWindow, Modifier.fillMaxWidth().padding(bottom = nuvioSafeBottomPadding(8.dp)))
                }
            } else null
            val header: (@Composable () -> Unit)? = if (canFilter) {
                {
                    PersonFilmographyFilterControl(true, selectedKind, actions.select,
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            } else null
            CreditRailGrid(
                title = stringResource(Res.string.person_detail_credits),
                subtitle = person.name,
                items = gridItems,
                watchedKeys = watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                onBack = actions.closeGrid,
                onOpenMeta = actions.openGridMeta,
                pageIdentity = if (gridItems.isEmpty()) null else selectedKind to (publicPaging?.windowGeneration ?: 0L),
                pageCountOnly = publicPaging?.isOlderWindow == true,
                emptyPageMessage = stringResource(Res.string.person_no_loaded_credits),
                pageFooter = footer,
                headerContent = header,
            )
        } else shelfState.SaveableStateProvider("person-credit-shelves") {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(accentGradient),
                )

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useWideLayout = maxWidth >= PERSON_DETAIL_WIDE_LAYOUT_MIN_WIDTH
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(),
                    ) {
                        if (useWideLayout) {
                            WidePersonDetailContent(
                                person = person,
                                providerOrdered = providerOrdered,
                                popularCredits = visiblePopular,
                                latestCredits = visibleLatest,
                                upcomingCredits = visibleUpcoming,
                                filmographyCanFilter = canFilter,
                                filmographyKind = selectedKind,
                                onFilmographyKind = actions.select,
                                publicPaging = publicPaging,
                                loadingMore = loadingMore,
                                failedPage = failedPage,
                                onLoadMore = actions.loadMore,
                                onResetWindow = actions.resetWindow,
                                canOpenGrid = canOpenGrid,
                                onOpenGrid = actions.openGrid,
                                watchedKeys = watchedKeys,
                                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                onOpenMeta = actions.openShelfMeta,
                                fallbackProfilePhoto = initialProfilePhoto,
                                avatarTransitionKey = avatarTransitionKey,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(scrollState)
                                    .windowInsetsPadding(WindowInsets.statusBars)
                                    .padding(top = 48.dp),
                            ) {
                                HeroSection(
                                    person = person,
                                    collapseProgress = collapseProgress,
                                    fallbackProfilePhoto = initialProfilePhoto,
                                    avatarTransitionKey = avatarTransitionKey,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                )

                                if (canFilter) {
                                    Spacer(modifier = Modifier.height(24.dp))
                                    PersonFilmographyFilterControl(
                                        canFilter = true,
                                        selected = selectedKind,
                                        onSelect = actions.select,
                                        modifier = Modifier.padding(horizontal = 20.dp),
                                    )
                                }

                                if (visiblePopular.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(if (canFilter) 12.dp else 24.dp))
                                    DetailPosterRailSection(
                                        title = stringResource(if (person.tmdbId > 0 && !providerOrdered) Res.string.person_popular else Res.string.person_detail_credits),
                                        items = visiblePopular,
                                        watchedKeys = watchedKeys,
                                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                        headerHorizontalPadding = 20.dp,
                                        onViewAllClick = actions.openGrid.takeIf { canOpenGrid },
                                        onPosterClick = actions.openPopular,
                                    )
                                }

                                if (visiblePopular.isEmpty()) PersonCreditLoadMoreControl(publicPaging, selectedKind, loadingMore, failedPage,
                                    actions.loadMore, actions.resetWindow, Modifier.align(Alignment.CenterHorizontally))

                                if (visibleLatest.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(24.dp))
                                    DetailPosterRailSection(
                                        title = stringResource(Res.string.person_latest),
                                        items = visibleLatest,
                                        watchedKeys = watchedKeys,
                                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                        headerHorizontalPadding = 20.dp,
                                        onPosterClick = actions.openLatest,
                                    )
                                }

                                if (visibleUpcoming.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(24.dp))
                                    DetailPosterRailSection(
                                        title = stringResource(Res.string.person_upcoming),
                                        items = visibleUpcoming,
                                        watchedKeys = watchedKeys,
                                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                        headerHorizontalPadding = 20.dp,
                                        onPosterClick = actions.openUpcoming,
                                    )
                                }

                                PersonCreditSources(person.mazePersonId, Modifier.padding(horizontal = 12.dp))
                                Spacer(modifier = Modifier.height(32.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A narrowing to one kind also retires the previous inaccessible selection. */
@Composable
internal fun rememberPersonFilmographySelection(
    ownerIdentity: Any,
    canFilter: Boolean,
): MutableState<PersonFilmographyKind> = remember(ownerIdentity, canFilter) {
    mutableStateOf(PersonFilmographyKind.All)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonFilmographyFilterControl(
    canFilter: Boolean,
    selected: PersonFilmographyKind,
    onSelect: (PersonFilmographyKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!canFilter) return
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (kind in PersonFilmographyKind.entries) {
            FilterChip(
                selected = selected == kind,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                onClick = { onSelect(kind) },
                label = {
                    Text(stringResource(when (kind) {
                        PersonFilmographyKind.All -> Res.string.library_filter_all_types
                        PersonFilmographyKind.Movies -> Res.string.media_movies
                        PersonFilmographyKind.Series -> Res.string.media_series
                    }))
                },
            )
        }
    }
}

/** Contextual continuation only after a verified public sentinel. No scroll
 * trigger or automatic request, and the previous first window remains reachable. */
@Composable
internal fun PersonCreditLoadMoreControl(
    paging: PersonCreditPaging?,
    selected: PersonFilmographyKind,
    loading: Boolean,
    failedPage: PublicCreditPageRequest?,
    onLoadMore: (PersonFilmographyKind) -> Unit,
    onResetWindow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val request = paging?.requestFor(selected)
    if (request == null && paging?.isOlderWindow != true) return
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (request != null) TextButton(onClick = { onLoadMore(selected) }, enabled = !loading) {
            Text(stringResource(when {
                loading -> Res.string.person_loading_more_credits
                failedPage == request -> Res.string.action_retry
                paging?.reachedCapacity == true -> Res.string.person_browse_older_credits
                else -> Res.string.person_load_more_credits
            }))
        }
        if (paging?.isOlderWindow == true) TextButton(onClick = onResetWindow, enabled = !loading) {
            Text(stringResource(Res.string.person_back_to_first_credits))
        }
    }
}

private val PERSON_DETAIL_WIDE_LAYOUT_MIN_WIDTH = 900.dp
private val PERSON_DETAIL_WIDE_SIDEBAR_WIDTH = 392.dp

private const val HERO_COLLAPSE_SCROLL_RANGE = 220f
private const val HAPTIC_TRIGGER_SCROLL_THRESHOLD_PX = 56

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
private fun WidePersonDetailContent(
    person: PersonDetail,
    providerOrdered: Boolean,
    popularCredits: List<MetaPreview>,
    latestCredits: List<MetaPreview>,
    upcomingCredits: List<MetaPreview>,
    filmographyCanFilter: Boolean,
    filmographyKind: PersonFilmographyKind,
    onFilmographyKind: (PersonFilmographyKind) -> Unit,
    publicPaging: PersonCreditPaging?,
    loadingMore: Boolean,
    failedPage: PublicCreditPageRequest?,
    onLoadMore: (PersonFilmographyKind) -> Unit,
    onResetWindow: () -> Unit,
    canOpenGrid: Boolean,
    onOpenGrid: () -> Unit,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    onOpenMeta: (MetaPreview) -> Unit,
    fallbackProfilePhoto: String?,
    avatarTransitionKey: String,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 34.dp),
    ) {
        PersonIdentitySidebar(
            person = person,
            fallbackProfilePhoto = fallbackProfilePhoto,
            avatarTransitionKey = avatarTransitionKey,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            modifier = Modifier
                .width(PERSON_DETAIL_WIDE_SIDEBAR_WIDTH)
                .fillMaxHeight(),
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = 40.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(34.dp),
        ) {
            if (filmographyCanFilter || popularCredits.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PersonFilmographyFilterControl(
                        canFilter = filmographyCanFilter,
                        selected = filmographyKind,
                        onSelect = onFilmographyKind,
                        modifier = Modifier.padding(end = 20.dp),
                    )
                    if (popularCredits.isNotEmpty()) {
                        DetailPosterRailSection(
                            title = stringResource(if (person.tmdbId > 0 && !providerOrdered) Res.string.person_popular else Res.string.person_detail_credits),
                            items = popularCredits,
                            watchedKeys = watchedKeys,
                            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                            headerHorizontalPadding = 0.dp,
                            onViewAllClick = onOpenGrid.takeIf { canOpenGrid },
                            onPosterClick = { item -> if (popularCredits.any { it === item }) onOpenMeta(item) },
                        )
                    }
                }
            }

            if (popularCredits.isEmpty()) PersonCreditLoadMoreControl(publicPaging, filmographyKind, loadingMore, failedPage,
                onLoadMore, onResetWindow, Modifier.align(Alignment.CenterHorizontally))

            if (latestCredits.isNotEmpty()) {
                DetailPosterRailSection(
                    title = stringResource(Res.string.person_latest),
                    items = latestCredits,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    headerHorizontalPadding = 0.dp,
                    onPosterClick = { item -> if (latestCredits.any { it === item }) onOpenMeta(item) },
                )
            }

            if (upcomingCredits.isNotEmpty()) {
                DetailPosterRailSection(
                    title = stringResource(Res.string.person_upcoming),
                    items = upcomingCredits,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    headerHorizontalPadding = 0.dp,
                    onPosterClick = { item -> if (upcomingCredits.any { it === item }) onOpenMeta(item) },
                )
            }

            PersonCreditSources(person.mazePersonId)
        }
    }
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
private fun PersonIdentitySidebar(
    person: PersonDetail,
    fallbackProfilePhoto: String?,
    avatarTransitionKey: String,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    modifier: Modifier = Modifier,
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val avatarUrl = person.profilePhoto?.takeIf { it.isNotBlank() } ?: fallbackProfilePhoto
    val platformContext = LocalPlatformContext.current
    val avatarRequest = if (!avatarUrl.isNullOrBlank()) {
        remember(platformContext, avatarUrl, avatarTransitionKey) {
            ImageRequest.Builder(platformContext)
                .data(avatarUrl)
                .memoryCacheKey(avatarTransitionKey)
                .placeholderMemoryCacheKey(avatarTransitionKey)
                .diskCacheKey(avatarUrl)
                .build()
        }
    } else {
        null
    }
    val avatarSharedElementModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(key = avatarTransitionKey),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    } else {
        Modifier
    }
    val credits = remember(person.movieCredits, person.tvCredits) {
        personFilmographyCredits(person.movieCredits, person.tvCredits)
    }
    val creditSummary = remember(credits) {
        buildCreditSummary(credits)
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 40.dp, end = 36.dp, top = 40.dp, bottom = 42.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Box(
            modifier = Modifier.size(162.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
            )
            Box(
                modifier = Modifier
                    .then(avatarSharedElementModifier)
                    .size(148.dp)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.40f), CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = avatarRequest ?: avatarUrl,
                        contentDescription = person.name,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Text(
                        text = person.name.initials(),
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Text(
                text = person.name,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 34.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
            person.birthday?.let { birthday ->
                PersonSidebarFact(
                    label = stringResource(Res.string.person_detail_born),
                    value = personBirthLine(birthday = birthday, deathday = person.deathday),
                )
            }
            person.placeOfBirth?.takeIf { it.isNotBlank() }?.let { place ->
                PersonSidebarFact(label = stringResource(Res.string.person_detail_place_of_birth), value = place)
            }
            if (creditSummary.isNotBlank()) {
                PersonSidebarFact(label = stringResource(Res.string.person_detail_credits), value = creditSummary)
            }
        }

        person.biography?.takeIf { it.isNotBlank() }?.let { biography ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                SidebarLabel(text = stringResource(Res.string.person_detail_biography))
                ExpandableDescription(
                    text = biography,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    collapsedMaxLines = 12,
                )
            }
        }
    }
}

@Composable
private fun PersonSidebarFact(
    label: String,
    value: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        SidebarLabel(text = label)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SidebarLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.0.sp,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.70f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
private fun HeroSection(
    person: PersonDetail,
    collapseProgress: Float = 0f,
    fallbackProfilePhoto: String? = null,
    avatarTransitionKey: String,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val avatarSize = lerp(140.dp, 72.dp, collapseProgress)
    val heroScale = 1f - (collapseProgress * 0.12f)
    val heroAlpha = 1f - (collapseProgress * 0.35f)
    val avatarUrl = person.profilePhoto?.takeIf { it.isNotBlank() } ?: fallbackProfilePhoto
    val avatarCacheKey = avatarTransitionKey
    val platformContext = LocalPlatformContext.current
    val avatarRequest = if (!avatarUrl.isNullOrBlank()) {
        remember(platformContext, avatarUrl, avatarCacheKey) {
            ImageRequest.Builder(platformContext)
                .data(avatarUrl)
                .memoryCacheKey(avatarCacheKey)
                .placeholderMemoryCacheKey(avatarCacheKey)
                .diskCacheKey(avatarUrl)
                .build()
        }
    } else {
        null
    }
    val avatarSharedElementModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(
                    key = avatarTransitionKey,
                ),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .graphicsLayer {
                scaleX = heroScale
                scaleY = heroScale
                alpha = heroAlpha
                translationY = -(collapseProgress * 40f)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Profile Photo
        Box(
            modifier = Modifier
                .then(avatarSharedElementModifier)
                .size(avatarSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (!avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = avatarRequest ?: avatarUrl,
                    contentDescription = person.name,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Text(
                    text = person.name.firstOrNull()?.uppercase() ?: "?",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Name
        Text(
            text = person.name,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Personal info
        val infoItems = buildList {
            person.birthday?.let { bday ->
                val age = calculateAge(bday, person.deathday)
                val ageStr = if (age != null) stringResource(Res.string.person_age, age) else ""
                val bdayDisplay = formatDateForDisplay(bday) ?: bday
                val deathDisplay = person.deathday?.let { formatDateForDisplay(it) ?: it }
                val line = if (deathDisplay != null) {
                    buildString {
                        append(stringResource(Res.string.person_born, bdayDisplay, ""))
                        append(" — ")
                        append(stringResource(Res.string.person_died, deathDisplay))
                        append(ageStr)
                    }
                } else {
                    stringResource(Res.string.person_born, bdayDisplay, ageStr)
                }
                add(line)
            }
            person.placeOfBirth?.let { add(it) }
            person.knownFor?.let { add(stringResource(Res.string.person_known_for, it)) }
        }
        if (infoItems.isNotEmpty()) {
            infoItems.forEach { info ->
                Text(
                    text = info,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
            }
        }

        // Biography
        person.biography?.let { bio ->
            Spacer(modifier = Modifier.height(12.dp))
            ExpandableDescription(
                text = bio,
                style = MaterialTheme.typography.bodyMedium.copy(
                    lineHeight = 20.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                collapsedMaxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ─── Loading / Error States ───

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
private fun PersonDetailSkeleton(
    personId: Int,
    personName: String,
    profilePhoto: String? = null,
    avatarTransitionKey: String,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val isLandscapeShelfMode = posterCardStyle.catalogLandscapeModeEnabled
    val skeletonPosterWidth = if (isLandscapeShelfMode) {
        landscapePosterWidth(posterCardStyle.widthDp)
    } else {
        posterCardStyle.widthDp.dp
    }
    val skeletonPosterHeight = if (isLandscapeShelfMode) {
        landscapePosterHeightForWidth(skeletonPosterWidth)
    } else {
        posterCardStyle.heightDp.dp
    }
    val accentColor = MaterialTheme.colorScheme.primary
    val avatarCacheKey = avatarTransitionKey
    val platformContext = LocalPlatformContext.current
    val avatarRequest = if (!profilePhoto.isNullOrBlank()) {
        remember(platformContext, profilePhoto, avatarCacheKey) {
            ImageRequest.Builder(platformContext)
                .data(profilePhoto)
                .memoryCacheKey(avatarCacheKey)
                .placeholderMemoryCacheKey(avatarCacheKey)
                .diskCacheKey(profilePhoto)
                .build()
        }
    } else {
        null
    }
    val accentGradient = remember(accentColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to accentColor.copy(alpha = 0.18f),
                0.15f to accentColor.copy(alpha = 0.10f),
                0.30f to accentColor.copy(alpha = 0.04f),
                0.50f to Color.Transparent,
            ),
        )
    }
    val avatarSharedElementModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(
                    key = avatarTransitionKey,
                ),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(accentGradient),
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            if (maxWidth >= PERSON_DETAIL_WIDE_LAYOUT_MIN_WIDTH) {
                WidePersonDetailSkeleton(
                    personName = personName,
                    profilePhoto = profilePhoto,
                    avatarRequest = avatarRequest,
                    avatarSharedElementModifier = avatarSharedElementModifier,
                    skeletonPosterWidth = skeletonPosterWidth,
                    skeletonPosterHeight = skeletonPosterHeight,
                    skeletonPosterCornerRadius = posterCardStyle.cornerRadiusDp.dp,
                    showPosterLabels = !isLandscapeShelfMode && !posterCardStyle.hideLabelsEnabled,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(top = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .then(avatarSharedElementModifier)
                                .size(140.dp)
                                .skeleton(CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!profilePhoto.isNullOrBlank()) {
                                AsyncImage(
                                    model = avatarRequest ?: profilePhoto,
                                    contentDescription = personName,
                                    modifier = Modifier.matchParentSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            } else {
                                Text(
                                    text = personName.firstOrNull()?.uppercase() ?: "?",
                                    style = MaterialTheme.typography.displayMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = personName,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        SkeletonLine(
                            widthFraction = 0.58f,
                            height = 14.dp,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        SkeletonLine(
                            widthFraction = 0.42f,
                            height = 14.dp,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        SkeletonLine(
                            widthFraction = 0.34f,
                            height = 14.dp,
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        listOf(1.0f, 0.96f, 0.92f, 0.98f, 0.88f, 0.94f, 0.82f, 0.74f).forEachIndexed { index, widthFraction ->
                            SkeletonLine(
                                widthFraction = widthFraction,
                                height = 16.dp,
                            )
                            if (index != 7) {
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(120.dp)
                                .height(18.dp)
                                .skeleton(RoundedCornerShape(4.dp)),
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    SkeletonPosterRow(
                        width = skeletonPosterWidth,
                        height = skeletonPosterHeight,
                        cornerRadius = posterCardStyle.cornerRadiusDp.dp,
                        horizontalPadding = 20.dp,
                        showLabels = !isLandscapeShelfMode && !posterCardStyle.hideLabelsEnabled,
                    )

                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}

@Composable
private fun WidePersonDetailSkeleton(
    personName: String,
    profilePhoto: String?,
    avatarRequest: ImageRequest?,
    avatarSharedElementModifier: Modifier,
    skeletonPosterWidth: Dp,
    skeletonPosterHeight: Dp,
    skeletonPosterCornerRadius: Dp,
    showPosterLabels: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 34.dp),
    ) {
        Column(
            modifier = Modifier
                .width(PERSON_DETAIL_WIDE_SIDEBAR_WIDTH)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = 40.dp, end = 36.dp, top = 40.dp, bottom = 42.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Box(
                modifier = Modifier.size(162.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                )
                Box(
                    modifier = Modifier
                        .then(avatarSharedElementModifier)
                        .size(148.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.40f), CircleShape)
                        .skeleton(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!profilePhoto.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarRequest ?: profilePhoto,
                            contentDescription = personName,
                            modifier = Modifier.matchParentSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Text(
                            text = personName.initials(),
                            style = MaterialTheme.typography.displayMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Text(
                text = personName,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 34.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                repeat(3) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SkeletonLine(widthFraction = 0.34f, height = 10.dp)
                        SkeletonLine(widthFraction = if (it == 1) 0.88f else 0.58f, height = 14.dp)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonLine(
                    widthFraction = 0.32f,
                    height = 10.dp,
                )
                listOf(0.96f, 1f, 0.92f, 0.98f, 0.84f, 0.90f).forEach { widthFraction ->
                    SkeletonLine(widthFraction = widthFraction, height = 16.dp)
                }
            }
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = 40.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(34.dp),
        ) {
            repeat(3) {
                WideSkeletonPosterRail(
                    skeletonPosterWidth = skeletonPosterWidth,
                    skeletonPosterHeight = skeletonPosterHeight,
                    skeletonPosterCornerRadius = skeletonPosterCornerRadius,
                    showPosterLabels = showPosterLabels,
                )
            }
        }
    }
}

@Composable
private fun WideSkeletonPosterRail(
    skeletonPosterWidth: Dp,
    skeletonPosterHeight: Dp,
    skeletonPosterCornerRadius: Dp,
    showPosterLabels: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Box(
            modifier = Modifier
                .width(120.dp)
                .height(18.dp)
                .skeleton(RoundedCornerShape(4.dp)),
        )

        SkeletonPosterRow(
            width = skeletonPosterWidth,
            height = skeletonPosterHeight,
            cornerRadius = skeletonPosterCornerRadius,
            showLabels = showPosterLabels,
        )
    }
}

@Composable
private fun SkeletonLine(
    widthFraction: Float,
    height: Dp,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .skeleton(RoundedCornerShape(4.dp)),
    )
}

@Composable
private fun PersonDetailError(
    message: String,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(Res.string.person_something_wrong),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(stringResource(Res.string.action_retry))
            }
        }
    }
}

// ─── Utility ───

private fun String.initials(): String {
    val parts = trim()
        .split(" ")
        .filter { it.isNotBlank() }
    return parts
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercase() }
        .joinToString("")
        .ifBlank { firstOrNull()?.uppercase() ?: "?" }
}

private fun buildCreditSummary(credits: List<MetaPreview>): String {
    if (credits.isEmpty()) return ""
    val firstYear = credits
        .mapNotNull { it.rawReleaseDate?.take(4)?.toIntOrNull() }
        .minOrNull()
    return buildString {
        append(credits.size)
        append(if (credits.size == 1) " title" else " titles")
        if (firstYear != null) {
            append(" · since ")
            append(firstYear)
        }
    }
}

private fun personBirthLine(birthday: String, deathday: String?): String {
    val birthdayDisplay = formatDateForDisplay(birthday) ?: birthday
    val deathDisplay = deathday?.let { formatDateForDisplay(it) ?: it }
    val age = calculateAge(birthday, deathday)
    return buildString {
        append(birthdayDisplay)
        if (deathDisplay != null) {
            append(" · died ")
            append(deathDisplay)
        }
        if (age != null) {
            append(" · ")
            append(age)
            append(" years")
        }
    }
}

private fun calculateAge(birthday: String, deathday: String?): Int? {
    val birthParts = birthday.split("-").mapNotNull { it.toIntOrNull() }
    if (birthParts.size < 3) return null
    val birthYear = birthParts[0]
    val birthMonth = birthParts[1]
    val birthDay = birthParts[2]

    val endParts = deathday?.split("-")?.mapNotNull { it.toIntOrNull() }
    // Use a rough current date approximation for KMP compatibility
    val endYear: Int
    val endMonth: Int
    val endDay: Int
    if (endParts != null && endParts.size >= 3) {
        endYear = endParts[0]
        endMonth = endParts[1]
        endDay = endParts[2]
    } else {
        // Approximate current date — this is good enough for age display
        endYear = 2026
        endMonth = 4
        endDay = 3
    }

    var age = endYear - birthYear
    if (endMonth < birthMonth || (endMonth == birthMonth && endDay < birthDay)) {
        age--
    }
    return age.takeIf { it >= 0 }
}

private fun formatDateForDisplay(date: String): String? {
    val parts = date.split("-").mapNotNull { it.toIntOrNull() }
    if (parts.size < 3) return null
    val month = parts[1]
    val day = parts[2]
    val year = parts[0]
    return if (month in 1..12) {
        "${localizedShortMonthName(month)} $day, $year"
    } else {
        null
    }
}
