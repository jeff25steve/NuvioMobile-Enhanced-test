package com.nuvio.app.features.details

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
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
import com.nuvio.app.core.ui.landscapePosterHeightForWidth
import com.nuvio.app.core.ui.landscapePosterWidth
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.skeleton
import com.nuvio.app.features.details.components.DetailPosterRailSection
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

private fun isPersonAddonAllowedNow(): Boolean {
    val settings = TmdbSettingsRepository.snapshot()
    return settings.useCredits && OpenMetadata.enabled(settings)
}

private sealed interface PersonDetailUiState {
    data object Loading : PersonDetailUiState
    data class Success(val personDetail: PersonDetail, val providerOrderedKeys: List<String>?, val requiresAddonPermission: Boolean) : PersonDetailUiState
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
) {
    var retry by remember { mutableStateOf(0) }
    val ownerAccess = rememberCreditPageOwner(listOf(personId, personName, preferCrew, creditSource), retry)
    val owner = ownerAccess.owner
    // Filter choice is route/owner-local, never persisted across another person.
    val filmographyIdentity = remember(personId, personName, preferCrew, creditSource, owner?.key) { Any() }
    var uiState by remember(personId, personName, preferCrew, creditSource, owner?.key) {
        mutableStateOf<PersonDetailUiState>(PersonDetailUiState.Loading)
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
                            PersonCreditPageData(addon.person, addon.orderedCredits.map(MetaPreview::stableKey))
                        }
                    },
                    loadPublic = {
                        if (creditSource == null && personId <= 0) null
                        else {
                            val source = OpenMetadata.resolveCreditSource(
                                creditSource ?: CreditSource(), CreditKind.PERSON, personId.takeIf { it > 0 }, personName, requestOwner,
                            )
                            OpenMetadata.credits(source, CreditKind.PERSON, requestOwner).person(source, personName).takeIf { fallback ->
                                creditSource != null || fallback.hasFilmography() ||
                                    !fallback.biography.isNullOrBlank() || !fallback.birthday.isNullOrBlank() ||
                                    !fallback.deathday.isNullOrBlank() || !fallback.placeOfBirth.isNullOrBlank()
                            }
                        }
                    },
                    ownerIsCurrent = requestOwner::isCurrent,
                    addonIsAllowed = ::isPersonAddonAllowedNow,
                )
            },
            hasTitles = { it.person.hasFilmography() },
            mergePreferredHeader = { fallback, preferred ->
                fallback.copy(person = mergePreferredPersonCreditHeader(fallback.person, preferred.person))
            },
            ownerIsCurrent = requestOwner::isCurrent,
        )
        if (!requestOwner.isCurrent() || (detail?.requiresAddonPermission == true && !isPersonAddonAllowedNow())) return@LaunchedEffect
        val nextState = if (detail != null) {
            val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let { repo ->
                repo.ensureLoaded()
                repo.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
            }
            PersonDetailUiState.Success(detail.person.withCustomPosterUrls(pattern), detail.providerOrderedKeys, detail.requiresAddonPermission)
        } else {
            PersonDetailUiState.Error(getString(Res.string.person_load_failed, personName))
        }
        if (detail?.requiresAddonPermission != true || isPersonAddonAllowedNow()) {
            requestOwner.readIfCurrent { uiState = nextState }
        }
    }

    // Never present a stale owner's local state or permit navigation from it.
    val visibleState = owner?.readIfCurrent { uiState }
        ?.takeUnless { it is PersonDetailUiState.Success && it.requiresAddonPermission && !addonAllowed }
        ?: if (!ownerAccess.admitted) PersonDetailUiState.Error(stringResource(Res.string.person_load_failed, personName))
        else PersonDetailUiState.Loading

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
            is PersonDetailUiState.Success -> PersonDetailContent(
                person = state.personDetail,
                providerOrderedKeys = state.providerOrderedKeys,
                filmographyIdentity = filmographyIdentity,
                watchedKeys = watchedUiState.watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                onOpenMeta = { preview ->
                    if (owner?.isCurrent() == true && (!state.requiresAddonPermission || isPersonAddonAllowedNow())) onOpenMeta(preview)
                },
                initialProfilePhoto = initialProfilePhoto,
                avatarTransitionKey = resolvedAvatarTransitionKey,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
            )
            }

        if (!LocalUseNativeNavigation.current) {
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

    val projection = remember(person.movieCredits, person.tvCredits) {
        personFilmographyProjection(person.movieCredits, person.tvCredits)
    }
    val filmographySelection = rememberPersonFilmographySelection(filmographyIdentity, projection.canFilter)
    val selectedKind = projection.effective(filmographySelection.value)
    val allCredits = projection.allCredits

    val todayDate = remember { CurrentDateProvider.todayIsoDate() }

    val popularCredits = remember(allCredits, providerOrderedKeys) {
        orderPersonCreditPage(allCredits, providerOrderedKeys)
    }
    val providerOrdered = providerOrderedKeys != null

    val latestCredits = remember(allCredits, todayDate) {
        allCredits
            .filter { credit ->
                val date = credit.rawReleaseDate
                date != null && date <= todayDate
            }
            .sortedByDescending { it.rawReleaseDate ?: "" }
    }

    val upcomingCredits = remember(allCredits, todayDate) {
        allCredits
            .filter { credit ->
                val date = credit.rawReleaseDate
                date != null && date > todayDate
            }
            .sortedBy { it.rawReleaseDate ?: "" }
    }

    // Filter the existing admitted rails after their established provider/date ordering.
    // The All view reuses the original lists, and switching type never refetches or resorts.
    val visiblePopular = remember(projection, popularCredits, selectedKind) { projection.filterRail(popularCredits, selectedKind) }
    val visibleLatest = remember(projection, latestCredits, selectedKind) { projection.filterRail(latestCredits, selectedKind) }
    val visibleUpcoming = remember(projection, upcomingCredits, selectedKind) { projection.filterRail(upcomingCredits, selectedKind) }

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
                        filmographyCanFilter = projection.canFilter,
                        filmographyKind = selectedKind,
                        onFilmographyKind = { filmographySelection.value = it },
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        onOpenMeta = onOpenMeta,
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

                        if (projection.canFilter) {
                            Spacer(modifier = Modifier.height(24.dp))
                            PersonFilmographyFilterControl(
                                canFilter = true,
                                selected = selectedKind,
                                onSelect = { filmographySelection.value = it },
                                modifier = Modifier.padding(horizontal = 20.dp),
                            )
                        }

                        if (visiblePopular.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(if (projection.canFilter) 12.dp else 24.dp))
                            DetailPosterRailSection(
                                title = stringResource(if (person.tmdbId > 0 && !providerOrdered) Res.string.person_popular else Res.string.person_detail_credits),
                                items = visiblePopular,
                                watchedKeys = watchedKeys,
                                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                headerHorizontalPadding = 20.dp,
                                onPosterClick = onOpenMeta,
                            )
                        }

                        if (visibleLatest.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(24.dp))
                            DetailPosterRailSection(
                                title = stringResource(Res.string.person_latest),
                                items = visibleLatest,
                                watchedKeys = watchedKeys,
                                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                headerHorizontalPadding = 20.dp,
                                onPosterClick = onOpenMeta,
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
                                onPosterClick = onOpenMeta,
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
                            onPosterClick = onOpenMeta,
                        )
                    }
                }
            }

            if (latestCredits.isNotEmpty()) {
                DetailPosterRailSection(
                    title = stringResource(Res.string.person_latest),
                    items = latestCredits,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    headerHorizontalPadding = 0.dp,
                    onPosterClick = onOpenMeta,
                )
            }

            if (upcomingCredits.isNotEmpty()) {
                DetailPosterRailSection(
                    title = stringResource(Res.string.person_upcoming),
                    items = upcomingCredits,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    headerHorizontalPadding = 0.dp,
                    onPosterClick = onOpenMeta,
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
