package com.nuvio.app

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.nuvio.app.core.ui.LocalPosterClickAnchor
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.navigation.PosterNavigationState
import com.nuvio.app.navigation.posterNavigationEntry
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.auth.DeviceSessionRegistration
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.deeplink.AppDeepLink
import com.nuvio.app.core.deeplink.AppDeepLinkRepository
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.core.sync.ProfileSettingsSync
import com.nuvio.app.core.sync.SyncManager
import com.nuvio.app.core.ui.DisintegrationRequestController
import com.nuvio.app.core.ui.NativeTabBridge
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioContinueWatchingActionSheet
import com.nuvio.app.core.ui.NuvioFloatingPrompt
import com.nuvio.app.core.ui.NuvioPosterZoomActionOverlay
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioToastHost
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.PosterZoomOverlayExitAnimation
import com.nuvio.app.core.ui.TrackingListPickerDialog
import com.nuvio.app.core.ui.isLiquidGlassNativeTabBarSupported
import com.nuvio.app.core.ui.localizedContinueWatchingSubtitle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.platformExitApp
import com.nuvio.app.features.addons.AddAddonResult
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.isWaitingForFirstEnabledManifest
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryPlaybackResult
import com.nuvio.app.features.cloud.CloudLibraryPlaybackTargetLookupResult
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.cloudLibraryDisplayArtworkUrl
import com.nuvio.app.features.cloud.playbackVideoId
import com.nuvio.app.features.cloud.providerPosterUrl
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSyncService
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.details.metadataProfileRowKey
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadSubtitles
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.calendar.CalendarEntry
import com.nuvio.app.features.calendar.CalendarScreen
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.buildAddonCatalogRefreshSignature
import com.nuvio.app.features.home.components.HomeHeroTrailerPlaybackController
import com.nuvio.app.features.home.opensDetails
import com.nuvio.app.features.home.components.shouldBlurContinueWatchingArtwork
import com.nuvio.app.features.home.components.continueWatchingRemovalAllowsAction
import com.nuvio.app.features.home.components.hasMatchingContinueWatchingProgress
import com.nuvio.app.features.library.refreshLibraryReleaseScheduleIfStale
import com.nuvio.app.features.library.warmLibraryReleaseSchedule
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryMembershipLookup
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibrarySection
import com.nuvio.app.features.library.rememberLibrarySectionTitleResolver
import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.PendingTrackingMembershipRemoval
import com.nuvio.app.features.library.TrackingMembershipRemovalConfirmationHost
import com.nuvio.app.features.library.executeTrackingMembershipOperation
import com.nuvio.app.features.library.librarySectionItemKey
import com.nuvio.app.features.library.showTrackingMembershipRewriteFeedback
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.library.toMetaPreview
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.membership.MemberAccessRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.usenet.UsenetRepository
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.features.party.PartyEvent
import com.nuvio.app.features.party.PartyMedia
import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.party.PartyScreen
import com.nuvio.app.features.party.PartySync
import com.nuvio.app.features.party.partyMediaKey
import com.nuvio.app.features.player.ExternalPlayerIntentResult
import com.nuvio.app.features.player.externalPlaybackSession
import com.nuvio.app.features.player.infusePlaybackCallbacks
import com.nuvio.app.features.player.recordExternalPlaybackProgress
import com.nuvio.app.features.player.ExternalPlayerPlatform
import com.nuvio.app.features.player.PlayerLaunch
import com.nuvio.app.features.player.PlayerLaunchStore
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.SubtitleLanguageOption
import com.nuvio.app.features.player.prepareExternalPlayerLaunch
import com.nuvio.app.features.player.HostedPlayerRoutePlaceholder
import com.nuvio.app.features.player.LockPlayerToLandscape
import com.nuvio.app.features.player.MiniPlayerController
import com.nuvio.app.features.player.MiniPlayerHost
import com.nuvio.app.features.player.HidePlayerSystemBars
import com.nuvio.app.features.player.rememberExternalPlayerLauncher
import com.nuvio.app.features.profiles.ProfileEditScreen
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import com.nuvio.app.features.settings.AccountSettingsScreen
import com.nuvio.app.features.settings.AddonsSettingsScreen
import com.nuvio.app.features.settings.ContinueWatchingSettingsScreen
import com.nuvio.app.features.settings.DownloadsSettingsScreen
import com.nuvio.app.features.settings.HomescreenSettingsScreen
import com.nuvio.app.features.settings.LicensesAttributionsSettingsScreen
import com.nuvio.app.features.settings.MetaScreenSettingsScreen
import com.nuvio.app.features.settings.PluginsSettingsScreen
import com.nuvio.app.features.settings.SupportersContributorsSettingsScreen
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.whatsnew.WhatsNewSettingsScreen
import com.nuvio.app.features.streams.BingeGroupCacheRepository
import com.nuvio.app.features.streams.StreamAutoPlayPolicy
import com.nuvio.app.features.streams.StreamLaunch
import com.nuvio.app.features.streams.PlaybackAvailability
import com.nuvio.app.features.streams.rememberPlaybackAvailability
import com.nuvio.app.features.streams.StreamLaunchStore
import com.nuvio.app.features.streams.StreamsRepository
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingMembershipApplyResult
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.toggleTrackingLibraryMembership
import com.nuvio.app.features.updater.AppUpdaterHost
import com.nuvio.app.features.updater.AppUpdaterPlatform
import com.nuvio.app.features.updater.rememberAppUpdaterController
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingActions
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.ResumePromptRepository
import com.nuvio.app.features.watchprogress.ResumePromptOwner
import com.nuvio.app.features.watchprogress.rememberResumePromptItem
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressSourceCoordinator
import com.nuvio.app.features.watchprogress.continueWatchingItemKey
import com.nuvio.app.features.watchprogress.nextUpDismissKey
import com.nuvio.app.features.watchprogress.toContinueWatchingItem
import com.nuvio.app.navigation.*
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.features.servers.ServerRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.coroutines.cancellation.CancellationException
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MainAppContent(
    initialTab: AppScreenTab = AppScreenTab.Home,
    initialRoute: AppRoute = TabsRoute,
    useNativeNavigation: Boolean = false,
    useNativeTabBar: Boolean = false,
    useTabletFloatingTabBar: Boolean = false,
    ownsAppRuntime: Boolean = true,
    showLaunchOverlay: Boolean = true,
    onNavigate: ((AppRoute, launchSingleTop: Boolean) -> Unit)? = null,
    onGoBack: (() -> Unit)? = null,
    onReplace: ((AppRoute) -> Unit)? = null,
    onActivate: ((AppScreenTab) -> Unit)? = null,
    onTabTitles: ((home: String, search: String, library: String, profile: String, switchProfile: String, addProfile: String) -> Unit)? = null,
    appGateController: AppGateController? = null,
    onRootContentReady: ((Boolean) -> Unit)? = null,
    canConsumeMetaDeepLinks: () -> Boolean = { true },
    onSwitchProfile: () -> Unit = {},
) {
        val currentMetaDeepLinkGate by rememberUpdatedState(canConsumeMetaDeepLinks)
        val navBackStack = rememberNavBackStack(navigationSavedStateConfiguration, initialRoute)
        val posterNavigation = remember { PosterNavigationState() }
        val posterTransitionEnabled by remember {
            if (isIos) MetaScreenSettingsRepository.ensureLoaded()
            MetaScreenSettingsRepository.uiState
        }.collectMappedAsState { it.posterTransitionEnabled }
        val posterNavigationEnabled = supportsPosterNavigationMotion &&
            posterTransitionEnabled && onNavigate == null
        val routeDisposalDecorator = remember {
            RouteDisposalNavEntryDecorator<NavKey> { key ->
                if (key is AppRoute) disposeRoute(key)
            }
        }
        val navController = remember(navBackStack, onNavigate, onGoBack, onReplace, posterNavigationEnabled) {
            NuvioNavigator(
                backStack = navBackStack,
                onExternalNavigate = onNavigate,
                onExternalBack = onGoBack,
                onExternalReplace = onReplace,
                onLocalNavigate = if (posterNavigationEnabled) { from, to ->
                    posterNavigation.navigate(from, to)
                    prefetchMetaForRoute(to) { detailRoute ->
                        MetaDetailsRepository.load(
                            type = detailRoute.type,
                            id = detailRoute.id,
                            preferredMetaProviderKey = detailRoute.preferredMetaProviderKey,
                            catalogMetaProviderKey = detailRoute.catalogMetaProviderKey,
                        )
                    }
                } else {
                    null
                },
                onLocalPop = if (posterNavigationEnabled) posterNavigation::clear else null,
            )
        }
        val appUpdaterController = rememberAppUpdaterController()
        if (ownsAppRuntime) {
            remember {
                CollectionSyncService.startObserving()
            }
            remember {
                ProfileSettingsSync.startObserving()
            }
        }
        val hapticFeedback = LocalHapticFeedback.current
        val focusManager = LocalFocusManager.current
        val uriHandler = LocalUriHandler.current
        val coroutineScope = rememberCoroutineScope()
        var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
        var searchFocusRequestCount by remember { mutableStateOf(0) }
        val homeScrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val searchScrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val searchListState = rememberLazyListState()
        val libraryScrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val liveTvScrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val settingsRootActionRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val currentRoute = navBackStack.lastOrNull() as? AppRoute
        LaunchedEffect(currentRoute, posterNavigationEnabled) {
            val request = posterNavigation.active
            if (!posterNavigationEnabled || (request != null && currentRoute != request.to)) posterNavigation.clear()
        }
        LaunchedEffect(posterNavigation.active?.to) {
            posterNavigation.active?.to?.let { route ->
                MetaDetailsRepository.load(route.type, route.id, route.preferredMetaProviderKey, route.catalogMetaProviderKey)
            }
        }
        DisposableEffect(posterNavigation) {
            onDispose { posterNavigation.clear() }
        }
        val liquidGlassNativeTabBarEnabled by remember {
            ThemeSettingsRepository.liquidGlassNativeTabBarEnabled
        }.collectAsStateWithLifecycle()
        val liquidGlassNativeTabBarSupported = remember { isLiquidGlassNativeTabBarSupported() }
        var showExitConfirmation by rememberSaveable { mutableStateOf(false) }
        var selectedPosterActionTarget by remember { mutableStateOf<PosterActionTarget?>(null) }
        var selectedPosterAnchor by remember { mutableStateOf<PosterZoomAnchor?>(null) }
        val posterOverlayBackdrop = rememberNuvioBackdrop()
        var selectedContinueWatchingForActions by remember { mutableStateOf<ContinueWatchingItem?>(null) }
        var selectedContinueWatchingZoomAnchor by remember { mutableStateOf<PosterZoomAnchor?>(null) }
        val libraryDisintegrationRequests = remember { DisintegrationRequestController<String>() }
        val continueWatchingDisintegrationRequests = remember { DisintegrationRequestController<String>() }
        var requestedSettingsPageName by rememberSaveable { mutableStateOf<String?>(null) }
        var showLibraryListPicker by remember { mutableStateOf(false) }
        var pickerItem by remember { mutableStateOf<LibraryItem?>(null) }
        var pickerTitle by remember { mutableStateOf("") }
        var pickerTabs by remember { mutableStateOf<List<TrackingLibraryTab>>(emptyList()) }
        var pickerMembership by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
        var pickerPending by remember { mutableStateOf(false) }
        var pickerError by remember { mutableStateOf<String?>(null) }
        var pendingTrackingRemoval by remember { mutableStateOf<PendingTrackingMembershipRemoval?>(null) }
        val trackingListsUpdateFailedMessage = stringResource(Res.string.tracking_lists_update_failed)
        remember { AddonRepository.initialize() }
        val librarySourceMode by remember {
            if (isIos) LibraryRepository.ensureLoaded()
            LibraryRepository.uiState
        }.collectMappedAsState { it.sourceMode }
        val libraryUiStateForBadge by remember {
            LibraryRepository.ensureLoaded()
            LibraryRepository.uiState
        }.collectAsStateWithLifecycle()
        val showLibraryBadge by remember {
            PosterCardStyleRepository.ensureLoaded()
            PosterCardStyleRepository.uiState
        }.collectMappedAsState { it.showLibraryBadge }
        val libraryMembershipLookup = remember(libraryUiStateForBadge, showLibraryBadge) {
            if (showLibraryBadge) LibraryRepository.membershipLookup() else LibraryMembershipLookup.NONE
        }
        LibraryReleaseScheduleWarmupEffect()
        val liveTvSource = remember {
            if (isIos) LiveTvRepository.ensureLoaded()
            LiveTvRepository.uiState
        }
        val liveTvShellState by liveTvSource.collectMappedAsState { it.isLoaded to it.showInNavigation }
        val liveTvLoaded = liveTvShellState.first
        val showLiveTvInNavigation = liveTvShellState.second
        val authenticatedIdentity by AuthRepository.state.collectMappedAsState {
            (it as? AuthState.Authenticated)?.let { auth -> auth.userId to auth.isAnonymous }
        }
        val authenticatedUserId = authenticatedIdentity?.first
        val authenticatedIsAnonymous = authenticatedIdentity?.second
        val openPosterActions: (PosterActionTarget) -> Unit = { target ->
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            focusManager.clearFocus(force = true)
            selectedPosterAnchor = PosterZoomAnchorHolder.consume()
            coroutineScope.launch {
                withFrameNanos { }
                LibraryRepository.ensureLoaded()
                selectedPosterActionTarget = target
            }
        }
        val launchOverlayProfile by ProfileRepository.state.collectMappedAsState { state ->
            state.activeProfile ?: state.profiles.firstOrNull()
        }
        val activeProfileIndex by ProfileRepository.state.collectMappedAsState { it.activeProfile?.profileIndex }
    val playerSettingsSource = remember {
        if (isIos) PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }
    val playerShellSettings by playerSettingsSource.collectMappedAsState { settings ->
        Triple(
            settings.miniPlayerEnabled,
            settings.externalPlayerId,
            StreamAutoPlayPolicy.isEffectivelyEnabled(settings),
        )
    }
    val miniPlayerEnabled = playerShellSettings.first
    val externalPlayerId = playerShellSettings.second
    val streamAutoPlayEnabled = playerShellSettings.third
    var visiblePlayerEntries by remember { mutableIntStateOf(0) }
    val miniPlayerHostEnabled = miniPlayerEnabled && !isIos
    val topPlayerRoute = currentRoute as? PlayerRoute
    val hostedPlayerRoute = MiniPlayerController.hostedRoute(topPlayerRoute, miniPlayerHostEnabled)
    var streamLandscapeLoadingVisible by remember(currentRoute) { mutableStateOf(false) }
    if (currentRoute is PlayerRoute || visiblePlayerEntries > 0 || streamLandscapeLoadingVisible) {
        LockPlayerToLandscape()
        HidePlayerSystemBars()
    }
    val p2pEnabled by remember {
        if (isIos) P2pSettingsRepository.ensureLoaded()
        P2pSettingsRepository.uiState
    }.collectMappedAsState { it.p2pEnabled }
    remember { WatchedRepository.ensureLoaded() }
    val downloadsLoaded by remember {
        if (isIos) DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectMappedAsState { it.isLoaded }
    val completedDownloadKeys by remember { DownloadsRepository.uiState }.collectMappedAsState { state ->
        state.completedItems.map { it.id to it.localFileUri }
    }
    val networkCondition by NetworkStatusRepository.uiState.collectMappedAsState { it.condition }
    val playbackAvailability = rememberPlaybackAvailability()
    val playbackUnavailableMessage = stringResource(Res.string.playback_unavailable_message)
    val downloadedProviderLabel = stringResource(Res.string.provider_downloaded)
    val externalPlayerNotConfiguredText = stringResource(Res.string.external_player_not_configured)
    val externalPlayerUnavailableText = stringResource(Res.string.external_player_unavailable)
    val externalPlayerFailedText = stringResource(Res.string.external_player_failed)
    val failedOpenBrowserText = stringResource(Res.string.settings_trakt_failed_open_browser)
    val cloudLibraryPlayFailedText = stringResource(Res.string.cloud_library_play_failed)
    val cloudLibraryPlayDisabledText = stringResource(Res.string.cloud_library_play_disabled)
    val cloudLibraryPlayNotConnectedText = stringResource(Res.string.cloud_library_play_not_connected)
    val nativeTabHomeTitle = stringResource(Res.string.compose_nav_home)
    val nativeTabSearchTitle = stringResource(Res.string.compose_nav_search)
    val nativeTabLibraryTitle = stringResource(Res.string.compose_nav_library)
    val nativeTabProfileTitle = stringResource(Res.string.compose_nav_profile)
    val nativeSwitchProfileTitle = stringResource(Res.string.compose_settings_root_switch_profile_title)
    val nativeAddProfileTitle = stringResource(Res.string.compose_profile_add_profile)
    val homescreenSettingsTitle = stringResource(Res.string.compose_settings_page_homescreen)
    val metaScreenSettingsTitle = stringResource(Res.string.compose_settings_page_meta_screen)
    val continueWatchingSettingsTitle = stringResource(Res.string.compose_settings_page_continue_watching)
    val debridSettingsTitle = stringResource(Res.string.compose_settings_page_debrid)
    val downloadsTitle = stringResource(Res.string.compose_settings_root_downloads_title)
    val addonsSettingsTitle = stringResource(Res.string.compose_settings_page_addons)
    val pluginsSettingsTitle = stringResource(Res.string.compose_settings_page_plugins)
    val accountSettingsTitle = stringResource(Res.string.compose_settings_page_account)
    val editProfileTitle = stringResource(Res.string.profile_edit_edit_title)
    val pushEditProfile: () -> Unit = { navController.navigate(ProfileEditRoute(editProfileTitle)) }
    val supportersSettingsTitle = stringResource(Res.string.compose_settings_page_supporters_contributors)
    val licensesSettingsTitle = stringResource(Res.string.compose_settings_page_licenses_attributions)
    val whatsNewSettingsTitle = stringResource(Res.string.compose_settings_page_whats_new)
    val collectionsTitle = stringResource(Res.string.collections_header)
    val newCollectionTitle = stringResource(Res.string.collections_new)
    val detailsFallbackTitle = stringResource(Res.string.meta_section_details_title)
    val watchPartyTitle = stringResource(Res.string.party_title)
    val isRemoteLibrarySource = librarySourceMode != LibrarySourceMode.LOCAL
    val appContentGeneration = if (ownsAppRuntime && appGateController != null) {
        val generation by appGateController.contentGeneration.collectAsStateWithLifecycle()
        generation
    } else {
        0
    }
    var initialHomeReady by rememberSaveable(ownsAppRuntime, appContentGeneration) {
        mutableStateOf(!ownsAppRuntime)
    }
    var initialHomeFallbackElapsed by rememberSaveable(ownsAppRuntime, appContentGeneration) {
        mutableStateOf(false)
    }
    var offlineLaunchRouteHandled by rememberSaveable { mutableStateOf(false) }
    var networkToastBaselineReady by rememberSaveable { mutableStateOf(false) }
    var lastNetworkToastCondition by rememberSaveable { mutableStateOf(NetworkCondition.Unknown.name) }
    var watchSourceReconnectPending by remember { mutableStateOf(false) }
    val serversRevision by remember {
        if (isIos) ServerRepository.ensureLoaded()
        ServerRepository.uiState
    }.collectMappedAsState { it.revision }

    LaunchedEffect(appContentGeneration, serversRevision) {
        if (!ownsAppRuntime) return@LaunchedEffect
        if (serversRevision == 0) return@LaunchedEffect
        AddonRepository.uiState
            .map { state -> buildAddonCatalogRefreshSignature(state.addons) }
            .distinctUntilChanged()
            .collectLatest {
                val enabledAddons = AddonRepository.uiState.value.addons.enabledAddons()
                if (enabledAddons.isWaitingForFirstEnabledManifest()) return@collectLatest
                HomeCatalogSettingsRepository.syncCatalogs(enabledAddons)
                HomeRepository.refresh(enabledAddons)
            }
    }

    fun activateTab(tab: AppScreenTab) {
        val destination = if (tab == AppScreenTab.LiveTv && !showLiveTvInNavigation) {
            AppScreenTab.Home
        } else {
            tab
        }
        if (useNativeNavigation && onActivate != null) {
            onActivate(destination)
        } else {
            selectedTab = destination
        }
    }

    val isSettingsPageRequestOwner = !useNativeNavigation || initialTab == AppScreenTab.Settings
    LaunchedEffect(appGateController, isSettingsPageRequestOwner) {
        if (!isSettingsPageRequestOwner) return@LaunchedEffect
        appGateController?.settingsPageRequests?.collect { pageName ->
            requestedSettingsPageName = pageName
        }
    }

    fun handleRootTabClick(tab: AppScreenTab) {
        if (selectedTab != tab) {
            activateTab(tab)
            return
        }

        when (tab) {
            AppScreenTab.Home -> homeScrollToTopRequests.tryEmit(Unit)
            AppScreenTab.Search -> {
                searchFocusRequestCount++
                searchScrollToTopRequests.tryEmit(Unit)
            }
            AppScreenTab.Library -> libraryScrollToTopRequests.tryEmit(Unit)
            AppScreenTab.LiveTv -> liveTvScrollToTopRequests.tryEmit(Unit)
            AppScreenTab.Settings -> settingsRootActionRequests.tryEmit(Unit)
        }
    }

    LaunchedEffect(showLiveTvInNavigation, liveTvLoaded, selectedTab) {
        if (!liveTvLoaded) return@LaunchedEffect
        if (!showLiveTvInNavigation && selectedTab == AppScreenTab.LiveTv) {
            activateTab(AppScreenTab.Home)
        }
    }

    val latestRoute by rememberUpdatedState(currentRoute)
    val latestSelectedTab by rememberUpdatedState(selectedTab)
    val latestHandleRootTabClick by rememberUpdatedState<(AppScreenTab) -> Unit>(::handleRootTabClick)
    LaunchedEffect(
        liquidGlassNativeTabBarSupported,
        liquidGlassNativeTabBarEnabled,
        useNativeNavigation,
        onActivate,
        initialTab,
    ) {
        NativeTabBridge.requestedTabs.collectLatest { requestedTab ->
            val requestedAppTab = requestedTab.toAppScreenTab()
            val liveTvStateForRequest = if (requestedAppTab == AppScreenTab.LiveTv) {
                // Keep this collector alive while the repository warms; a state-keyed restart
                // here could cancel and lose the native tab request that is waiting for loading.
                LiveTvRepository.uiState.first { it.isLoaded }
            } else {
                null
            }
            if (requestedAppTab == AppScreenTab.LiveTv && liveTvStateForRequest?.showInNavigation != true) {
                return@collectLatest
            }
            if (
                useNativeNavigation &&
                latestRoute is TabsRoute &&
                requestedAppTab == latestSelectedTab
            ) {
                latestHandleRootTabClick(requestedAppTab)
            } else if (
                !useNativeNavigation &&
                liquidGlassNativeTabBarSupported &&
                liquidGlassNativeTabBarEnabled
            ) {
                latestHandleRootTabClick(requestedAppTab)
            }
        }
    }

    LaunchedEffect(
        nativeTabHomeTitle,
        nativeTabSearchTitle,
        nativeTabLibraryTitle,
        nativeTabProfileTitle,
        nativeSwitchProfileTitle,
        nativeAddProfileTitle,
        onTabTitles,
    ) {
        NativeTabBridge.publishTabTitles(
            home = nativeTabHomeTitle,
            search = nativeTabSearchTitle,
            library = nativeTabLibraryTitle,
            profile = nativeTabProfileTitle,
        )
        onTabTitles?.invoke(
            nativeTabHomeTitle,
            nativeTabSearchTitle,
            nativeTabLibraryTitle,
            nativeTabProfileTitle,
            nativeSwitchProfileTitle,
            nativeAddProfileTitle,
        )
    }

    LaunchedEffect(initialTab) {
        snapshotFlow { selectedTab }.collectLatest { tab ->
            NativeTabBridge.publishSelectedTab(tab.toNativeNavigationTab())
            if (tab != AppScreenTab.Search) {
                searchFocusRequestCount = 0
            }
        }
    }

    // Home can stay composed underneath other screens/tabs for state preservation, so it isn't a
    // reliable place to detect "the user navigated away" — it may not even be recomposing while
    // hidden. This effect lives at the app-shell root, which is always active, and stops the hero
    // trailer the instant Home is no longer the visible tab/route, regardless of Home's own state.
    LaunchedEffect(selectedTab, currentRoute) {
        if (selectedTab != AppScreenTab.Home || currentRoute !is TabsRoute) {
            HomeHeroTrailerPlaybackController.forceStop()
        }
    }

    var profileSwitchLoading by remember { mutableStateOf(false) }

    val onNavigationProfileSelected: (NuvioProfile) -> Unit = { profile ->
        if (profile.profileIndex != ProfileRepository.state.value.activeProfile?.profileIndex) {
            profileSwitchLoading = true
            NativeTabBridge.publishTabBarVisible(false)
            activateTab(AppScreenTab.Home)
            ProfileRepository.selectProfile(profile.profileIndex)
            SyncManager.pullAllForProfile(profile.profileIndex)
        }
    }

    fun selectTabFromSettingsRoute(tab: AppScreenTab) {
        if (useNativeNavigation) {
            if (tab == AppScreenTab.Settings) {
                NativeTabBridge.requestPopToRoot(AppScreenTab.Settings.name)
            } else {
                activateTab(tab)
            }
            return
        }
        while (navController.currentRoute !is TabsRoute && navController.popBackStack()) Unit
        activateTab(tab)
    }


    val rootContentReady = !ownsAppRuntime || (initialHomeReady && !profileSwitchLoading)
    val launchOverlayVisible = shouldShowMainLaunchOverlay(
        ownsAppRuntime = ownsAppRuntime,
        showLaunchOverlay = showLaunchOverlay,
        rootContentReady = rootContentReady,
        fallbackElapsed = initialHomeFallbackElapsed,
    )
    val launchOverlayState = remember(ownsAppRuntime, showLaunchOverlay) {
        MutableTransitionState(
            launchOverlayVisible,
        )
    }
    launchOverlayState.targetState = launchOverlayVisible

    val reportMainContentReady = shouldReportMainContentReady(
        rootContentReady = rootContentReady,
        overlayIdle = launchOverlayState.isIdle,
        overlayVisible = launchOverlayState.currentState,
    )

    // This publishes already-derived Compose state to the Activity; it is not ongoing
    // coroutine work. SideEffect runs after each successful composition, so the Activity
    // receives the same final Home/overlay readiness that was applied to the UI tree.
    SideEffect {
        if (ownsAppRuntime) {
            onRootContentReady?.invoke(reportMainContentReady)
        }
    }

    LaunchedEffect(
        currentRoute,
        liquidGlassNativeTabBarSupported,
        liquidGlassNativeTabBarEnabled,
        initialHomeReady,
        profileSwitchLoading,
        useNativeNavigation,
        ownsAppRuntime,
    ) {
        if (useNativeNavigation && !ownsAppRuntime) return@LaunchedEffect

        val visible = liquidGlassNativeTabBarSupported &&
            liquidGlassNativeTabBarEnabled &&
            initialHomeReady &&
            !profileSwitchLoading &&
            currentRoute is TabsRoute
        NativeTabBridge.publishTabBarVisible(visible)
    }

    DisposableEffect(useNativeNavigation) {
        onDispose {
            if (!useNativeNavigation) {
                NativeTabBridge.publishTabBarVisible(false)
            }
        }
    }

    LaunchedEffect(appContentGeneration) {
        if (!ownsAppRuntime) return@LaunchedEffect
        InAppLogger.info("App/Runtime", "Starting main app runtime services")
        NetworkStatusRepository.ensureStarted()
        if (!isIos) withFrameNanos { }
        EpisodeReleaseNotificationsRepository.refreshAsync()
        // This timeout is only a visual escape hatch for the launch overlay. It must not
        // promote initialHomeReady or report Activity.reportFullyDrawn: that signal comes only
        // from HomeScreen after a meaningful Home item has actually been laid out.
        kotlinx.coroutines.delay(5_000)
        if (!initialHomeReady) {
            initialHomeFallbackElapsed = true
            InAppLogger.info(
                "App/Runtime",
                "Initial Home overlay fallback elapsed; startup readiness remains pending",
            )
        }
    }

    LaunchedEffect(networkCondition) {
        if (!ownsAppRuntime) return@LaunchedEffect
        val condition = networkCondition
        if (!networkToastBaselineReady) {
            networkToastBaselineReady = true
            lastNetworkToastCondition = condition.name
            return@LaunchedEffect
        }

        val previousConditionName = lastNetworkToastCondition
        if (previousConditionName == condition.name) return@LaunchedEffect
        InAppLogger.info("Network/Status", "condition changed $previousConditionName -> ${condition.name}")

        when (condition) {
            NetworkCondition.NoInternet -> {
                NuvioToastController.show(getString(Res.string.network_no_internet_connection))
            }

            NetworkCondition.ServersUnreachable -> {
                NuvioToastController.show(getString(Res.string.network_cannot_reach_servers))
            }

            NetworkCondition.Online -> {
                if (
                    previousConditionName == NetworkCondition.NoInternet.name ||
                    previousConditionName == NetworkCondition.ServersUnreachable.name
                ) {
                    MemberAccessRepository.refresh()
                    NuvioToastController.show(getString(Res.string.network_back_online))
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }

        lastNetworkToastCondition = condition.name
    }

    LaunchedEffect(
        networkCondition,
        authenticatedUserId,
        authenticatedIsAnonymous,
        activeProfileIndex,
    ) {
        if (!ownsAppRuntime) return@LaunchedEffect
        when (networkCondition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                if (!watchSourceReconnectPending) {
                    InAppLogger.warn("Network/Status", "watch source reconnect pending condition=${networkCondition.name}")
                }
                watchSourceReconnectPending = true
            }

            NetworkCondition.Online -> {
                if (!watchSourceReconnectPending) return@LaunchedEffect

                val profileId = activeProfileIndex
                    ?: ProfileRepository.activeProfileId
                if (authenticatedUserId != null && authenticatedIsAnonymous == false) {
                    if (ProfileRepository.captureProfileSettingsOwner(profileId) == null) return@LaunchedEffect
                    InAppLogger.info("Sync/Foreground", "network restored: requesting foreground pull profile=$profileId")
                    SyncManager.requestForegroundPull(profileId = profileId)
                    watchSourceReconnectPending = false
                } else {
                    InAppLogger.info("Sync/WatchProgress", "network restored: refreshing active watch source profile=$profileId")
                    val result = WatchProgressSourceCoordinator.refreshActiveSource(
                        profileId = profileId,
                        force = true,
                    )
                    if (result.succeeded) {
                        InAppLogger.info("Sync/WatchProgress", "active watch source refreshed profile=$profileId")
                        watchSourceReconnectPending = false
                    } else {
                        InAppLogger.warn("Sync/WatchProgress", "active watch source refresh failed profile=$profileId")
                    }
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    LaunchedEffect(
        initialHomeReady,
        offlineLaunchRouteHandled,
        networkCondition,
        downloadsLoaded,
        completedDownloadKeys,
    ) {
        if (!ownsAppRuntime) return@LaunchedEffect
        if (
            !shouldResolveInitialLaunchRoute(
                initialHomeReady = initialHomeReady,
                offlineLaunchRouteHandled = offlineLaunchRouteHandled,
                downloadsLoaded = downloadsLoaded,
                networkCondition = networkCondition,
            )
        ) return@LaunchedEffect

        when (networkCondition) {
            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> return@LaunchedEffect

            NetworkCondition.Online -> {
                offlineLaunchRouteHandled = true
            }

            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                offlineLaunchRouteHandled = true
                val hasPlayableDownload = DownloadsRepository.uiState.value.completedItems.any {
                    DownloadsRepository.playableLocalFileUri(it) != null
                }
                if (hasPlayableDownload) {
                    activateTab(AppScreenTab.Library)
                    navController.navigate(DownloadsRoute(downloadsTitle)) {
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    // A background profile removal/fallback can change the active index without
    // running the normal selection reload. Use the existing profile gate rather
    // than syncing the new index with the preceding profile's local settings.
    LaunchedEffect(authenticatedUserId, authenticatedIsAnonymous, activeProfileIndex, ownsAppRuntime) {
        val profileId = activeProfileIndex ?: return@LaunchedEffect
        if (ownsAppRuntime && authenticatedUserId != null && authenticatedIsAnonymous == false &&
            ProfileRepository.captureProfileSettingsOwner(profileId) == null
        ) onSwitchProfile()
    }

    LaunchedEffect(authenticatedUserId, authenticatedIsAnonymous, activeProfileIndex) {
        if (!ownsAppRuntime) return@LaunchedEffect
        val syncProfileId = activeProfileIndex?.takeIf {
            authenticatedUserId != null && authenticatedIsAnonymous == false &&
                ProfileRepository.captureProfileSettingsOwner(it) != null
        }
        syncProfileId?.let { profileId ->
            InAppLogger.info("Sync/Foreground", "initial pull profile=$profileId")
            SyncManager.pullAllForProfile(profileId)
        }
        try {
            AppForegroundMonitor.events().collect { visibility ->
                when (visibility) {
                    AppVisibility.Foreground -> {
                        InAppLogger.debug("App/Foreground", "foreground event: refreshing network status")
                        UsenetRepository.onAppForegrounded()
                        NetworkStatusRepository.requestForegroundRefresh()
                        DeviceSessionRegistration.registerIfAuthenticated()
                        MemberAccessRepository.refreshIfStale()
                        refreshLibraryReleaseScheduleIfStale()
                        if (syncProfileId != null && ProfileRepository.captureProfileSettingsOwner(syncProfileId) != null) {
                            SyncManager.startPeriodicNuvioSyncPull(syncProfileId)
                            InAppLogger.debug("Sync/Foreground", "foreground pull requested profile=$syncProfileId")
                            SyncManager.requestForegroundPull(syncProfileId)
                        } else {
                            SyncManager.stopPeriodicNuvioSyncPull()
                        }
                    }
                    AppVisibility.Background -> {
                        UsenetRepository.onAppBackgrounded()
                        SyncManager.stopPeriodicNuvioSyncPull()
                        WatchProgressRepository.flushPendingWrites()
                    }
                }
            }
        } finally {
            SyncManager.stopPeriodicNuvioSyncPull()
        }
    }
    // Ready owner includes auth revision, profile selection revision and installed row
    // identity, not merely a reusable numeric profile slot.
    val resumeRuntimeActive = remember(ownsAppRuntime, appContentGeneration) { MutableStateFlow(ownsAppRuntime) }
    DisposableEffect(resumeRuntimeActive) {
        onDispose { resumeRuntimeActive.value = false }
    }
    var resumePromptLease by remember(ownsAppRuntime, appContentGeneration) {
        mutableStateOf<MetadataAccessOwner?>(null)
    }
    LaunchedEffect(ownsAppRuntime, appContentGeneration) {
        if (!ownsAppRuntime) return@LaunchedEffect
        metadataOwnershipChanges().collectLatest {
            resumePromptLease = captureMetadataAccessOwner()
        }
    }
    val resumePromptOwner = remember(resumePromptLease?.key, appContentGeneration, resumeRuntimeActive) {
        resumePromptLease?.let { lease ->
            ResumePromptOwner(lease, appContentGeneration) {
                resumeRuntimeActive.value &&
                    (appGateController?.contentGeneration?.value ?: 0) == appContentGeneration
            }
        }
    }
    var resumePromptItem by rememberResumePromptItem(resumePromptOwner?.key)
    var lastExternalPlayerLaunch by remember { mutableStateOf<PlayerLaunch?>(null) }
    var lastExternalPlayerContentEndSeconds by remember { mutableStateOf<Double?>(null) }
    val activePlaybackProfileId = activeProfileIndex ?: ProfileRepository.activeProfileId
    val launchExternalPlayer = rememberExternalPlayerLauncher { result ->
        UsenetPlayback.release(lastExternalPlayerLaunch?.sourceUrl)
        if (result != null) {
            val fallbackSession = lastExternalPlayerLaunch?.externalPlaybackSession()
            val contentEndSeconds = lastExternalPlayerContentEndSeconds
            lastExternalPlayerContentEndSeconds = null
            coroutineScope.launch {
                recordExternalPlaybackProgress(
                    result = result,
                    fallbackSession = fallbackSession,
                    contentEndSeconds = contentEndSeconds,
                )
                result.callbackId?.let(infusePlaybackCallbacks::consume)
            }
        }
    }
    val continueWatchingPreferencesUiState by remember {
        ContinueWatchingPreferencesRepository.ensureLoaded()
        ContinueWatchingPreferencesRepository.uiState
    }.collectAsStateWithLifecycle()
    val showResumePromptOnLaunch by ContinueWatchingPreferencesRepository.uiState.collectMappedAsState {
        it.showResumePromptOnLaunch
    }

    LaunchedEffect(
        resumePromptOwner?.key,
        initialHomeReady,
        profileSwitchLoading,
        showResumePromptOnLaunch,
    ) {
        val owner = resumePromptOwner ?: return@LaunchedEffect
        if (!owner.isCurrent()) return@LaunchedEffect
        if (!initialHomeReady || profileSwitchLoading) return@LaunchedEffect
        if (resumePromptItem != null) return@LaunchedEffect
        if (currentRoute is StreamRoute || currentRoute is PlayerRoute || currentRoute is PartyRoute) return@LaunchedEffect
        if (showResumePromptOnLaunch) {
            val item = ResumePromptRepository.consumeResumePrompt(owner)
            if (owner.isCurrent()) resumePromptItem = item
        }
    }

    LaunchedEffect(currentRoute) {
        val inPlaybackFlow = currentRoute is StreamRoute || currentRoute is PlayerRoute || currentRoute is PartyRoute
        if (inPlaybackFlow) {
            resumePromptItem = null
        }
    }

        LaunchedEffect(navController) {
            if (!ownsAppRuntime) return@LaunchedEffect
            AppDeepLinkRepository.pendingDeepLink.collectLatest { deepLink ->
                when (deepLink) {
                    is AppDeepLink.Meta -> {
                        InAppLogger.info("App/DeepLink", "meta type=${deepLink.type} id=${deepLink.id}")
                        suspend fun openRoute(): String {
                            activateTab(AppScreenTab.Home)
                            return openMetaDeepLink(
                                // Native iOS still needs the metadata title before push.
                                requiresNativeRouteTitle = isIos,
                                fallbackTitle = detailsFallbackTitle,
                                fetchTitle = { MetaDetailsRepository.fetch(deepLink.type, deepLink.id)?.name },
                                navigate = { title ->
                                    val previousRoute = navController.currentRoute
                                    navController.navigate(
                                        DetailRoute(
                                            type = deepLink.type,
                                            id = deepLink.id,
                                            title = title,
                                        )
                                    ) {
                                        launchSingleTop = true
                                    }
                                    navController.currentRoute != previousRoute
                                },
                                // Poster navigation already starts the same owner-fenced
                                // load. Otherwise start once after a successful route push.
                                startStandaloneDetailsLoad = if (!isIos && !posterNavigationEnabled) {
                                    { MetaDetailsRepository.load(deepLink.type, deepLink.id) }
                                } else null,
                            )
                        }

                        if (isIos) {
                            val routeTitle = openRoute()
                            InAppLogger.info("App/DeepLink", "meta consumed type=${deepLink.type} id=${deepLink.id} title=$routeTitle")
                            AppDeepLinkRepository.markConsumed(deepLink)
                        } else {
                            consumeMetaDeepLinkWhenReady(
                                readinessChanges = combine(
                                    metadataOwnershipChanges(),
                                    snapshotFlow { currentMetaDeepLinkGate() },
                                ) { _, _ -> Unit },
                                captureOwner = {
                                    if (currentMetaDeepLinkGate()) captureMetadataAccessOwner() else null
                                },
                                isCurrent = { owner -> currentMetaDeepLinkGate() && owner.isCurrent() },
                                isPending = { AppDeepLinkRepository.pendingDeepLink.value == deepLink },
                                open = { openRoute() },
                                consumeIfCurrent = { owner ->
                                    // Only the pending-slot CAS is inside the owner fence;
                                    // navigation and metadata loading stay outside its locks.
                                    val consumed = owner.readIfCurrent {
                                        currentMetaDeepLinkGate() && AppDeepLinkRepository.tryMarkConsumed(deepLink)
                                    } == true
                                    if (consumed) {
                                        InAppLogger.info("App/DeepLink", "meta consumed type=${deepLink.type} id=${deepLink.id}")
                                    }
                                    consumed
                                },
                            )
                        }
                    }

                    is AppDeepLink.AddonInstall -> {
                        InAppLogger.info("App/DeepLink", "addon install url=${InAppLogger.redactUrl(deepLink.manifestUrl)}")
                        activateTab(AppScreenTab.Settings)
                        navController.navigate(AddonsSettingsRoute(addonsSettingsTitle)) {
                            launchSingleTop = true
                        }
                        NuvioToastController.show(getString(Res.string.addons_modal_checking_title))
                        AddonRepository.initialize()
                        when (val result = AddonRepository.addAddon(deepLink.manifestUrl)) {
                            is AddAddonResult.Success -> {
                                InAppLogger.info("App/DeepLink", "addon install success name=${result.manifest.name}")
                                NuvioToastController.show(
                                    getString(Res.string.addons_modal_success_message, result.manifest.name),
                                )
                            }

                            is AddAddonResult.TrackingConsentRequired -> {
                                AddonRepository.requestTrackingConsent(result.manifest)
                            }

                            is AddAddonResult.Error -> {
                                InAppLogger.warn("App/DeepLink", "addon install failed message=${result.message}")
                                NuvioToastController.show(result.message)
                            }
                        }
                        InAppLogger.info("App/DeepLink", "addon install consumed")
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    AppDeepLink.Downloads -> {
                        InAppLogger.info("App/DeepLink", "downloads")
                        activateTab(AppScreenTab.Library)
                        navController.navigate(DownloadsRoute(downloadsTitle)) {
                            launchSingleTop = true
                        }
                        InAppLogger.info("App/DeepLink", "downloads consumed")
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    is AppDeepLink.Party -> {
                        appGateController?.appReady?.first { it }
                        navController.navigate(PartyRoute(code = deepLink.code, title = watchPartyTitle)) {
                            launchSingleTop = true
                        }
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    null -> Unit
                }
            }
        }

        suspend fun openExternalPlayback(
            launch: PlayerLaunch,
            isCurrent: () -> Boolean = { true },
            launchIfCurrent: ((() -> Boolean) -> Boolean)? = null,
        ): Boolean {
            if (!isCurrent()) return false
            val playerSettings = PlayerSettingsRepository.uiState.value
            lastExternalPlayerLaunch = launch
            lastExternalPlayerContentEndSeconds = null

            val bingeGroup = launch.bingeGroup
            if (bingeGroup != null && launch.parentMetaId.isNotBlank()) {
                BingeGroupCacheRepository.save(launch.parentMetaId, bingeGroup)
            }

            val baseRequest = launch.toExternalPlayerPlaybackRequest()
            val shouldForwardSubtitles = playerSettings.externalPlayerForwardSubtitles &&
                !playerSettings.preferredSubtitleLanguage.equals(SubtitleLanguageOption.NONE, ignoreCase = true)
            val shouldSendSkipSegments = playerSettings.externalPlayerSendSkipSegments
            if (shouldForwardSubtitles) {
                StreamsRepository.setOverlayVisible(true, getString(Res.string.streams_loading_subtitles))
            } else if (shouldSendSkipSegments) {
                StreamsRepository.setOverlayVisible(true, getString(Res.string.streams_loading_skip_segments))
            }
            val enrichedRequest = prepareExternalPlayerLaunch(
                request = baseRequest,
                type = launch.contentType ?: launch.parentMetaType,
                videoId = launch.videoId ?: launch.parentMetaId,
                contentId = launch.parentMetaId,
                forwardSubtitles = playerSettings.externalPlayerForwardSubtitles,
                sendSkipSegments = shouldSendSkipSegments,
                preferredLanguage = playerSettings.preferredSubtitleLanguage,
                secondaryLanguage = playerSettings.secondaryPreferredSubtitleLanguage,
                onOverlayMessage = { message -> StreamsRepository.setOverlayVisible(true, message) },
            )
            StreamsRepository.setOverlayVisible(false)
            // Subtitle/segment preparation can suspend; do not hand an obsolete
            // Cloud source URL to another app after a profile/credential change.
            if (!isCurrent()) {
                if (lastExternalPlayerLaunch === launch) {
                    lastExternalPlayerLaunch = null
                    lastExternalPlayerContentEndSeconds = null
                }
                return false
            }
            return when (
                val intentResult = ExternalPlayerPlatform.buildIntent(
                    request = enrichedRequest,
                    playerId = playerSettings.externalPlayerId,
                )
            ) {
                is ExternalPlayerIntentResult.Success -> {
                    val handoff = { launchExternalPlayer(intentResult) }
                    val launched = launchIfCurrent?.invoke(handoff) ?: handoff()
                    if (!launched) {
                        if (launchIfCurrent != null && lastExternalPlayerLaunch === launch) {
                            lastExternalPlayerLaunch = null
                            lastExternalPlayerContentEndSeconds = null
                        }
                        NuvioToastController.show(externalPlayerFailedText)
                    }
                    launched
                }
                ExternalPlayerIntentResult.NotConfigured -> {
                    NuvioToastController.show(externalPlayerNotConfiguredText)
                    false
                }
                ExternalPlayerIntentResult.Failed -> {
                    NuvioToastController.show(externalPlayerFailedText)
                    false
                }
            }.also { launched ->
                if (!launched) UsenetPlayback.release(launch.sourceUrl)
            }
        }

        fun openDownloadedItem(item: DownloadItem) {
            val playerSettings = PlayerSettingsRepository.uiState.value
            val sourceUrl = DownloadsRepository.playableLocalFileUri(item) ?: run {
                // A completed download can be removed outside Nuvio; expose Retry instead of
                // leaving a Play action that silently does nothing.
                DownloadsRepository.markLocalFileUnavailable(item)
                return
            }
            val resumeEntry = item.videoId
                .takeIf { it.isNotBlank() }
                ?.let(WatchProgressRepository::progressForVideo)
                ?.takeIf { it.isResumable }

            val playerLaunch = PlayerLaunch(
                profileId = activePlaybackProfileId,
                title = item.title,
                sourceUrl = sourceUrl,
                sourceHeaders = emptyMap(),
                sourceResponseHeaders = emptyMap(),
                externalSubtitles = DownloadSubtitles.localSubtitles(sourceUrl),
                streamType = null,
                logo = item.logo,
                poster = item.poster,
                background = item.background,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
                episodeTitle = item.episodeTitle,
                episodeThumbnail = item.episodeThumbnail,
                streamTitle = item.streamTitle,
                streamSubtitle = item.streamSubtitle,
                providerName = item.providerName,
                providerAddonId = item.providerAddonId,
                contentType = item.contentType,
                videoId = item.videoId,
                parentMetaId = item.parentMetaId,
                parentMetaType = item.parentMetaType,
                initialPositionMs = resumeEntry?.lastPositionMs?.takeIf { it > 0L } ?: 0L,
                initialProgressFraction = resumeEntry?.progressFraction?.takeIf { it > 0f },
            )
            if (playerSettings.externalPlayerEnabled) {
                coroutineScope.launch { openExternalPlayback(playerLaunch) }
                return
            }
            val launchId = PlayerLaunchStore.put(playerLaunch)
            navController.navigate(PlayerRoute(launchId = launchId, title = playerLaunch.title))
        }

        fun openExternalStreamUrl(url: String): Boolean {
            val opened = runCatching {
                uriHandler.openUri(url)
            }.isSuccess
            if (!opened) {
                NuvioToastController.show(failedOpenBrowserText)
            }
            return opened
        }

        suspend fun launchCloudLibraryFile(
            item: CloudLibraryItem,
            file: CloudLibraryFile,
            resumePositionMs: Long? = null,
            resumeProgressFraction: Float? = null,
            startFromBeginning: Boolean = false,
            isRequestCurrent: () -> Boolean = { true },
        ): Boolean {
            if (!isRequestCurrent()) return false
            val playerSettings = PlayerSettingsRepository.uiState.value
            val playbackProfileId = activePlaybackProfileId
            fun isCloudLaunchCurrent(): Boolean =
                isRequestCurrent() && ProfileRepository.activeProfileId == playbackProfileId &&
                    CloudLibraryRepository.isPlaybackTargetCurrent(item, file)
            return when (
                val resolved = CloudLibraryRepository.resolvePlayback(
                    item = item,
                    file = file,
                )
            ) {
                is CloudLibraryPlaybackResult.Success -> {
                    if (!isCloudLaunchCurrent()) return false
                    val playbackTitle = resolved.filename
                        ?.takeIf { it.isNotBlank() }
                        ?: file.name.ifBlank { item.name }
                    val playerLaunch = PlayerLaunch(
                        profileId = playbackProfileId,
                        title = playbackTitle,
                        sourceUrl = resolved.url,
                        sourceHeaders = resolved.headers,
                        streamTitle = playbackTitle,
                        streamSubtitle = item.name.takeIf { it != playbackTitle },
                        providerName = item.providerName,
                        providerAddonId = "cloud:${item.providerId}",
                        poster = item.providerPosterUrl(),
                        contentType = CloudLibraryContentType,
                        videoId = item.playbackVideoId(file),
                        parentMetaId = item.stableKey,
                        parentMetaType = CloudLibraryContentType,
                        initialPositionMs = if (startFromBeginning) 0L else (resumePositionMs ?: 0L),
                        initialProgressFraction = if (startFromBeginning) null else resumeProgressFraction,
                    )
                    if (playerSettings.externalPlayerEnabled) {
                        openExternalPlayback(playerLaunch, ::isCloudLaunchCurrent) { handoff ->
                            isRequestCurrent() && CloudLibraryRepository.withPlaybackTargetCurrent(item, file, handoff) == true
                        }
                    } else {
                        if (!isRequestCurrent()) return false
                        CloudLibraryRepository.withPlaybackTargetCurrent(item, file) {
                            val launchId = PlayerLaunchStore.put(playerLaunch)
                            navController.navigate(PlayerRoute(launchId = launchId, title = playerLaunch.title))
                            true
                        } == true
                    }
                }

                else -> false
            }
        }

        fun launchPlaybackWithDownloadPreference(
            type: String,
            videoId: String,
            parentMetaId: String,
            parentMetaType: String,
            title: String,
            logo: String?,
            poster: String?,
            background: String?,
            seasonNumber: Int?,
            episodeNumber: Int?,
            episodeTitle: String?,
            episodeThumbnail: String?,
            pauseDescription: String?,
            resumePositionMs: Long?,
            resumeProgressFraction: Float?,
            manualSelection: Boolean,
            startFromBeginning: Boolean,
            forceExternalPlayer: Boolean = false,
            isRequestCurrent: () -> Boolean = { true },
        ) {
            if (!isRequestCurrent()) return
            val playerSettings = PlayerSettingsRepository.uiState.value
            val targetResumePositionMs = if (startFromBeginning) 0L else (resumePositionMs ?: 0L)
            val targetResumeProgressFraction = if (startFromBeginning) null else resumeProgressFraction

            if (!manualSelection) {
                val downloadedItem = DownloadsRepository.findPlayableDownload(
                    parentMetaId = parentMetaId,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    videoId = videoId,
                )
                val localSourceUrl = downloadedItem?.let(DownloadsRepository::playableLocalFileUri)
                if (!localSourceUrl.isNullOrBlank()) {
                    val playerLaunch = PlayerLaunch(
                        profileId = activePlaybackProfileId,
                        title = title,
                        sourceUrl = localSourceUrl,
                        sourceHeaders = emptyMap(),
                        sourceResponseHeaders = emptyMap(),
                        externalSubtitles = DownloadSubtitles.localSubtitles(localSourceUrl),
                        logo = logo,
                        poster = poster,
                        background = background,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        episodeTitle = episodeTitle,
                        episodeThumbnail = episodeThumbnail,
                        streamTitle = downloadedItem.streamTitle.ifBlank { title },
                        streamSubtitle = downloadedItem.streamSubtitle,
                        pauseDescription = pauseDescription,
                        providerName = downloadedItem.providerName.ifBlank { downloadedProviderLabel },
                        providerAddonId = downloadedItem.providerAddonId,
                        contentType = type,
                        videoId = videoId,
                        parentMetaId = parentMetaId,
                        parentMetaType = parentMetaType,
                        initialPositionMs = targetResumePositionMs,
                        initialProgressFraction = targetResumeProgressFraction,
                    )
                    if (!isRequestCurrent()) return
                    if (forceExternalPlayer || playerSettings.externalPlayerEnabled) {
                        coroutineScope.launch { openExternalPlayback(playerLaunch, isRequestCurrent) }
                        return
                    }
                    val launchId = PlayerLaunchStore.put(playerLaunch)
                    navController.navigate(PlayerRoute(launchId = launchId, title = playerLaunch.title))
                    return
                }
            }

            val isPartyMedia = PartyRepository.state.value.party?.media?.key ==
                partyMediaKey(parentMetaType, parentMetaId, seasonNumber, episodeNumber)
            if (!isPartyMedia && !PlaybackAvailability.current().canPlay(type, videoId, parentMetaId, seasonNumber, episodeNumber)) {
                NuvioToastController.show(playbackUnavailableMessage)
                return
            }

            if (!isRequestCurrent()) return
            val streamLaunchId = StreamLaunchStore.put(
                StreamLaunch(
                    profileId = activePlaybackProfileId,
                    type = type,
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
                    pauseDescription = pauseDescription,
                    resumePositionMs = if (startFromBeginning) 0L else resumePositionMs,
                    resumeProgressFraction = targetResumeProgressFraction,
                    manualSelection = manualSelection,
                    startFromBeginning = startFromBeginning,
                    forceExternalPlayer = forceExternalPlayer,
                ),
            )
            navController.navigate(
                StreamRoute(launchId = streamLaunchId, title = title),
            )
        }

        fun openPartyMedia(media: PartyMedia) {
            if (navController.currentRoute is PlayerRoute) navController.popBackStack()
            val resumePositionMs = PartyRepository.playback.value
                ?.takeIf { it.mediaKey == null || it.mediaKey == media.key }
                ?.let { PartySync.expectedPositionMs(it, PartyRepository.nowMs()) }
            launchPlaybackWithDownloadPreference(
                type = media.type,
                videoId = media.videoId ?: media.metaId,
                parentMetaId = media.metaId,
                parentMetaType = media.metaType,
                title = media.title,
                logo = media.logo,
                poster = media.poster,
                background = media.background,
                seasonNumber = media.season,
                episodeNumber = media.episode,
                episodeTitle = media.episodeTitle,
                episodeThumbnail = null,
                pauseDescription = null,
                resumePositionMs = resumePositionMs,
                resumeProgressFraction = null,
                manualSelection = true,
                startFromBeginning = resumePositionMs == null,
            )
        }

        val onPlay: ContentPlayAction =
            { type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, seasonNumber, episodeNumber, episodeTitle, episodeThumbnail, pauseDescription, resumePositionMs ->
                launchPlaybackWithDownloadPreference(
                    type = type,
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
                    pauseDescription = pauseDescription,
                    resumePositionMs = resumePositionMs,
                    resumeProgressFraction = null,
                    manualSelection = false,
                    startFromBeginning = false,
                )
            }

        val onPlayManually: ContentPlayAction =
            { type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, seasonNumber, episodeNumber, episodeTitle, episodeThumbnail, pauseDescription, resumePositionMs ->
                launchPlaybackWithDownloadPreference(
                    type = type,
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
                    pauseDescription = pauseDescription,
                    resumePositionMs = resumePositionMs,
                    resumeProgressFraction = null,
                    manualSelection = true,
                    startFromBeginning = false,
                )
            }


        val onPlayExternally: ContentPlayAction =
            { type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, seasonNumber, episodeNumber, episodeTitle, episodeThumbnail, pauseDescription, resumePositionMs ->
                launchPlaybackWithDownloadPreference(
                    type = type,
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
                    pauseDescription = pauseDescription,
                    resumePositionMs = resumePositionMs,
                    resumeProgressFraction = null,
                    manualSelection = false,
                    startFromBeginning = false,
                    forceExternalPlayer = true,
                )
            }

        val onPlayFromStart: ContentPlayAction =
            { type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, seasonNumber, episodeNumber, episodeTitle, episodeThumbnail, pauseDescription, _ ->
                launchPlaybackWithDownloadPreference(
                    type = type,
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
                    pauseDescription = pauseDescription,
                    resumePositionMs = 0L,
                    resumeProgressFraction = null,
                    manualSelection = false,
                    startFromBeginning = true,
                )
            }
        LaunchedEffect(Unit) {
            if (!ownsAppRuntime) return@LaunchedEffect
            PartyRepository.events.collect { event ->
                val message = when (event) {
                    is PartyEvent.MemberJoined -> getString(Res.string.party_member_joined, event.name)
                    is PartyEvent.MemberLeft -> getString(Res.string.party_member_left, event.name)
                    PartyEvent.Removed -> getString(Res.string.party_removed)
                    PartyEvent.Ended -> getString(Res.string.party_ended)
                    is PartyEvent.MediaChanged -> getString(Res.string.party_media_changed, event.media.title)
                    is PartyEvent.ControlChanged -> getString(
                        if (event.hostOnly) Res.string.party_control_host_only else Res.string.party_control_everyone,
                    )
                }
                NuvioToastController.show(message)
            }
        }

        val openPosterMeta = rememberOpenMeta(navController)

        val onCatalogClick: (HomeCatalogSection) -> Unit = { section ->
            val launchId = CatalogLaunchStore.put(
                CatalogLaunch(
                    title = section.title,
                    subtitle = section.subtitle,
                    target = section.target,
                ),
            )
            navController.navigate(
                CatalogRoute(
                    launchId = launchId,
                    title = section.title,
                    subtitle = section.subtitle,
                ),
            )
        }

        val librarySectionSubtitle = when (librarySourceMode) {
            LibrarySourceMode.LOCAL -> stringResource(Res.string.compose_catalog_subtitle_library)
            LibrarySourceMode.TRAKT -> stringResource(Res.string.compose_catalog_subtitle_trakt_library)
            LibrarySourceMode.SIMKL -> stringResource(Res.string.compose_catalog_subtitle_simkl_library)
                                    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_title)
            LibrarySourceMode.ANILIST -> stringResource(Res.string.library_anilist_title)
            LibrarySourceMode.WETRAKR -> stringResource(Res.string.library_wetrakr_title)
            LibrarySourceMode.PUBLICMETADB -> stringResource(Res.string.library_publicmetadb_title)
        }

        val openLibraryItem: (LibraryItem) -> Unit = { item ->
            navController.navigate(item.toMetaPreview().toDetailRoute())
        }

        val openLibraryCalendarEpisode: (LibraryItem, Int?, Int?) -> Unit = { item, season, episode ->
            navController.navigate(
                item.toMetaPreview().toDetailRoute().copy(
                    initialSeasonNumber = season,
                    initialEpisodeNumber = episode,
                ),
            )
        }

        val openCalendarEpisode: (CalendarEntry) -> Unit = { entry ->
            navController.navigate(
                DetailRoute(
                    type = entry.contentType,
                    id = entry.contentId,
                    title = entry.name,
                    initialSeasonNumber = entry.episode.season,
                    initialEpisodeNumber = entry.episode.episode,
                ),
            )
        }

        val resolveLibrarySectionTitle = rememberLibrarySectionTitleResolver()

        val onLibrarySectionViewAllClick: (LibrarySection, LibrarySortOption) -> Unit = { section, sortOption ->
            val sectionTitle = resolveLibrarySectionTitle(section.type, section.displayTitle)
            val launchId = CatalogLaunchStore.put(
                CatalogLaunch(
                    title = sectionTitle,
                    subtitle = librarySectionSubtitle,
                    target = CatalogTarget.Library(
                        contentType = section.items.firstOrNull()?.type ?: "movie",
                        sectionType = section.type,
                        sortOption = sortOption,
                    ),
                ),
            )
            navController.navigate(
                CatalogRoute(
                    launchId = launchId,
                    title = sectionTitle,
                    subtitle = librarySectionSubtitle,
                ),
            )
        }

        fun canPlayContinueWatching(item: ContinueWatchingItem): Boolean =
            item.isCloudLibraryContinueWatchingItem() || playbackAvailability.canPlay(
                type = item.parentMetaType,
                videoId = item.videoId,
                parentMetaId = item.parentMetaId,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
            )

        fun canSelectContinueWatchingStreams(item: ContinueWatchingItem): Boolean =
            !item.isCloudLibraryContinueWatchingItem() &&
                playbackAvailability.canStream(item.parentMetaType, item.videoId)

        fun openContinueWatching(
            item: ContinueWatchingItem,
            manualSelection: Boolean,
            startFromBeginning: Boolean,
            isRequestCurrent: () -> Boolean = { true },
        ) {
            if (!isRequestCurrent()) return
            resumePromptItem = null
            if (item.isCloudLibraryContinueWatchingItem()) {
                coroutineScope.launch {
                    if (!isRequestCurrent()) return@launch
                    val lookup = CloudLibraryRepository.findPlaybackTargetForProgressResult(
                        contentId = item.parentMetaId,
                        videoId = item.videoId,
                    )
                    if (!isRequestCurrent()) return@launch
                    when (lookup) {
                        is CloudLibraryPlaybackTargetLookupResult.Found -> {
                            val launched = launchCloudLibraryFile(
                                item = lookup.target.item,
                                file = lookup.target.file,
                                resumePositionMs = item.resumePositionMs,
                                resumeProgressFraction = item.resumeProgressFraction,
                                startFromBeginning = startFromBeginning,
                                isRequestCurrent = isRequestCurrent,
                            )
                            if (!launched && isRequestCurrent()) {
                                NuvioToastController.show(cloudLibraryPlayFailedText)
                            }
                        }

                        CloudLibraryPlaybackTargetLookupResult.Disabled -> {
                            NuvioToastController.show(cloudLibraryPlayDisabledText)
                        }

                        is CloudLibraryPlaybackTargetLookupResult.NotConnected -> {
                            val providerName = lookup.providerName?.takeIf { it.isNotBlank() }
                            val message = providerName?.let { name ->
                                getString(Res.string.cloud_library_play_provider_not_connected, name)
                            } ?: cloudLibraryPlayNotConnectedText
                            if (isRequestCurrent()) NuvioToastController.show(message)
                        }

                        CloudLibraryPlaybackTargetLookupResult.NotFound -> {
                            NuvioToastController.show(cloudLibraryPlayFailedText)
                        }
                    }
                }
            } else {
                launchPlaybackWithDownloadPreference(
                    type = item.parentMetaType,
                    videoId = item.videoId,
                    parentMetaId = item.parentMetaId,
                    parentMetaType = item.parentMetaType,
                    title = item.title,
                    logo = item.logo,
                    poster = item.poster,
                    background = item.background,
                    seasonNumber = item.seasonNumber,
                    episodeNumber = item.episodeNumber,
                    episodeTitle = item.episodeTitle,
                    episodeThumbnail = item.episodeThumbnail,
                    pauseDescription = item.pauseDescription,
                    resumePositionMs = item.resumePositionMs,
                    resumeProgressFraction = item.resumeProgressFraction,
                    manualSelection = manualSelection,
                    startFromBeginning = startFromBeginning,
                    isRequestCurrent = isRequestCurrent,
                )
            }
        }

        // Read the original root action lease synchronously, including the actual
        // removal request before a retained lazy row or semantics node recomposes.
        val cwActionRequest = continueWatchingDisintegrationRequests.current
        val cwActionProfile = activeProfileIndex
        val cwActionProfileRevision = ProfileRepository.profileSettingsRevocations.value
        val cwActionAuth = AuthRepository.state.value
        val cwActionProfileRow = metadataProfileRowKey(ProfileRepository.state.value.activeProfile)
        val cwActionOwner = resumePromptLease?.takeIf { it.isCurrent() } ?: captureMetadataAccessOwner()
        val isContinueWatchingItemActionCurrent = remember(
            cwActionRequest, cwActionProfile, cwActionProfileRevision, cwActionProfileRow, cwActionAuth,
            cwActionOwner?.key, appContentGeneration, resumeRuntimeActive,
        ) {
            { item: ContinueWatchingItem ->
                val request = continueWatchingDisintegrationRequests.current
                val currentProfile = ProfileRepository.state.value.activeProfile?.profileIndex
                val currentProgress = WatchProgressRepository.uiState.value
                (cwActionOwner?.isCurrent() ?: (!ownsAppRuntime && AuthRepository.state.value === cwActionAuth &&
                    cwActionProfileRow == metadataProfileRowKey(ProfileRepository.state.value.activeProfile))) &&
                    cwActionProfileRevision == ProfileRepository.profileSettingsRevocations.value &&
                    currentProfile == cwActionProfile &&
                    (!ownsAppRuntime || (resumeRuntimeActive.value &&
                        (appGateController?.contentGeneration?.value ?: 0) == appContentGeneration)) &&
                    selectedTab == AppScreenTab.Home && navController.currentRoute is TabsRoute &&
                    continueWatchingRemovalAllowsAction(cwActionRequest, request, continueWatchingItemKey(item)) {
                        item.isNextUp || currentProgress.entries.any(item::hasMatchingContinueWatchingProgress)
                    }
            }
        }
        val onContinueWatchingClick: (ContinueWatchingItem) -> Unit = { item ->
            if (
                !item.isCloudLibraryContinueWatchingItem() &&
                continueWatchingPreferencesUiState.clickAction.opensDetails(item)
            ) {
                navController.navigate(
                    DetailRoute(
                        type = item.parentMetaType,
                        id = item.parentMetaId,
                        title = item.title,
                    ),
                )
            } else {
                openContinueWatching(item, false, false)
            }
        }

        val onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit = { item ->
            openContinueWatching(item, false, true)
        }

        val onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit = { item ->
            openContinueWatching(item, true, false)
        }

        val onContinueWatchingRemove: (ContinueWatchingItem) -> Unit = { item ->
            continueWatchingDisintegrationRequests.arm(continueWatchingItemKey(item))
            if (item.isNextUp) {
                ContinueWatchingPreferencesRepository.addDismissedNextUpKey(
                    nextUpDismissKey(
                        item.parentMetaId,
                        item.nextUpSeedSeasonNumber,
                        item.nextUpSeedEpisodeNumber,
                    ),
                )
            } else {
                WatchProgressRepository.removeProgress(contentId = item.parentMetaId)
            }
        }

        val onContinueWatchingLongPress: (ContinueWatchingItem) -> Unit = { item ->
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            val zoomAnchor = PosterZoomAnchorHolder.consume()
            selectedContinueWatchingZoomAnchor = zoomAnchor
            selectedContinueWatchingForActions = item
        }

        val onLiveTvChannelClick: (LiveTvChannel) -> Unit = { channel ->
            coroutineScope.launch {
                val playableChannel = runCatching {
                    LiveTvRepository.prepareForPlayback(channel)
                }.getOrDefault(channel)
                val launchId = PlayerLaunchStore.put(
                    PlayerLaunch(
                        profileId = activePlaybackProfileId,
                        title = playableChannel.name,
                        sourceUrl = playableChannel.streamUrl,
                        sourceHeaders = playableChannel.headers,
                        streamType = playableChannel.streamType,
                        playbackDrm = playableChannel.drm,
                        logo = playableChannel.logoUrl,
                        streamTitle = playableChannel.name,
                        streamSubtitle = playableChannel.group,
                        providerName = "Live TV",
                        providerAddonId = "live-tv",
                        contentType = "live",
                        videoId = playableChannel.id,
                        parentMetaId = playableChannel.id,
                        parentMetaType = "live",
                    ),
                )
                navController.navigate(PlayerRoute(launchId = launchId))
            }
        }

        AppUpdaterHost(
            controller = appUpdaterController,
            modifier = Modifier.fillMaxSize(),
        ) {
            val nativeTabBarOwnsChrome = useNativeNavigation && useNativeTabBar
            val settingsRouteBarVisible = currentRoute is SettingsDestinationRoute && !nativeTabBarOwnsChrome
            val settingsRouteBarBackdrop = rememberNuvioBackdrop()
            var settingsRouteBarOverlay by remember { mutableStateOf(0.dp) }
            val settingsRouteBottomOverlay = when {
                currentRoute !is SettingsDestinationRoute -> 0.dp
                nativeTabBarOwnsChrome -> 49.dp
                else -> settingsRouteBarOverlay
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.nuvio.colors.background)
                    .semantics {
                        // Preserve state diagnostics on the visible root node. A tag-only 1dp
                        // child is less reliable in AccessibilityNodeInfo than this visible node.
                        stateDescription =
                            "home_${if (initialHomeReady) "ready" else "pending"}_" +
                                "profile_switch_${if (profileSwitchLoading) "loading" else "idle"}"
                    }
                    .testTag(
                        when {
                            !rootContentReady -> "nuvio_main_content_loading"
                            !reportMainContentReady -> "nuvio_launch_overlay_transitioning"
                            else -> "nuvio_main_content_ready"
                        },
                    ),
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (selectedPosterActionTarget != null || selectedContinueWatchingZoomAnchor != null) {
                            Modifier.nuvioBackdropSource(posterOverlayBackdrop)
                        } else {
                            Modifier
                        },
                    )
                    .background(MaterialTheme.nuvio.colors.background),
            ) {
            val verticalBarPadding = LocalVerticalBarPadding.current
            val drawsUnderVerticalBar = currentRoute.drawsUnderVerticalBar(selectedTab)
            SharedTransitionLayout {
                CompositionLocalProvider(
                    LocalNuvioBottomNavigationOverlayPadding provides settingsRouteBottomOverlay,
                    LocalPosterClickAnchor provides if (posterNavigationEnabled) posterNavigation::prepare else null,
                    LocalUseNativeNavigation provides useNativeNavigation,
                    LocalNativeNavigationBarHidden provides (currentRoute?.hidesNavigationBar == true),
                    LocalVerticalBarPadding provides if (drawsUnderVerticalBar) verticalBarPadding else PaddingValues(),
                    LocalLibraryMembershipLookup provides libraryMembershipLookup,
                ) {
                NavDisplay(
                    backStack = navBackStack,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (settingsRouteBarVisible) Modifier.nuvioBackdropSource(settingsRouteBarBackdrop) else Modifier)
                        .padding(if (drawsUnderVerticalBar) PaddingValues() else verticalBarPadding),
                    onBack = { navController.popBackStack() },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                        routeDisposalDecorator,
                    ),
                    sharedTransitionScope = this@SharedTransitionLayout,
                    entryProvider = entryProvider<NavKey> {
                entry<TabsRoute> {
                    MainTabsDestination(
                        selectedTab = selectedTab,
                        initialHomeReady = initialHomeReady,
                        rootRouteActive = currentRoute is TabsRoute,
                        useTabletFloatingTabBar = useTabletFloatingTabBar,
                        useNativeNavigation = useNativeNavigation,
                        useNativeTabBar = useNativeTabBar,
                        liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
                        liquidGlassNativeTabBarEnabled = liquidGlassNativeTabBarEnabled,
                        showLiveTvInNavigation = showLiveTvInNavigation,
                        requests = remember(
                            homeScrollToTopRequests,
                            searchScrollToTopRequests,
                            libraryScrollToTopRequests,
                            liveTvScrollToTopRequests,
                            settingsRootActionRequests,
                        ) {
                            AppTabRequests(
                                homeScrollToTopRequests = homeScrollToTopRequests,
                                searchScrollToTopRequests = searchScrollToTopRequests,
                                libraryScrollToTopRequests = libraryScrollToTopRequests,
                                liveTvScrollToTopRequests = liveTvScrollToTopRequests,
                                settingsRootActionRequests = settingsRootActionRequests,
                            )
                        },
                        state = remember(
                            searchListState,
                            appContentGeneration,
                            activeProfileIndex,
                            searchFocusRequestCount,
                            currentRoute is TabsRoute,
                            libraryDisintegrationRequests.current,
                            continueWatchingDisintegrationRequests.current,
                            requestedSettingsPageName,
                        ) {
                            AppTabState(
                                searchListState = searchListState,
                                homeContentGeneration = appContentGeneration,
                                profileId = activeProfileIndex,
                                searchFocusRequestCount = searchFocusRequestCount,
                                rootActionsEnabled = currentRoute is TabsRoute,
                                animateHomeCollectionGifs = currentRoute is TabsRoute,
                                libraryDisintegrationRequest = libraryDisintegrationRequests.current,
                                continueWatchingDisintegrationRequest = continueWatchingDisintegrationRequests.current,
                                requestedSettingsPageName = requestedSettingsPageName,
                            )
                        },
                        actions = { isTabletLayout ->
                            AppTabActions(
                                onCatalogClick = onCatalogClick,
                                onPosterClick = openPosterMeta,
                                onPosterLongClick = { meta ->
                                    openPosterActions(PosterActionTarget(preview = meta))
                                },
                                onLibraryPosterClick = openLibraryItem,
                                onLibraryCalendarEpisodeClick = openLibraryCalendarEpisode,
                                onOpenEpisodeCalendar = { navController.navigate(CalendarRoute) },
                                onLibraryPosterLongClick = { item, section ->
                                    openPosterActions(
                                        PosterActionTarget(
                                            preview = item.toMetaPreview(),
                                            libraryItem = item,
                                            libraryListKey = section.type,
                                        ),
                                    )
                                },
                                onLibrarySectionViewAllClick = onLibrarySectionViewAllClick,
                                onCloudFilePlay = { item, file ->
                                    coroutineScope.launch {
                                        val resumeItem = WatchProgressRepository
                                            .progressForVideo(
                                                videoId = item.playbackVideoId(file),
                                                parentMetaId = item.id,
                                            )
                                            ?.takeIf { it.isResumable }
                                            ?.toContinueWatchingItem()
                                        if (
                                            !launchCloudLibraryFile(
                                                item = item,
                                                file = file,
                                                resumePositionMs = resumeItem?.resumePositionMs,
                                                resumeProgressFraction = resumeItem?.resumeProgressFraction,
                                            )
                                        ) {
                                            NuvioToastController.show(cloudLibraryPlayFailedText)
                                        }
                                    }
                                },
                                onConnectCloudClick = {
                                    if (useNativeNavigation && !isTabletLayout) {
                                        activateTab(AppScreenTab.Settings)
                                        navController.navigate(
                                            SettingsPageRoute(
                                                pageName = "Debrid",
                                                title = debridSettingsTitle,
                                            )
                                        )
                                    } else {
                                        requestedSettingsPageName = "Debrid"
                                        activateTab(AppScreenTab.Settings)
                                    }
                                },
                                onDownloadsClick = { navController.navigate(DownloadsRoute(downloadsTitle)) },
                                onOpenDownload = ::openDownloadedItem,
                                onContinueWatchingClick = onContinueWatchingClick,
                                onContinueWatchingLongPress = onContinueWatchingLongPress,
                                isContinueWatchingItemActionCurrent = isContinueWatchingItemActionCurrent,
                                onLiveTvChannelClick = onLiveTvChannelClick,
                                onSwitchProfile = onSwitchProfile,
                                onEditProfile = pushEditProfile,
                                onSettingsPageClick = if (useNativeNavigation && !isTabletLayout) {
                                    { pageName, title, settingKey ->
                                        navController.navigate(SettingsPageRoute(pageName, title, settingKey))
                                    }
                                } else {
                                    null
                                },
                                onHomescreenSettingsClick = { navController.navigate(HomescreenSettingsRoute(homescreenSettingsTitle)) },
                                onMetaScreenSettingsClick = { navController.navigate(MetaScreenSettingsRoute(metaScreenSettingsTitle)) },
                                onContinueWatchingSettingsClick = { navController.navigate(ContinueWatchingSettingsRoute(continueWatchingSettingsTitle)) },
                                onAddonsSettingsClick = { navController.navigate(AddonsSettingsRoute(addonsSettingsTitle)) },
                                onPluginsSettingsClick = {
                                    if (AppFeaturePolicy.pluginsEnabled) {
                                        navController.navigate(PluginsSettingsRoute(pluginsSettingsTitle))
                                    }
                                },
                                onAccountSettingsClick = { navController.navigate(AccountSettingsRoute(accountSettingsTitle)) },
                                onSupportersContributorsSettingsClick = {
                                    if (AppFeaturePolicy.supportersContributorsPageEnabled) {
                                        navController.navigate(SupportersContributorsSettingsRoute(supportersSettingsTitle))
                                    }
                                },
                                onLicensesAttributionsSettingsClick = {
                                    navController.navigate(LicensesAttributionsSettingsRoute(licensesSettingsTitle))
                                },
                                onWhatsNewSettingsClick = {
                                    navController.navigate(WhatsNewSettingsRoute(whatsNewSettingsTitle))
                                },
                                onCheckForUpdatesClick = if (AppFeaturePolicy.inAppUpdaterEnabled) {
                                    {
                                        appUpdaterController.checkForUpdates(
                                            force = true,
                                            showNoUpdateFeedback = true,
                                        )
                                    }
                                } else {
                                    null
                                },
                                onTestUpdateBannerClick = if (
                                    AppFeaturePolicy.inAppUpdaterEnabled && AppUpdaterPlatform.isDebugBuild
                                ) {
                                    appUpdaterController::showDebugTestUpdate
                                } else {
                                    null
                                },
                                onCollectionsSettingsClick = { navController.navigate(CollectionsRoute(collectionsTitle)) },
                                onWatchPartySettingsClick = { navController.navigate(PartyRoute(title = watchPartyTitle)) },
                                onFolderClick = { collectionId, folderId ->
                                    val folderTitle = CollectionRepository.collections.value
                                        .firstOrNull { it.id == collectionId }
                                        ?.folders
                                        ?.firstOrNull { it.id == folderId }
                                        ?.title
                                        .orEmpty()
                                    navController.navigate(
                                        FolderDetailRoute(
                                            collectionId = collectionId,
                                            folderId = folderId,
                                            title = folderTitle.ifBlank { collectionsTitle },
                                        )
                                    )
                                },
                                onRequestedSettingsPageConsumed = {
                                    requestedSettingsPageName = null
                                },
                                onInitialHomeContentRendered = { initialHomeReady = true },
                            )
                        },
                        onBack = {
                            if (selectedTab != AppScreenTab.Home) {
                                activateTab(AppScreenTab.Home)
                            } else {
                                showExitConfirmation = !showExitConfirmation
                            }
                        },
                        onVoiceSearchResult = { result ->
                            navController.navigate(
                                DetailRoute(
                                    type = result.mediaType,
                                    id = result.mediaId,
                                    title = result.title,
                                    preferredMetaProviderKey = result.preferredMetaProviderKey,
                                    initialArtworkUrl = result.artworkUrl,
                                ),
                            )
                        },
                        onTabSelected = ::handleRootTabClick,
                        onProfileSelected = onNavigationProfileSelected,
                        onAddProfileRequested = onSwitchProfile,
                    )
                }
                entry<DetailRoute> { route ->
                    DetailsDestination(
                        route = route,
                        navController = navController,
                        onPlay = onPlay,
                        onPlayManually = onPlayManually,
                        onPlayExternally = onPlayExternally,
                        onPlayFromStart = onPlayFromStart,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = LocalNavAnimatedContentScope.current,
                    )
                }
                entry<PersonDetailRoute> { route ->
                    PersonDestination(
                        route = route,
                        navController = navController,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = LocalNavAnimatedContentScope.current,
                    )
                }
                entry<EntityBrowseRoute> { route ->
                    EntityDestination(route = route, navController = navController)
                }
                entry<StreamRoute> { route ->
                    StreamDestination(
                        route = route,
                        onLandscapeLoadingChanged = { visible ->
                            if (currentRoute == route) streamLandscapeLoadingVisible = visible
                        },
                        navController = navController,
                        p2pEnabled = p2pEnabled,
                        openExternalPlayback = ::openExternalPlayback,
                        openExternalStreamUrl = ::openExternalStreamUrl,
                    )
                }
                entry<PlayerRoute>(
                    metadata = if (isIos) {
                        NavDisplay.transitionSpec {
                            fadeIn(animationSpec = tween(220)) togetherWith
                                fadeOut(animationSpec = tween(220))
                        } + NavDisplay.popTransitionSpec {
                            fadeIn(animationSpec = tween(220)) togetherWith
                                fadeOut(animationSpec = tween(220))
                        }
                    } else {
                        emptyMap()
                    },
                ) { route ->
                    if (!isIos) {
                        DisposableEffect(route) {
                            visiblePlayerEntries += 1
                            onDispose { visiblePlayerEntries -= 1 }
                        }
                    }
                    if (
                        MiniPlayerController.isHostedRoute(
                            route = route,
                            topPlayerRoute = navController.currentRoute as? PlayerRoute,
                            enabled = miniPlayerHostEnabled,
                        )
                    ) {
                        HostedPlayerRoutePlaceholder(route)
                    } else {
                    PlayerDestination(
                        route = route,
                        navController = navController,
                        externalPlayerId = externalPlayerId,
                        externalPlayerNotConfiguredText = externalPlayerNotConfiguredText,
                        externalPlayerFailedText = externalPlayerFailedText,
                        onExternalPlayerLaunch = { launch, contentEndSeconds ->
                            lastExternalPlayerLaunch = launch
                            lastExternalPlayerContentEndSeconds = contentEndSeconds
                        },
                        launchExternalPlayer = launchExternalPlayer,
                        openExternalStreamUrl = ::openExternalStreamUrl,
                        onOpenPartyMedia = ::openPartyMedia,
                    )
                    }
                }
                entry<CatalogRoute> { route ->
                    CatalogDestination(
                        route = route,
                        navController = navController,
                        onPosterLongClick = openPosterActions,
                    )
                }
                entry<HomescreenSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        HomescreenSettingsScreen(onBack = onBack)
                    }
                }
                entry<MetaScreenSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        MetaScreenSettingsScreen(onBack = onBack)
                    }
                }
                entry<ContinueWatchingSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        ContinueWatchingSettingsScreen(onBack = onBack)
                    }
                }
                entry<SettingsPageRoute> { route ->
                    SettingsRootDestination(
                        route = route,
                        navController = navController,
                        useNativeNavigation = useNativeNavigation,
                        collectionsTitle = collectionsTitle,
                        onCheckForUpdates = if (AppFeaturePolicy.inAppUpdaterEnabled) {
                            { appUpdaterController.checkForUpdates(force = true, showNoUpdateFeedback = true) }
                        } else null,
                        onTestUpdateBanner = if (
                            AppFeaturePolicy.inAppUpdaterEnabled && AppUpdaterPlatform.isDebugBuild
                        ) appUpdaterController::showDebugTestUpdate else null,
                        onSwitchProfile = onSwitchProfile,
                        onEditProfile = pushEditProfile,
                    )
                }
                entry<ProfileEditRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        ProfileEditScreen(
                            profile = ProfileRepository.state.value.activeProfile,
                            onBack = onBack,
                            onSaved = onBack,
                        )
                    }
                }
                entry<DownloadsRoute> { route ->
                    DownloadsDestination(
                        route = route,
                        navController = navController,
                        useNativeNavigation = useNativeNavigation,
                        onOpenDownload = ::openDownloadedItem,
                    )
                }
                entry<CalendarRoute> {
                    CompositionLocalProvider(LocalScreenActive provides (currentRoute is CalendarRoute)) {
                        CalendarScreen(
                            onBack = { navController.popBackStack() },
                            onOpenSeries = openCalendarEpisode,
                        )
                    }
                }
                entry<DownloadsSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        DownloadsSettingsScreen(onBack = onBack)
                    }
                }
                entry<DownloadShowRoute> { route ->
                    DownloadShowDestination(
                        route = route,
                        navController = navController,
                        onOpenDownload = ::openDownloadedItem,
                    )
                }
                entry<AddonsSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        AddonsSettingsScreen(onBack = onBack)
                    }
                }
                if (AppFeaturePolicy.pluginsEnabled) {
                    entry<PluginsSettingsRoute> { route ->
                        SettingsDestination(route, navController) { onBack ->
                            PluginsSettingsScreen(onBack = onBack)
                        }
                    }
                }
                entry<PartyRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        PartyScreen(
                            initialCode = route.code,
                            onBack = onBack,
                            onWatch = ::openPartyMedia,
                        )
                    }
                }
                entry<AccountSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        AccountSettingsScreen(onBack = onBack)
                    }
                }
                entry<SupportersContributorsSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        if (AppFeaturePolicy.supportersContributorsPageEnabled) {
                            SupportersContributorsSettingsScreen(onBack = onBack)
                        } else {
                            LaunchedEffect(Unit) { onBack() }
                        }
                    }
                }
                entry<LicensesAttributionsSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        LicensesAttributionsSettingsScreen(onBack = onBack)
                    }
                }
                entry<WhatsNewSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        WhatsNewSettingsScreen(onBack = onBack)
                    }
                }
                entry<CollectionsRoute> { route ->
                    CollectionsDestination(
                        route = route,
                        navController = navController,
                        newCollectionTitle = newCollectionTitle,
                    )
                }
                entry<CollectionEditorRoute> { route ->
                    CollectionEditorDestination(
                        route = route,
                        navController = navController,
                        useNativeNavigation = useNativeNavigation,
                    )
                }
                entry<CollectionEditorPageRoute> { route ->
                    CollectionEditorPageDestination(
                        route = route,
                        navController = navController,
                    )
                }
                entry<FolderDetailRoute> { route ->
                    FolderDestination(
                        route = route,
                        navController = navController,
                        onCatalogClick = onCatalogClick,
                        onPosterLongClick = openPosterActions,
                    )
                }
                    }.let { provider ->
                        { key ->
                            routeDisposalDecorator.register(
                                key = key,
                                entry = if (posterNavigationEnabled) {
                                    posterNavigationEntry(key, provider(key), posterNavigation)
                                } else {
                                    provider(key)
                                },
                            )
                        }
                    },
                )
                }
            }
            if (settingsRouteBarVisible) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    SettingsRouteNavigationBar(
                        isTabletLayout = useTabletFloatingTabBar || maxWidth >= 768.dp,
                        showLiveTv = showLiveTvInNavigation,
                        backdrop = settingsRouteBarBackdrop,
                        onTabSelected = ::selectTabFromSettingsRoute,
                        onProfileSelected = onNavigationProfileSelected,
                        onAddProfileRequested = onSwitchProfile,
                        onBottomOverlayChanged = { settingsRouteBarOverlay = it },
                    )
                }
            }
            }

            MiniPlayerHost(
                hostedRoute = hostedPlayerRoute,
                topPlayerRoute = topPlayerRoute,
                onExpand = { route -> navController.navigate(route) },
            ) { route ->
                PlayerDestination(
                    route = route,
                    navController = navController,
                    externalPlayerId = externalPlayerId,
                    externalPlayerNotConfiguredText = externalPlayerNotConfiguredText,
                    externalPlayerFailedText = externalPlayerFailedText,
                    onExternalPlayerLaunch = { launch, contentEndSeconds ->
                        lastExternalPlayerLaunch = launch
                        lastExternalPlayerContentEndSeconds = contentEndSeconds
                    },
                    launchExternalPlayer = launchExternalPlayer,
                    openExternalStreamUrl = ::openExternalStreamUrl,
                    onOpenPartyMedia = ::openPartyMedia,
                    onBackOverride = {
                        if (navController.currentRoute == route) {
                            navController.popBackStack(expectedRoute = route)
                        } else {
                            MiniPlayerController.close()
                        }
                    },
                )
            }

            selectedPosterActionTarget?.let { posterActionTarget ->
                val watchedKeys by WatchedRepository.uiState.collectMappedAsState { it.watchedKeys }
                val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
                key(posterActionTarget) {
                    val preview = posterActionTarget.preview
                    val isSaved = LibraryRepository.isSaved(preview.id, preview.type)
                    val isWatched = WatchingState.isPosterWatched(
                        watchedKeys = watchedKeys,
                        item = preview,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    )
                    val removesFromLibrary = isSaved &&
                        (posterActionTarget.libraryItem != null || !isRemoteLibrarySource)
                    NuvioPosterZoomActionOverlay(
                        imageUrl = selectedPosterAnchor?.imageUrl ?: preview.poster,
                        title = preview.name,
                        subtitle = preview.releaseInfo
                            ?.takeIf { it.isNotBlank() }
                            ?.let { formatReleaseDateForDisplay(it) }
                            ?: preview.type.replaceFirstChar { char ->
                                if (char.isLowerCase()) char.titlecase() else char.toString()
                            },
                        isWatched = isWatched,
                        isInLibrary = libraryMembershipLookup.contains(preview.id, preview.type),
                        anchor = selectedPosterAnchor,
                        actions = listOf(
                            PosterZoomOverlayAction(
                                icon = if (isSaved) Icons.Default.DeleteOutline else Icons.Default.Add,
                                label = if (isSaved) {
                                    stringResource(Res.string.hero_remove_from_library)
                                } else {
                                    stringResource(Res.string.hero_add_to_library)
                                },
                                isDestructive = removesFromLibrary,
                                exitAnimation = if (removesFromLibrary && !isRemoteLibrarySource) {
                                    PosterZoomOverlayExitAnimation.DISINTEGRATE
                                } else {
                                    PosterZoomOverlayExitAnimation.COLLAPSE
                                },
                                onSelected = {
                                    val libraryItem = posterActionTarget.libraryItem
                                        ?: preview.toLibraryItem(savedAtEpochMs = 0L)
                                    if (posterActionTarget.libraryItem != null) {
                                        val animationKey = posterActionTarget.libraryListKey
                                            ?.let { listKey -> librarySectionItemKey(listKey, libraryItem) }
                                        if (isRemoteLibrarySource) {
                                            coroutineScope.launch {
                                                val listKey = posterActionTarget.libraryListKey
                                                val removeMembership: suspend (Set<TrackingProviderId>) ->
                                                    TrackingMembershipApplyResult = { confirmedProviders ->
                                                    if (listKey.isNullOrBlank()) {
                                                        val currentMembership = LibraryRepository.getMembershipSnapshot(libraryItem)
                                                        LibraryRepository.applyMembershipChanges(
                                                            item = libraryItem,
                                                            desiredMembership = currentMembership.mapValues { false },
                                                            confirmedRemovalProviders = confirmedProviders,
                                                        )
                                                    } else {
                                                        LibraryRepository.removeFromList(
                                                            item = libraryItem,
                                                            listKey = listKey,
                                                            confirmedRemovalProviders = confirmedProviders,
                                                        )
                                                    }
                                                }
                                                val removeMembershipWithAnimation:
                                                    suspend (Set<TrackingProviderId>) -> TrackingMembershipApplyResult =
                                                    { confirmedProviders ->
                                                        val request = if (removesFromLibrary) {
                                                            animationKey?.let(libraryDisintegrationRequests::arm)
                                                        } else {
                                                            null
                                                        }
                                                        try {
                                                            removeMembership(confirmedProviders).also { result ->
                                                                if (result.requiresRemovalConfirmation && request != null) {
                                                                    libraryDisintegrationRequests.cancel(request)
                                                                }
                                                            }
                                                        } catch (error: Throwable) {
                                                            request?.let(libraryDisintegrationRequests::cancel)
                                                            throw error
                                                        }
                                                    }
                                                executeTrackingMembershipOperation(
                                                    operation = { removeMembershipWithAnimation(emptySet()) },
                                                    onSuccess = { result ->
                                                        if (result.requiresRemovalConfirmation) {
                                                            pendingTrackingRemoval = PendingTrackingMembershipRemoval(
                                                                itemTitle = libraryItem.name,
                                                                confirmations = result.requiredRemovalConfirmations,
                                                                retry = removeMembershipWithAnimation,
                                                                onApplied = {},
                                                                onFailure = { error ->
                                                                    NuvioToastController.show(
                                                                        error.message
                                                                            ?: trackingListsUpdateFailedMessage,
                                                                    )
                                                                },
                                                            )
                                                        }
                                                    },
                                                    onFailure = { error ->
                                                        NuvioToastController.show(
                                                            error.message ?: trackingListsUpdateFailedMessage,
                                                        )
                                                    },
                                                )
                                            }
                                        } else {
                                            if (removesFromLibrary) {
                                                animationKey?.let(libraryDisintegrationRequests::arm)
                                            }
                                            LibraryRepository.remove(libraryItem.id)
                                        }
                                    } else {
                                        if (!isRemoteLibrarySource) {
                                            LibraryRepository.toggleLocalSaved(libraryItem)
                                        } else {
                                            pickerItem = libraryItem
                                            pickerTitle = preview.name
                                            pickerTabs = LibraryRepository.libraryListTabs(libraryItem)
                                            pickerMembership = pickerTabs.associate { it.key to false }
                                            pickerPending = true
                                            pickerError = null
                                            showLibraryListPicker = true
                                            coroutineScope.launch {
                                                runCatching {
                                                    val snapshot = LibraryRepository.getMembershipSnapshot(libraryItem)
                                                    val tabs = LibraryRepository.libraryListTabs(libraryItem)
                                                    pickerTabs = tabs
                                                    pickerMembership = tabs.associate { tab ->
                                                        tab.key to (snapshot[tab.key] == true)
                                                    }
                                                }.onFailure { error ->
                                                    pickerError = error.message ?: getString(Res.string.trakt_lists_load_failed)
                                                }
                                                pickerPending = false
                                            }
                                        }
                                    }
                                },
                            ),
                            PosterZoomOverlayAction(
                                icon = if (isWatched) Icons.Default.CheckCircle else Icons.Default.CheckCircleOutline,
                                label = if (isWatched) {
                                    stringResource(Res.string.hero_mark_unwatched)
                                } else {
                                    stringResource(Res.string.hero_mark_watched)
                                },
                                onSelected = {
                                    coroutineScope.launch {
                                        WatchingActions.togglePosterWatched(preview)
                                    }
                                },
                            ),
                        ),
                        backdrop = posterOverlayBackdrop,
                        onDismissed = {
                            selectedPosterActionTarget = null
                            selectedPosterAnchor = null
                        },
                    )
                }
            }

            selectedContinueWatchingForActions?.let { item ->
                selectedContinueWatchingZoomAnchor?.let { anchor ->
                    key(item.videoId, anchor) {
                        val showManualPlayOption = streamAutoPlayEnabled && canSelectContinueWatchingStreams(item)
                        val showDetailsOption = !item.isCloudLibraryContinueWatchingItem()
                        NuvioPosterZoomActionOverlay(
                            imageUrl = cloudLibraryDisplayArtworkUrl(anchor.imageUrl ?: item.poster ?: item.imageUrl),
                            title = item.title,
                            subtitle = localizedContinueWatchingSubtitle(item),
                            blurred = item.shouldBlurContinueWatchingArtwork(
                                blurUnwatchedEpisodes = continueWatchingPreferencesUiState.blurNextUp,
                                useEpisodeThumbnails = continueWatchingPreferencesUiState.useEpisodeThumbnails,
                                artworkUrl = anchor.imageUrl ?: item.poster ?: item.imageUrl,
                            ),
                            depthSurface = NuvioCardDepthSurface.ContinueWatching,
                            anchor = anchor,
                            actions = buildList {
                                if (showDetailsOption) {
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Default.Info,
                                            label = stringResource(Res.string.cw_action_go_to_details),
                                            onSelected = {
                                                navController.navigate(
                                                    DetailRoute(
                                                        type = item.parentMetaType,
                                                        id = item.parentMetaId,
                                                        title = item.title,
                                                    ),
                                                )
                                            },
                                        ),
                                    )
                                }
                                if (showManualPlayOption) {
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Default.PlayArrow,
                                            label = stringResource(Res.string.play_manually),
                                            onSelected = { onContinueWatchingPlayManually(item) },
                                        ),
                                    )
                                }
                                if (!item.isNextUp && canPlayContinueWatching(item)) {
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Default.Replay,
                                            label = stringResource(Res.string.cw_action_start_from_beginning),
                                            onSelected = { onContinueWatchingStartFromBeginning(item) },
                                        ),
                                    )
                                }
                                add(
                                    PosterZoomOverlayAction(
                                        icon = Icons.Default.DeleteOutline,
                                        label = stringResource(Res.string.cw_action_remove),
                                        isDestructive = true,
                                        onSelected = { onContinueWatchingRemove(item) },
                                    ),
                                )
                            },
                            backdrop = posterOverlayBackdrop,
                            onDismissed = {
                                selectedContinueWatchingForActions = null
                                selectedContinueWatchingZoomAnchor = null
                            },
                        )
                    }
                }
            }

            NuvioContinueWatchingActionSheet(
                item = selectedContinueWatchingForActions.takeIf { selectedContinueWatchingZoomAnchor == null },
                showManualPlayOption = streamAutoPlayEnabled &&
                    selectedContinueWatchingForActions?.let(::canSelectContinueWatchingStreams) == true,
                showDetailsOption = selectedContinueWatchingForActions?.isCloudLibraryContinueWatchingItem() != true,
                onDismiss = { selectedContinueWatchingForActions = null },
                onOpenDetails = {
                    selectedContinueWatchingForActions?.let { item ->
                        navController.navigate(
                            DetailRoute(
                                type = item.parentMetaType,
                                id = item.parentMetaId,
                                title = item.title,
                            ),
                        )
                    }
                },
                onStartFromBeginning = selectedContinueWatchingForActions
                    ?.takeIf { !it.isNextUp && canPlayContinueWatching(it) }
                    ?.let { item -> { onContinueWatchingStartFromBeginning(item) } },
                onPlayManually = selectedContinueWatchingForActions
                    ?.let { item -> { onContinueWatchingPlayManually(item) } },
                onRemove = {
                    selectedContinueWatchingForActions?.let(onContinueWatchingRemove)
                },
            )

            TrackingListPickerDialog(
                visible = showLibraryListPicker,
                title = pickerTitle,
                tabs = pickerTabs,
                membership = pickerMembership,
                isPending = pickerPending,
                errorMessage = pickerError,
                onToggle = { listKey ->
                    pickerMembership = toggleTrackingLibraryMembership(
                        tabs = pickerTabs,
                        membership = pickerMembership,
                        key = listKey,
                    )
                },
                onDismiss = {
                    if (!pickerPending) {
                        showLibraryListPicker = false
                        pickerItem = null
                        pickerError = null
                    }
                },
                onSave = {
                    val item = pickerItem ?: return@TrackingListPickerDialog
                    coroutineScope.launch {
                        pickerPending = true
                        pickerError = null
                        val desiredMembership = pickerMembership.toMap()
                        val applyMembership: suspend (Set<TrackingProviderId>) ->
                            TrackingMembershipApplyResult = { confirmedProviders ->
                            LibraryRepository.applyMembershipChanges(
                                item = item,
                                desiredMembership = desiredMembership,
                                confirmedRemovalProviders = confirmedProviders,
                            )
                        }
                        val completeMembershipUpdate: suspend (TrackingMembershipApplyResult) -> Unit = { result ->
                            showTrackingMembershipRewriteFeedback(result)
                            showLibraryListPicker = false
                            pickerItem = null
                            pickerError = null
                        }
                        executeTrackingMembershipOperation(
                            operation = { applyMembership(emptySet()) },
                            onSuccess = { result ->
                                if (result.requiresRemovalConfirmation) {
                                    pendingTrackingRemoval = PendingTrackingMembershipRemoval(
                                        itemTitle = item.name,
                                        confirmations = result.requiredRemovalConfirmations,
                                        retry = applyMembership,
                                        onApplied = completeMembershipUpdate,
                                        onFailure = { error ->
                                            pickerError = error.message ?: trackingListsUpdateFailedMessage
                                        },
                                    )
                                } else {
                                    completeMembershipUpdate(result)
                                }
                            },
                            onFailure = { error ->
                                pickerError = error.message ?: trackingListsUpdateFailedMessage
                            },
                        )
                        pickerPending = false
                    }
                },
            )

            TrackingMembershipRemovalConfirmationHost(
                pending = pendingTrackingRemoval,
                onPendingChange = { pendingTrackingRemoval = it },
            )

            NuvioStatusModal(
                title = stringResource(Res.string.app_exit_title),
                message = stringResource(Res.string.app_exit_message),
                isVisible = showExitConfirmation,
                confirmText = stringResource(Res.string.action_yes),
                dismissText = stringResource(Res.string.action_no),
                onConfirm = {
                    showExitConfirmation = false
                    platformExitApp()
                },
                onDismiss = {
                    showExitConfirmation = false
                },
            )

            androidx.compose.animation.AnimatedVisibility(
                visibleState = launchOverlayState,
                enter = fadeIn(),
                exit = fadeOut(androidx.compose.animation.core.tween(400)),
            ) {
                AppLaunchOverlay(
                    profile = launchOverlayProfile,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (profileSwitchLoading) {
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(1200)
                    profileSwitchLoading = false
                }
            }

            key(resumePromptOwner?.key) {
                val visibleItem = resumePromptItem.takeIf { resumePromptOwner?.isCurrent() == true }
                NuvioFloatingPrompt(
                    visible = visibleItem != null,
                    imageUrl = visibleItem?.poster ?: visibleItem?.imageUrl,
                    title = visibleItem?.title.orEmpty(),
                    subtitle = visibleItem?.let { localizedContinueWatchingSubtitle(it) }.orEmpty(),
                    progressFraction = visibleItem?.progressFraction ?: 0f,
                    actionLabel = stringResource(Res.string.resume_prompt_action),
                    onAction = {
                        val owner = resumePromptOwner ?: return@NuvioFloatingPrompt
                        if (!owner.isCurrent()) return@NuvioFloatingPrompt
                        val item = resumePromptItem ?: return@NuvioFloatingPrompt
                        resumePromptItem = null
                        openContinueWatching(item, false, false, owner::isCurrent)
                    },
                    onDismiss = { resumePromptItem = null },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(15f),
                )
            }

            NuvioToastHost(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(20f),
            )

            }
        }
}

