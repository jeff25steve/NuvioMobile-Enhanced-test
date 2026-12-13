package com.nuvio.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.collectAsState
import com.nuvio.app.core.ui.NativeTabBridge
import com.nuvio.app.features.voice.VoiceSearchNavigationTarget
import com.nuvio.app.features.voice.VoiceSearchCoordinator
import com.nuvio.app.features.voice.PlatformVoiceSearch
import com.nuvio.app.features.voice.VoiceSearchStatusMessage
import com.nuvio.app.features.settings.VoiceSearchSettingsRepository
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.FloatingNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.VoiceSearchWaveform
import com.nuvio.app.core.ui.LocalNuvioNavBarScrollState
import com.nuvio.app.core.ui.NuvioClassicNavigationBar
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.LocalNuvioTabletNavLayout
import com.nuvio.app.core.ui.floatingNavigationBarPadding
import com.nuvio.app.features.settings.NavBarPosition
import com.nuvio.app.core.ui.rememberNuvioNavBarScrollState
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileSwitcherTab
import com.nuvio.app.features.settings.NavBarStyle
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.kyant.backdrop.Backdrop
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.glass.LiquidGlassStyle
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_nav_home
import nuvio.composeapp.generated.resources.compose_nav_library
import nuvio.composeapp.generated.resources.compose_nav_live_tv
import nuvio.composeapp.generated.resources.compose_nav_profile
import nuvio.composeapp.generated.resources.compose_nav_search
import nuvio.composeapp.generated.resources.sidebar_library
import nuvio.composeapp.generated.resources.sidebar_search
import nuvio.composeapp.generated.resources.voice_search_accessibility_requesting_permission
import nuvio.composeapp.generated.resources.voice_search_accessibility_preparing
import nuvio.composeapp.generated.resources.voice_search_accessibility_listening
import nuvio.composeapp.generated.resources.voice_search_accessibility_processing
import nuvio.composeapp.generated.resources.voice_search_accessibility_searching_local
import nuvio.composeapp.generated.resources.voice_search_accessibility_searching_connected
import nuvio.composeapp.generated.resources.voice_search_accessibility_showing_choices
import nuvio.composeapp.generated.resources.voice_search_accessibility_opening_detail
import nuvio.composeapp.generated.resources.voice_search_accessibility_idle
import nuvio.composeapp.generated.resources.voice_search_preparing_prompt
import nuvio.composeapp.generated.resources.voice_search_listening_prompt
import nuvio.composeapp.generated.resources.voice_search_processing_prompt
import nuvio.composeapp.generated.resources.voice_search_local_search_prompt
import nuvio.composeapp.generated.resources.voice_search_connected_search_prompt
import nuvio.composeapp.generated.resources.voice_search_choose_match_prompt
import nuvio.composeapp.generated.resources.voice_search_opening_prompt
import nuvio.composeapp.generated.resources.voice_search_error_no_media_types
import nuvio.composeapp.generated.resources.voice_search_error_no_connected_match
import nuvio.composeapp.generated.resources.voice_search_error_no_local_match
import nuvio.composeapp.generated.resources.voice_search_error_no_local_match_recovery
import nuvio.composeapp.generated.resources.voice_search_spoken_query
import nuvio.composeapp.generated.resources.voice_search_error_local_catalogue
import nuvio.composeapp.generated.resources.voice_search_error_no_close_match
import nuvio.composeapp.generated.resources.voice_search_error_permission_denied
import nuvio.composeapp.generated.resources.voice_search_error_on_device_unavailable
import nuvio.composeapp.generated.resources.voice_search_error_language_unavailable
import nuvio.composeapp.generated.resources.voice_search_error_language_download_scheduled
import nuvio.composeapp.generated.resources.voice_search_error_no_speech
import nuvio.composeapp.generated.resources.voice_search_error_recognizer_busy
import nuvio.composeapp.generated.resources.voice_search_error_interrupted
import nuvio.composeapp.generated.resources.voice_search_error_unknown
import nuvio.composeapp.generated.resources.voice_search_cancel
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

@Composable
internal fun MainTabsDestination(
    selectedTab: AppScreenTab,
    initialHomeReady: Boolean,
    rootRouteActive: Boolean,
    useTabletFloatingTabBar: Boolean,
    useNativeNavigation: Boolean,
    useNativeTabBar: Boolean,
    liquidGlassNativeTabBarSupported: Boolean,
    liquidGlassNativeTabBarEnabled: Boolean,
    showLiveTvInNavigation: Boolean,
    requests: AppTabRequests,
    state: AppTabState,
    actions: (isTabletLayout: Boolean) -> AppTabActions,
    onBack: () -> Unit,
    onVoiceSearchResult: (VoiceSearchNavigationTarget) -> Unit,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
) {
    VoiceSearchSettingsRepository.ensureLoaded()
    val voiceSearchSettings by VoiceSearchSettingsRepository.state.collectAsStateWithLifecycle()
    val voiceSearchUiState by VoiceSearchCoordinator.uiState.collectAsStateWithLifecycle()
    val voiceSearchLevel = VoiceSearchCoordinator.audioLevel
    val voiceSearchAccessibilityDescription = when (voiceSearchUiState.phase) {
        com.nuvio.app.features.voice.VoiceSearchPhase.RequestingPermission ->
            stringResource(Res.string.voice_search_accessibility_requesting_permission)
        com.nuvio.app.features.voice.VoiceSearchPhase.PreparingOnDeviceRecognizer ->
            stringResource(Res.string.voice_search_accessibility_preparing)
        com.nuvio.app.features.voice.VoiceSearchPhase.Listening ->
            stringResource(Res.string.voice_search_accessibility_listening)
        com.nuvio.app.features.voice.VoiceSearchPhase.ProcessingFinalResult ->
            stringResource(Res.string.voice_search_accessibility_processing)
        com.nuvio.app.features.voice.VoiceSearchPhase.SearchingLocal ->
            stringResource(Res.string.voice_search_accessibility_searching_local)
        com.nuvio.app.features.voice.VoiceSearchPhase.SearchingConnectedSources ->
            stringResource(Res.string.voice_search_accessibility_searching_connected)
        com.nuvio.app.features.voice.VoiceSearchPhase.ShowingChoices ->
            stringResource(Res.string.voice_search_accessibility_showing_choices)
        com.nuvio.app.features.voice.VoiceSearchPhase.OpeningDetail ->
            stringResource(Res.string.voice_search_accessibility_opening_detail)
        else -> stringResource(Res.string.voice_search_accessibility_idle)
    }
    val voiceSearchDisplayText = when (voiceSearchUiState.phase) {
        com.nuvio.app.features.voice.VoiceSearchPhase.RequestingPermission ->
            stringResource(Res.string.voice_search_preparing_prompt)
        com.nuvio.app.features.voice.VoiceSearchPhase.PreparingOnDeviceRecognizer ->
            stringResource(Res.string.voice_search_preparing_prompt)
        com.nuvio.app.features.voice.VoiceSearchPhase.Listening ->
            voiceSearchUiState.transcript.ifBlank { stringResource(Res.string.voice_search_listening_prompt) }
        com.nuvio.app.features.voice.VoiceSearchPhase.ProcessingFinalResult ->
            voiceSearchUiState.transcript.ifBlank { stringResource(Res.string.voice_search_processing_prompt) }
        com.nuvio.app.features.voice.VoiceSearchPhase.SearchingLocal ->
            stringResource(Res.string.voice_search_local_search_prompt)
        com.nuvio.app.features.voice.VoiceSearchPhase.SearchingConnectedSources ->
            stringResource(Res.string.voice_search_connected_search_prompt)
        com.nuvio.app.features.voice.VoiceSearchPhase.ShowingChoices ->
            voiceSearchUiState.transcript.ifBlank { stringResource(Res.string.voice_search_choose_match_prompt) }
        com.nuvio.app.features.voice.VoiceSearchPhase.OpeningDetail ->
            stringResource(Res.string.voice_search_opening_prompt)
        else -> ""
    }
    val currentOnVoiceSearchResult by rememberUpdatedState(onVoiceSearchResult)
    LaunchedEffect(Unit) {
        VoiceSearchCoordinator.results.collect { result ->
            currentOnVoiceSearchResult(result)
        }
    }
    val voiceSearchStatusText = when (voiceSearchUiState.statusMessage) {
        VoiceSearchStatusMessage.NoMediaTypes -> stringResource(Res.string.voice_search_error_no_media_types)
        VoiceSearchStatusMessage.NoConnectedMatch -> stringResource(Res.string.voice_search_error_no_connected_match)
        VoiceSearchStatusMessage.NoLocalMatch -> stringResource(Res.string.voice_search_error_no_local_match)
        VoiceSearchStatusMessage.LocalCatalogueReadFailed -> stringResource(Res.string.voice_search_error_local_catalogue)
        VoiceSearchStatusMessage.NoCloseMatch -> stringResource(Res.string.voice_search_error_no_close_match)
        VoiceSearchStatusMessage.PermissionDenied -> stringResource(Res.string.voice_search_error_permission_denied)
        VoiceSearchStatusMessage.OnDeviceUnavailable -> stringResource(Res.string.voice_search_error_on_device_unavailable)
        VoiceSearchStatusMessage.LanguageUnavailable -> stringResource(Res.string.voice_search_error_language_unavailable)
        VoiceSearchStatusMessage.LanguageDownloadScheduled -> stringResource(Res.string.voice_search_error_language_download_scheduled)
        VoiceSearchStatusMessage.NoSpeech -> stringResource(Res.string.voice_search_error_no_speech)
        VoiceSearchStatusMessage.RecognizerBusy -> stringResource(Res.string.voice_search_error_recognizer_busy)
        VoiceSearchStatusMessage.Interrupted -> stringResource(Res.string.voice_search_error_interrupted)
        VoiceSearchStatusMessage.Unknown -> stringResource(Res.string.voice_search_error_unknown)
        null -> null
    }
    var voiceSearchFeedback by remember { mutableStateOf<String?>(null) }
    val onOpenTypedSearch: (() -> Unit)? =
        if (voiceSearchStatusOffersTypedSearch(voiceSearchUiState.statusMessage)) {
            {
                VoiceSearchCoordinator.cancel()
                voiceSearchFeedback = null
                onTabSelected(AppScreenTab.Search)
            }
        } else {
            null
        }
    if (voiceSearchUiState.phase == com.nuvio.app.features.voice.VoiceSearchPhase.ShowingChoices) {
        VoiceSearchChoiceDialog(
            choices = voiceSearchUiState.choices,
            transcript = voiceSearchUiState.transcript,
            isSearchingLocalCatalogue = voiceSearchUiState.isSearchingLocalCatalogue,
            isSearchingConnectedSources = voiceSearchUiState.isSearchingConnectedSources,
            onSelect = VoiceSearchCoordinator::selectCandidate,
            onDismiss = VoiceSearchCoordinator::cancel,
        )
    }
    PlatformBackHandler(
        enabled = true,
        onBack = {
            if (voiceSearchUiState.blocksNavigation) {
                VoiceSearchCoordinator.cancel()
            } else {
                onBack()
            }
        },
    )
    val onVoiceSearchLongPress: (() -> Unit)? = remember(voiceSearchSettings.enabled) {
        if (voiceSearchSettings.enabled) {
            { VoiceSearchCoordinator.start() }
        } else {
            null
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletLayout = useTabletFloatingTabBar || maxWidth >= 768.dp
        val nativeActiveTab by NativeTabBridge.activeTab.collectAsState()
        val highlightedTab = if (useNativeNavigation) nativeActiveTab.toAppScreenTab() else selectedTab
        val tabActions = remember(actions, isTabletLayout) { actions(isTabletLayout) }
        val useNativeBottomTabs = if (useNativeNavigation) {
            useNativeTabBar
        } else {
            liquidGlassNativeTabBarSupported && liquidGlassNativeTabBarEnabled && initialHomeReady
        }
        LaunchedEffect(voiceSearchStatusText, useNativeBottomTabs) {
            val message = voiceSearchStatusText
            if (useNativeBottomTabs) {
                voiceSearchFeedback = null
                PlatformVoiceSearch.showFeedback(message.orEmpty())
                if (message != null) {
                    delay(3_800)
                    PlatformVoiceSearch.showFeedback("")
                }
            } else {
                PlatformVoiceSearch.showFeedback("")
                if (message == null) {
                    voiceSearchFeedback = null
                } else {
                    voiceSearchFeedback = message
                    delay(3_800)
                    if (voiceSearchFeedback == message) {
                        voiceSearchFeedback = null
                    }
                }
            }
        }
        val tabsRouteActive = rootRouteActive
        val navBarScrollState = rememberNuvioNavBarScrollState()
        val navBarStyleSetting by remember { ThemeSettingsRepository.navBarStyle }.collectAsStateWithLifecycle()
        val navBarGlowEnabled by ThemeSettingsRepository.navBarGlowEnabled.collectAsStateWithLifecycle()
        val navBarPosition by ThemeSettingsRepository.navBarPosition.collectAsStateWithLifecycle()
        val navBarGlass by ThemeSettingsRepository.navBarGlass.collectAsStateWithLifecycle()
        val navBarDefaultIconColorEnabled by ThemeSettingsRepository.navBarDefaultIconColorEnabled.collectAsStateWithLifecycle()
        val navBarDefaultIconColor by ThemeSettingsRepository.navBarDefaultIconColor.collectAsStateWithLifecycle()
        val navBarDefaultIconColorOverride = if (navBarDefaultIconColorEnabled) {
            Color(navBarDefaultIconColor or 0xFF000000.toInt())
        } else {
            null
        }
        val floatingBarOnTop = navBarStyleSetting != NavBarStyle.CLASSIC && navBarPosition == NavBarPosition.TOP
        // The backdrop source is only consumed by the custom floating bar, not native or CLASSIC navigation.
        val floatingBarVisible = tabsRouteActive && !useNativeBottomTabs && navBarStyleSetting != NavBarStyle.CLASSIC
        val navBarBackdrop = if (floatingBarVisible) rememberNuvioBackdrop() else null
        val floatingNavigationItems = mainFloatingNavigationItems(
            highlightedTab = highlightedTab,
            showLiveTv = showLiveTvInNavigation,
            onTabSelected = onTabSelected,
            onProfileSelected = onProfileSelected,
            onAddProfileRequested = onAddProfileRequested,
            backdrop = navBarBackdrop,
            defaultIconColorOverride = navBarDefaultIconColorOverride,
            onVoiceSearchRequested = onVoiceSearchLongPress,
        )

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (initialHomeReady) 1f else 0f),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                if (tabsRouteActive && !isTabletLayout && !useNativeBottomTabs && navBarStyleSetting == NavBarStyle.CLASSIC) {
                    MainClassicNavigationBar(
                        highlightedTab = highlightedTab,
                        showLiveTv = showLiveTvInNavigation,
                        onTabSelected = onTabSelected,
                        onProfileSelected = onProfileSelected,
                        onAddProfileRequested = onAddProfileRequested,
                    )
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(
                    LocalScreenActive provides tabsRouteActive,
                    LocalNuvioBottomNavigationOverlayPadding provides when {
                        tabsRouteActive && useNativeBottomTabs -> 49.dp
                        // A top pill floats over the content like the tablet CLASSIC bar, so
                        // nothing needs to be kept clear at the bottom.
                        tabsRouteActive && navBarStyleSetting != NavBarStyle.CLASSIC && !floatingBarOnTop ->
                            72.dp + if (
                                voiceSearchUiState.isSurfaceActive ||
                                voiceSearchFeedback != null ||
                                onOpenTypedSearch != null
                            ) 76.dp else 0.dp
                        else -> 0.dp
                    },
                    LocalNuvioNavBarScrollState provides navBarScrollState,
                    LocalNuvioTabletNavLayout provides isTabletLayout,
                ) {
                    AppTabHost(
                        selectedTab = selectedTab,
                        requests = requests,
                        state = state,
                        actions = tabActions,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (floatingBarVisible) {
                                    navBarBackdrop?.let { Modifier.nuvioBackdropSource(it) } ?: Modifier
                                } else {
                                    Modifier
                                },
                            )
                            .then(if (tabsRouteActive && navBarStyleSetting == NavBarStyle.ADAPTIVE) Modifier.nestedScroll(navBarScrollState.nestedScrollConnection) else Modifier)
                            .padding(innerPadding),
                    )
                }

                // CLASSIC keeps the previous per-form-factor chrome: a top rail on
                // tablet/landscape and the solid bottom bar on phones. Every other
                // style now uses the floating pill at the bottom on all sizes.
                if (isTabletLayout && !useNativeBottomTabs && navBarStyleSetting == NavBarStyle.CLASSIC) {
                    TabletFloatingTopBar(
                        selectedTab = highlightedTab,
                        showLiveTv = showLiveTvInNavigation,
                        onTabSelected = onTabSelected,
                        onProfileSelected = onProfileSelected,
                        onAddProfileRequested = onAddProfileRequested,
                    )
                }

                if (floatingBarVisible) {
                    when (navBarStyleSetting) {
                        NavBarStyle.EXPANDED -> navBarScrollState.expand()
                        NavBarStyle.COMPACT -> navBarScrollState.collapse()
                        else -> {}
                    }
                    Column(
                        modifier = Modifier
                            .align(if (floatingBarOnTop) Alignment.TopCenter else Alignment.BottomCenter)
                            .fillMaxSize(),
                        verticalArrangement = if (floatingBarOnTop) Arrangement.Top else Arrangement.Bottom,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val voiceSearchMessage = voiceSearchFeedback ?: voiceSearchDisplayText
                        // Catalogue misses keep their recovery action visible until the user
                        // opens Search or cancels. Device/recognizer errors remain transient.
                        val showVoiceSearchMessage =
                            (voiceSearchUiState.isSurfaceActive ||
                                voiceSearchFeedback != null ||
                                onOpenTypedSearch != null) &&
                                voiceSearchMessage.isNotBlank()
                        val voiceSearchIsListening =
                            voiceSearchUiState.phase == com.nuvio.app.features.voice.VoiceSearchPhase.Listening
                        val voiceSearchIsBusy = when (voiceSearchUiState.phase) {
                            com.nuvio.app.features.voice.VoiceSearchPhase.RequestingPermission,
                            com.nuvio.app.features.voice.VoiceSearchPhase.PreparingOnDeviceRecognizer,
                            com.nuvio.app.features.voice.VoiceSearchPhase.ProcessingFinalResult,
                            com.nuvio.app.features.voice.VoiceSearchPhase.SearchingLocal,
                            com.nuvio.app.features.voice.VoiceSearchPhase.SearchingConnectedSources,
                            com.nuvio.app.features.voice.VoiceSearchPhase.OpeningDetail -> true
                            else -> false
                        }
                        // A catalogue miss has a clear recovery path; reserve error styling for
                        // recognizer, permission and catalogue-read failures.
                        val voiceSearchHasError =
                            (voiceSearchUiState.statusMessage != null &&
                                voiceSearchUiState.statusMessage != VoiceSearchStatusMessage.NoLocalMatch) ||
                                voiceSearchFeedback != null
                        if (floatingBarOnTop) {
                            MainFloatingNavigationBar(
                                modifier = Modifier.fillMaxWidth(),
                                scrollState = navBarScrollState,
                                backdrop = navBarBackdrop,
                                contentPadding = PaddingValues(
                                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp,
                                    bottom = 8.dp,
                                ),
                                items = floatingNavigationItems,
                                glowEnabled = navBarGlowEnabled,
                                inlineLabels = isTabletLayout,
                                glassStyle = navBarGlass,
                                defaultIconColorOverride = navBarDefaultIconColorOverride,
                                voiceSearchActive = voiceSearchUiState.isSurfaceActive || voiceSearchFeedback != null,
                                voiceSearchLevel = voiceSearchLevel,
                                onVoiceSearchCancel = VoiceSearchCoordinator::cancel,
                                voiceSearchAccessibilityDescription = voiceSearchFeedback ?: voiceSearchAccessibilityDescription,
                            )
                            AnimatedVisibility(
                                visible = showVoiceSearchMessage,
                                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 3 },
                                exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 4 },
                                modifier = Modifier.padding(top = 8.dp),
                            ) {
                                VoiceSearchStatusCard(
                                    message = voiceSearchMessage,
                                    transcript = voiceSearchUiState.transcript,
                                    statusLabel = if (voiceSearchHasError) {
                                        stringResource(Res.string.compose_nav_search)
                                    } else {
                                        voiceSearchAccessibilityDescription
                                    },
                                    isListening = voiceSearchIsListening,
                                    isBusy = voiceSearchIsBusy,
                                    isError = voiceSearchHasError,
                                    voiceSearchLevel = voiceSearchLevel,
                                    isLocalCatalogueMiss = voiceSearchUiState.statusMessage == VoiceSearchStatusMessage.NoLocalMatch,
                                    onCancel = VoiceSearchCoordinator::cancel,
                                    onOpenSearch = onOpenTypedSearch,
                                )
                            }
                        } else {
                            AnimatedVisibility(
                                visible = showVoiceSearchMessage,
                                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 3 },
                                exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 4 },
                                modifier = Modifier.padding(bottom = 8.dp),
                            ) {
                                VoiceSearchStatusCard(
                                    message = voiceSearchMessage,
                                    transcript = voiceSearchUiState.transcript,
                                    statusLabel = if (voiceSearchHasError) {
                                        stringResource(Res.string.compose_nav_search)
                                    } else {
                                        voiceSearchAccessibilityDescription
                                    },
                                    isListening = voiceSearchIsListening,
                                    isBusy = voiceSearchIsBusy,
                                    isError = voiceSearchHasError,
                                    voiceSearchLevel = voiceSearchLevel,
                                    isLocalCatalogueMiss = voiceSearchUiState.statusMessage == VoiceSearchStatusMessage.NoLocalMatch,
                                    onCancel = VoiceSearchCoordinator::cancel,
                                    onOpenSearch = onOpenTypedSearch,
                                )
                            }
                            MainFloatingNavigationBar(
                                modifier = Modifier.fillMaxWidth(),
                                scrollState = navBarScrollState,
                                backdrop = navBarBackdrop,
                                contentPadding = floatingNavigationBarPadding(),
                                items = floatingNavigationItems,
                                glowEnabled = navBarGlowEnabled,
                                inlineLabels = isTabletLayout,
                                glassStyle = navBarGlass,
                                defaultIconColorOverride = navBarDefaultIconColorOverride,
                                voiceSearchActive = voiceSearchUiState.isSurfaceActive || voiceSearchFeedback != null,
                                voiceSearchLevel = voiceSearchLevel,
                                onVoiceSearchCancel = VoiceSearchCoordinator::cancel,
                                voiceSearchAccessibilityDescription = voiceSearchFeedback ?: voiceSearchAccessibilityDescription,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceSearchStatusCard(
    message: String,
    transcript: String,
    statusLabel: String,
    isListening: Boolean,
    isBusy: Boolean,
    isError: Boolean,
    voiceSearchLevel: StateFlow<Float>,
    isLocalCatalogueMiss: Boolean,
    onCancel: () -> Unit,
    onOpenSearch: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (isError) colors.error else colors.primary
    val icon = when {
        onOpenSearch != null -> Icons.Rounded.Search
        isError -> Icons.Rounded.Close
        isListening -> Icons.Rounded.Mic
        else -> Icons.Rounded.Search
    }
    val statusContent = if (isLocalCatalogueMiss) {
        voiceSearchNoLocalMatchContent(
            transcript = transcript,
            phaseMessage = message,
            spokenQueryLabel = stringResource(Res.string.voice_search_spoken_query, transcript),
            recoveryHint = stringResource(Res.string.voice_search_error_no_local_match_recovery),
        )
    } else {
        voiceSearchStatusContent(
            transcript = transcript,
            phaseMessage = message,
            isError = isError,
        )
    }

    Surface(
        modifier = Modifier
            .padding(horizontal = 18.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth(),
        color = colors.surface.copy(alpha = 0.985f),
        contentColor = colors.onSurface,
        shadowElevation = 14.dp,
        tonalElevation = 3.dp,
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            1.dp,
            (if (isError) colors.error else if (isListening) colors.primary else colors.outlineVariant)
                .copy(alpha = if (isListening) 0.55f else 0.38f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if ((isListening || isBusy) && !isError) {
                VoiceSearchWaveform(
                    level = voiceSearchLevel,
                    presentationScale = 1f,
                    navigationExpanded = true,
                    accessibilityDescription = statusLabel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(
                            color = accent.copy(alpha = 0.13f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isBusy && !isError) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(19.dp),
                            color = accent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (isListening && !isError) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(accent, CircleShape),
                            )
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = statusContent.primaryText,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    statusContent.supportingText?.let { supportingText ->
                        Text(
                            text = supportingText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onOpenSearch != null) {
                    TextButton(
                        onClick = onOpenSearch,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.compose_nav_search),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                } else {
                    IconButton(
                        onClick = onCancel,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(Res.string.voice_search_cancel),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Keep the high-frequency glass-effect draft flows subscribed in the navigation-bar leaf.
 * Dragging effect sliders then updates this bar without invalidating MainTabsDestination and its tab host.
 */
@Composable
private fun MainFloatingNavigationBar(
    modifier: Modifier,
    scrollState: com.nuvio.app.core.ui.NuvioNavBarScrollState?,
    backdrop: Backdrop?,
    contentPadding: PaddingValues,
    items: List<FloatingNavigationItem>,
    glowEnabled: Boolean,
    inlineLabels: Boolean,
    glassStyle: LiquidGlassStyle,
    defaultIconColorOverride: Color?,
    voiceSearchActive: Boolean = false,
    voiceSearchLevel: StateFlow<Float>,
    onVoiceSearchCancel: (() -> Unit)? = null,
    voiceSearchAccessibilityDescription: String = "Voice search active. Say a movie or TV show title.",
) {
    val liquidGlassBarEffects by ThemeSettingsRepository.navBarLiquidGlassBarEffects.collectAsStateWithLifecycle()
    val liquidGlassSelectionEffects by ThemeSettingsRepository.navBarLiquidGlassSelectionEffects.collectAsStateWithLifecycle()

    FloatingNavigationBar(
        items = items,
        modifier = modifier,
        scrollState = scrollState,
        backdrop = backdrop,
        glassStyle = glassStyle,
        contentPadding = contentPadding,
        glowEnabled = glowEnabled,
        liquidGlassBarEffects = liquidGlassBarEffects,
        liquidGlassSelectionEffects = liquidGlassSelectionEffects,
        inlineLabels = inlineLabels,
        defaultIconColorOverride = defaultIconColorOverride,
        voiceSearchActive = voiceSearchActive,
        voiceSearchLevel = voiceSearchLevel,
        onVoiceSearchCancel = onVoiceSearchCancel,
        voiceSearchAccessibilityDescription = voiceSearchAccessibilityDescription,
    )
}

@Composable
internal fun mainFloatingNavigationItems(
    highlightedTab: AppScreenTab,
    showLiveTv: Boolean,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
    backdrop: Backdrop?,
    defaultIconColorOverride: Color? = null,
    onVoiceSearchRequested: (() -> Unit)? = null,
): List<FloatingNavigationItem> = buildList {
    add(
        FloatingNavigationItem(
            selected = highlightedTab == AppScreenTab.Home,
            onClick = { onTabSelected(AppScreenTab.Home) },
            icon = Icons.Filled.Home,
            label = stringResource(Res.string.compose_nav_home),
        ),
    )
    add(
        FloatingNavigationItem(
            selected = highlightedTab == AppScreenTab.Search,
            onClick = { onTabSelected(AppScreenTab.Search) },
            drawable = Res.drawable.sidebar_search,
            label = stringResource(Res.string.compose_nav_search),
            onLongClick = onVoiceSearchRequested,
            longPressTimeoutMillis = 360L,
        ),
    )
    add(
        FloatingNavigationItem(
            selected = highlightedTab == AppScreenTab.Library,
            onClick = { onTabSelected(AppScreenTab.Library) },
            drawable = Res.drawable.sidebar_library,
            label = stringResource(Res.string.compose_nav_library),
        ),
    )
    if (showLiveTv) {
        add(
            FloatingNavigationItem(
                selected = highlightedTab == AppScreenTab.LiveTv,
                onClick = { onTabSelected(AppScreenTab.LiveTv) },
                icon = Icons.Filled.Tv,
                label = stringResource(Res.string.compose_nav_live_tv),
            ),
        )
    }
    add(
        FloatingNavigationItem(
            selected = highlightedTab == AppScreenTab.Settings,
            onClick = { onTabSelected(AppScreenTab.Settings) },
            label = stringResource(Res.string.compose_nav_profile),
            content = { onClick, iconColorOverride ->
                ProfileSwitcherTab(
                    selected = highlightedTab == AppScreenTab.Settings,
                    onClick = onClick,
                    onProfileSelected = onProfileSelected,
                    onAddProfileRequested = onAddProfileRequested,
                    backdrop = backdrop,
                    popupBelowAnchor = false,
                    defaultIconColorOverride = iconColorOverride ?: defaultIconColorOverride,
                )
            },
            // ProfileSwitcherTab owns its own long-press-and-drag recognizer for quick switching.
            delegateLongPressToChild = true,
        ),
    )
}

@Composable
internal fun MainClassicNavigationBar(
    highlightedTab: AppScreenTab,
    showLiveTv: Boolean,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NuvioClassicNavigationBar(modifier) {
        NavItem(
            selected = highlightedTab == AppScreenTab.Home,
            onClick = { onTabSelected(AppScreenTab.Home) },
            icon = Icons.Filled.Home,
            contentDescription = stringResource(Res.string.compose_nav_home),
        )
        NavItem(
            selected = highlightedTab == AppScreenTab.Search,
            onClick = { onTabSelected(AppScreenTab.Search) },
            icon = Res.drawable.sidebar_search,
            contentDescription = stringResource(Res.string.compose_nav_search),
        )
        NavItem(
            selected = highlightedTab == AppScreenTab.Library,
            onClick = { onTabSelected(AppScreenTab.Library) },
            icon = Res.drawable.sidebar_library,
            contentDescription = stringResource(Res.string.compose_nav_library),
        )
        if (showLiveTv) {
            NavItem(
                selected = highlightedTab == AppScreenTab.LiveTv,
                onClick = { onTabSelected(AppScreenTab.LiveTv) },
                icon = Icons.Filled.Tv,
                contentDescription = stringResource(Res.string.compose_nav_live_tv),
            )
        }
        NavItem(
            selected = highlightedTab == AppScreenTab.Settings,
            onClick = { onTabSelected(AppScreenTab.Settings) },
        ) {
            ProfileSwitcherTab(
                selected = highlightedTab == AppScreenTab.Settings,
                onClick = { onTabSelected(AppScreenTab.Settings) },
                onProfileSelected = onProfileSelected,
                onAddProfileRequested = onAddProfileRequested,
            )
        }
    }
}

@Composable
internal fun BoxScope.SettingsRouteNavigationBar(
    isTabletLayout: Boolean,
    showLiveTv: Boolean,
    backdrop: Backdrop?,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
    onBottomOverlayChanged: (Dp) -> Unit,
) {
    val style by remember { ThemeSettingsRepository.navBarStyle }.collectAsStateWithLifecycle()
    val glowEnabled by ThemeSettingsRepository.navBarGlowEnabled.collectAsStateWithLifecycle()
    val position by ThemeSettingsRepository.navBarPosition.collectAsStateWithLifecycle()
    val glass by ThemeSettingsRepository.navBarGlass.collectAsStateWithLifecycle()
    val liquidGlassBarEffects by ThemeSettingsRepository.navBarLiquidGlassBarEffects.collectAsStateWithLifecycle()
    val liquidGlassSelectionEffects by ThemeSettingsRepository.navBarLiquidGlassSelectionEffects.collectAsStateWithLifecycle()
    val defaultIconColorEnabled by ThemeSettingsRepository.navBarDefaultIconColorEnabled.collectAsStateWithLifecycle()
    val defaultIconColor by ThemeSettingsRepository.navBarDefaultIconColor.collectAsStateWithLifecycle()
    val defaultIconColorOverride = if (defaultIconColorEnabled) {
        Color(defaultIconColor or 0xFF000000.toInt())
    } else {
        null
    }
    val density = LocalDensity.current
    val highlightedTab = AppScreenTab.Settings

    when {
        style == NavBarStyle.CLASSIC && isTabletLayout -> {
            SideEffect { onBottomOverlayChanged(0.dp) }
            TabletFloatingTopBar(
                selectedTab = highlightedTab,
                showLiveTv = showLiveTv,
                onTabSelected = onTabSelected,
                onProfileSelected = onProfileSelected,
                onAddProfileRequested = onAddProfileRequested,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        style == NavBarStyle.CLASSIC -> {
            Box(
                Modifier.align(Alignment.BottomCenter).onSizeChanged {
                    onBottomOverlayChanged(with(density) { it.height.toDp() })
                },
            ) {
                MainClassicNavigationBar(
                    highlightedTab = highlightedTab,
                    showLiveTv = showLiveTv,
                    onTabSelected = onTabSelected,
                    onProfileSelected = onProfileSelected,
                    onAddProfileRequested = onAddProfileRequested,
                )
            }
        }
        else -> {
            val onTop = position == NavBarPosition.TOP
            SideEffect { onBottomOverlayChanged(if (onTop) 0.dp else 72.dp) }
            FloatingNavigationBar(
                items = mainFloatingNavigationItems(
                    highlightedTab = highlightedTab,
                    showLiveTv = showLiveTv,
                    onTabSelected = onTabSelected,
                    onProfileSelected = onProfileSelected,
                    onAddProfileRequested = onAddProfileRequested,
                    backdrop = backdrop,
                    defaultIconColorOverride = defaultIconColorOverride,
                ),
                modifier = Modifier.align(if (onTop) Alignment.TopCenter else Alignment.BottomCenter),
                scrollState = if (style == NavBarStyle.COMPACT) {
                    remember { com.nuvio.app.core.ui.NuvioNavBarScrollState().apply { collapse() } }
                } else {
                    null
                },
                backdrop = backdrop,
                contentPadding = if (onTop) {
                    PaddingValues(
                        top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp,
                        bottom = 8.dp,
                    )
                } else {
                    floatingNavigationBarPadding()
                },
                glowEnabled = glowEnabled,
                inlineLabels = isTabletLayout,
                glassStyle = glass,
                liquidGlassBarEffects = liquidGlassBarEffects,
                liquidGlassSelectionEffects = liquidGlassSelectionEffects,
                defaultIconColorOverride = defaultIconColorOverride,
            )
        }
    }
}