private fun AppRoute?.drawsUnderVerticalBar(selectedTab: AppScreenTab): Boolean =
    when (this) {
        is DetailRoute, is StreamRoute, is PlayerRoute -> true
        is TabsRoute -> selectedTab == AppScreenTab.Home || selectedTab == AppScreenTab.Library
        else -> false
    }


private const val DEEP_LINK_TITLE_TIMEOUT_MS = 2_000L

internal suspend fun fetchDeepLinkTitleOrNull(
    timeoutMs: Long = DEEP_LINK_TITLE_TIMEOUT_MS,
    fetchTitle: suspend () -> String?,
): String? = try {
    withTimeoutOrNull(timeoutMs) { fetchTitle() }
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (_: Exception) {
    null
}


/** Android's detail destination owns its loading state and needs no fetched title to open. */
internal suspend fun openMetaDeepLink(
    requiresNativeRouteTitle: Boolean,
    fallbackTitle: String,
    fetchTitle: suspend () -> String?,
    navigate: (String) -> Boolean,
    startStandaloneDetailsLoad: (() -> Unit)? = null,
): String {
    val routeTitle = if (requiresNativeRouteTitle) {
        fetchDeepLinkTitleOrNull(fetchTitle = fetchTitle).orEmpty().ifBlank { fallbackTitle }
    } else {
        fallbackTitle
    }
    val routeChanged = navigate(routeTitle)
    if (!requiresNativeRouteTitle && routeChanged) {
        startStandaloneDetailsLoad?.invoke()
    }
    return routeTitle
}

/** Keep an Android metadata link pending until a visible Main route has a ready local owner. */
internal suspend fun <Owner : Any> consumeMetaDeepLinkWhenReady(
    readinessChanges: kotlinx.coroutines.flow.Flow<Unit>,
    captureOwner: () -> Owner?,
    isCurrent: (Owner) -> Boolean,
    isPending: () -> Boolean,
    open: suspend () -> Unit,
    consumeIfCurrent: (Owner) -> Boolean,
) {
    while (isPending()) {
        val owner = captureOwner() ?: readinessChanges.mapNotNull { captureOwner() }.first()
        if (!isPending()) return
        if (isCurrent(owner)) {
            open()
            if (consumeIfCurrent(owner)) return
        }
        // Let pending-link cancellation and ownership notifications progress.
        // If no owner is ready on the next pass, suspend on the change flow.
        yield()
    }
}

@Composable
private fun LibraryReleaseScheduleWarmupEffect() {
    val libraryItems by LibraryRepository.uiState.collectMappedAsState { it.items }
    LaunchedEffect(libraryItems) {
        warmLibraryReleaseSchedule(libraryItems)
    }
}
