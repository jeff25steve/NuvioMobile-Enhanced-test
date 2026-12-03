package com.nuvio.app.features.library

import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import com.nuvio.app.features.downloads.DownloadsQueueDialog
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsSettingsRepository
import com.nuvio.app.features.downloads.DeviceStorageBar
import com.nuvio.app.features.downloads.DownloadDeleteConfirmation
import com.nuvio.app.features.downloads.OpenDownloadsFolderButton
import com.nuvio.app.features.downloads.formatDownloadPercent
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.nuvio.app.core.i18n.localizedMonthName
import com.nuvio.app.core.i18n.localizedShortMonthName
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.shouldDrawNuvioInputFieldOutline
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.isLiquidGlassBackdropReady
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceGroup
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfacePreferenceEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.ui.glass.liquidGlassIconTint
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.i18n.localizedByteUnit
import com.nuvio.app.core.format.resolveReleaseInfoForDisplay
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.DisintegratingContainer
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSegmentedControl
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSearchField
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.LocalNuvioThemeTokens
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundActive
import com.nuvio.app.core.ui.shimmer
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioViewAllPillSize
import com.nuvio.app.core.ui.ScopedDisintegrationTracker
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.cloud.cloudLibraryHasActiveFilters
import com.nuvio.app.features.cloud.clearCloudLibraryFilters
import com.nuvio.app.features.cloud.effectiveCloudLibraryProviderId
import com.nuvio.app.features.cloud.findCloudLibraryItemByKey
import com.nuvio.app.features.cloud.projectCloudLibraryItems
import com.nuvio.app.features.cloud.reconcileCloudLibrarySelectedItemKey
import com.nuvio.app.features.cloud.TorboxCloudConnectDialog
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.settings.isLocalBackgroundImageUri
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.home.components.rememberPosterGridColumnCount
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import com.nuvio.app.features.watched.WatchedClock
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonsUiState
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.ui.rememberScreenActiveInfiniteFloat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Only the Saved title header needs an opaque backing beneath its fading scrim. */
import kotlin.math.roundToLong

internal fun LazyListScope.cloudLibraryContent(
    uiState: CloudLibraryUiState,
    artworkBackgroundActive: Boolean,
    cloudFiltersGlassEnabled: Boolean,
    cloudSearchGlassEnabled: Boolean,
    cloudCardsGlassEnabled: Boolean,
    selectedProviderId: String?,
    selectedType: CloudLibraryItemType?,
    selectedCloudItemKey: String?,
    searchQuery: String,
    searchVisible: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onProviderSelected: (String?) -> Unit,
    onTypeSelected: (CloudLibraryItemType?) -> Unit,
    onItemSelected: (CloudLibraryItem) -> Unit,
    onFileSelected: (CloudLibraryItem, CloudLibraryFile) -> Unit,
    onBackToItems: () -> Unit,
    onRefresh: () -> Unit,
    onConnectCloudClick: (() -> Unit)?,
    onConnectTorboxApiKeyClick: (() -> Unit)? = null,
) {
    when {
        !uiState.isLoaded -> {
            cloudLibrarySkeletonItems()
        }

        !uiState.isEnabled -> {
            item {
                HomeEmptyStateCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    title = stringResource(Res.string.cloud_library_disabled_title),
                    message = stringResource(Res.string.cloud_library_disabled_message),
                    actionLabel = stringResource(Res.string.cloud_library_disabled_action),
                    onActionClick = onConnectCloudClick,
                )
            }
            cloudLibraryTorboxApiKeyConnectItem(onConnectTorboxApiKeyClick)
        }

        !uiState.hasConnectedProvider && uiState.isRefreshing -> {
            cloudLibrarySkeletonItems()
        }

        !uiState.hasConnectedProvider -> {
            item {
                HomeEmptyStateCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    title = stringResource(Res.string.cloud_library_connect_title),
                    message = stringResource(Res.string.cloud_library_connect_message),
                    actionLabel = stringResource(Res.string.cloud_library_connect_action),
                    onActionClick = onConnectCloudClick,
                )
            }
            cloudLibraryTorboxApiKeyConnectItem(onConnectTorboxApiKeyClick)
        }

        else -> {
            // Provider credentials can be removed while this screen remains composed. A stale
            // saved selection must not leave the user trapped in an empty filtered view.
            val effectiveSelectedProviderId = effectiveCloudLibraryProviderId(
                selectedProviderId = selectedProviderId,
                providers = uiState.providers,
            )
            val filterProjection = projectCloudLibraryItems(
                providers = uiState.providers,
                selectedProviderId = effectiveSelectedProviderId,
                selectedType = selectedType,
                searchQuery = searchQuery,
            )
            val availableTypes = filterProjection.availableTypes
            val effectiveSelectedType = filterProjection.effectiveSelectedType
            val trimmedQuery = filterProjection.trimmedQuery
            val hasActiveFilter = cloudLibraryHasActiveFilters(
                selectedProviderId = effectiveSelectedProviderId,
                selectedType = effectiveSelectedType,
                searchQuery = trimmedQuery,
            )
            val filteredItems = filterProjection.filteredItems
            val selectedItem = findCloudLibraryItemByKey(filteredItems, selectedCloudItemKey)

            if (selectedItem != null) {
                cloudLibraryFilePickerContent(
                    cloudItem = selectedItem,
                    keyPrefix = "cloud-library-picker-${selectedItem.stableKey}",
                    onBack = onBackToItems,
                    onFileSelected = { file -> onFileSelected(selectedItem, file) },
                    glassEnabled = cloudCardsGlassEnabled,
                )
            } else {
                stickyHeader(key = "cloud-library-search") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(libraryCloudToolbarBackgroundColor(artworkBackgroundActive))
                            .nuvioConsumePointerEvents(),
                    ) {
                        CloudLibraryToolbar(
                            uiState = uiState,
                            selectedProviderId = effectiveSelectedProviderId,
                            selectedType = effectiveSelectedType,
                            availableTypes = availableTypes,
                            onProviderSelected = onProviderSelected,
                            onTypeSelected = onTypeSelected,
                            onRefresh = onRefresh,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            showClearFilters = hasActiveFilter,
                            onClearFilters = {
                                clearCloudLibraryFilters(
                                    onProviderSelected = onProviderSelected,
                                    onTypeSelected = onTypeSelected,
                                    onSearchQueryChange = onSearchQueryChange,
                                )
                            },
                        )
                        AnimatedVisibility(
                            visible = searchVisible,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            val focusRequester = remember { FocusRequester() }
                            val nativeSearchEnabled = isNativeLiquidGlassControlsAvailable() &&
                                cloudSearchGlassEnabled
                            var nativeFocusRequestCount by remember { mutableStateOf(0) }
                            LaunchedEffect(nativeSearchEnabled) {
                                if (nativeSearchEnabled) {
                                    nativeFocusRequestCount += 1
                                } else {
                                    runCatching { focusRequester.requestFocus() }
                                }
                            }
                            val cloudSearchShape = liquidGlassShape(
                                LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                RoundedCornerShape(12.dp),
                            )
                            CloudLibrarySearchField(
                                query = searchQuery,
                                onQueryChange = onSearchQueryChange,
                                nativeGlassEnabled = nativeSearchEnabled,
                                focusRequestCount = nativeFocusRequestCount,
                                transparentContainer = cloudSearchGlassEnabled,
                                shape = cloudSearchShape,
                                showOutline = shouldDrawNuvioInputFieldOutline(
                                    glassSurfaceEnabled = cloudSearchGlassEnabled,
                                    glassRimCanRender = cloudSearchGlassEnabled &&
                                        isLiquidGlassBackdropReady(LocalLiquidGlassBackdrop.current),
                                ),
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .then(
                                        if (cloudSearchGlassEnabled && !nativeSearchEnabled) {
                                            Modifier.liquidGlassForSurface(
                                                surface = LiquidGlassSurface.LIBRARY_CLOUD_SEARCH,
                                                shape = cloudSearchShape,
                                                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
                                                fallback = MaterialTheme.nuvio.colors.surfaceCard,
                                                blurRadius = 12.dp,
                                                refractionHeight = 6.dp,
                                                refractionAmount = 9.dp,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .then(
                                        if (nativeSearchEnabled) Modifier
                                        else Modifier.focusRequester(focusRequester),
                                    ),
                            )
                        }
                    }
                }

                val visibleProviderStates = uiState.providers.filter { providerState ->
                    effectiveSelectedProviderId == null || providerState.providerId == effectiveSelectedProviderId
                }
                val failedProviderStates = visibleProviderStates.filter { providerState ->
                    !providerState.errorMessage.isNullOrBlank() && providerState.items.isEmpty()
                }
                failedProviderStates.forEach { providerState ->
                    item(key = "cloud-error-${providerState.providerId}") {
                        HomeEmptyStateCard(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            title = stringResource(Res.string.cloud_library_load_failed, providerState.providerName),
                            message = providerState.errorMessage.orEmpty(),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = onRefresh,
                        )
                    }
                }

                if (filteredItems.isNotEmpty()) {
                    item(key = "cloud-library-results-count") {
                        CloudLibraryResultsHeader(resultCount = filteredItems.size)
                    }
                }

                if (uiState.isRefreshing && filteredItems.isEmpty()) {
                    cloudLibrarySkeletonItems()
                } else if (filteredItems.isEmpty() && failedProviderStates.isEmpty()) {
                    item {
                        HomeEmptyStateCard(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            title = stringResource(
                                if (hasActiveFilter) {
                                    Res.string.cloud_library_no_matches_title
                                } else {
                                    Res.string.cloud_library_empty_title
                                },
                            ),
                            message = stringResource(
                                if (hasActiveFilter) {
                                    Res.string.cloud_library_no_matches_message
                                } else {
                                    Res.string.cloud_library_empty_message
                                },
                            ),
                            actionLabel = if (hasActiveFilter) {
                                stringResource(Res.string.action_clear)
                            } else {
                                stringResource(Res.string.action_retry)
                            },
                            onActionClick = if (hasActiveFilter) {
                                {
                                    clearCloudLibraryFilters(
                                        onProviderSelected = onProviderSelected,
                                        onTypeSelected = onTypeSelected,
                                        onSearchQueryChange = onSearchQueryChange,
                                    )
                                }
                            } else {
                                onRefresh
                            },
                        )
                    }
                } else {
                    items(
                        items = filteredItems,
                        key = { item -> item.stableKey },
                    ) { item ->
                        LiquidGlassTextContrastScope(enabled = cloudCardsGlassEnabled) {
                            CloudLibraryRow(
                                item = item,
                                onClick = { onItemSelected(item) },
                                glassEnabled = cloudCardsGlassEnabled,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CloudLibraryResultsHeader(
    resultCount: Int,
    modifier: Modifier = Modifier,
) {
    if (resultCount <= 0) return

    val resultLabel = stringResource(
        if (resultCount == 1) Res.string.cloud_library_results_singular
        else Res.string.cloud_library_results_plural,
        resultCount,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("cloud-library-result-count"),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = resultLabel,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun CloudLibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    nativeGlassEnabled: Boolean = false,
    focusRequestCount: Int = 0,
    transparentContainer: Boolean = false,
    shape: Shape = RoundedCornerShape(12.dp),
    showOutline: Boolean = true,
    onGlassSurfaceInteracted: (() -> Unit)? = null,
) {
    var nativeSearchFocused by remember { mutableStateOf(false) }
    LiquidGlassTextContrastScope(enabled = transparentContainer) {
        if (nativeGlassEnabled) {
            val placeholder = stringResource(Res.string.cloud_library_search_label)
            NuvioNativeLiquidGlassSearchField(
                value = query,
                placeholder = placeholder,
                accessibilityLabel = placeholder,
                focusRequestCount = focusRequestCount,
                shouldBeFocused = nativeSearchFocused,
                onValueChange = onQueryChange,
                onFocusChanged = { focused ->
                    nativeSearchFocused = focused
                    if (focused) onGlassSurfaceInteracted?.invoke()
                },
                modifier = modifier.fillMaxWidth(),
            )
        } else {
            val tokens = MaterialTheme.nuvio
            val inputTextStyle = MaterialTheme.typography.bodyLarge
                .merge(LocalTextStyle.current)
                .copy(color = if (transparentContainer) tokens.colors.textPrimary else MaterialTheme.colorScheme.onSurface)
            val colors = when {
                !transparentContainer -> OutlinedTextFieldDefaults.colors()
                showOutline -> OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                )
                else -> OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = modifier
                    .fillMaxWidth()
                    .onFocusChanged { state -> if (state.isFocused) onGlassSurfaceInteracted?.invoke() },
                singleLine = true,
                shape = shape,
                textStyle = inputTextStyle,
                placeholder = {
                    Text(
                        text = stringResource(Res.string.cloud_library_search_label),
                        color = if (transparentContainer) tokens.colors.textMuted else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = liquidGlassIconTint(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH, MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(Res.string.compose_search_clear),
                                tint = liquidGlassIconTint(LiquidGlassSurface.LIBRARY_CLOUD_SEARCH, MaterialTheme.colorScheme.onSurfaceVariant),
                            )
                        }
                    }
                },
                colors = colors,
            )
        }
    }
}

private fun LazyListScope.cloudLibraryTorboxApiKeyConnectItem(
    onClick: (() -> Unit)?,
) {
    if (onClick == null) return
    item(key = "cloud-library-connect-torbox-api-key") {
        DialogButton(
            text = stringResource(Res.string.cloud_library_connect_torbox_api_key),
            onClick = onClick,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .fillMaxWidth(),
            style = DialogButtonStyle.Secondary,
        )
    }
}

private fun LazyListScope.cloudLibrarySkeletonItems() {
    item(key = "cloud-library-skeleton-toolbar") {
        CloudLibrarySkeletonToolbar(
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    items(3) {
        CloudLibrarySkeletonRow()
    }
}


@Composable
internal fun CloudLibraryToolbar(
    uiState: CloudLibraryUiState,
    selectedProviderId: String?,
    selectedType: CloudLibraryItemType?,
    availableTypes: List<CloudLibraryItemType>,
    onProviderSelected: (String?) -> Unit,
    onTypeSelected: (CloudLibraryItemType?) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
    previewProviderOptions: List<NuvioDropdownOption>? = null,
    showClearFilters: Boolean = false,
    onClearFilters: () -> Unit = {},
) {
    val providerOptions = previewProviderOptions ?: buildList {
        add(NuvioDropdownOption(key = "", label = stringResource(Res.string.cloud_library_provider_all)))
        addAll(
            uiState.providers.map { provider ->
                NuvioDropdownOption(
                    key = provider.providerId,
                    label = provider.providerName,
                )
            },
        )
    }
    val typeOptions = buildList {
        add(NuvioDropdownOption(key = "", label = stringResource(Res.string.cloud_library_type_all)))
        addAll(
            availableTypes.map { type ->
                NuvioDropdownOption(
                    key = type.name,
                    label = cloudLibraryTypeLabel(type),
                )
            },
        )
    }
    val selectedProviderName = providerOptions
        .firstOrNull { option -> option.key == selectedProviderId.orEmpty() }
        ?.label
        ?: stringResource(Res.string.cloud_library_provider_all)
    val cloudFiltersGlassEnabled = isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val selectedTypeLabel = selectedType?.let { type -> cloudLibraryTypeLabel(type) }
        ?: stringResource(Res.string.cloud_library_type_all)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NuvioDropdownChip(
                    title = stringResource(Res.string.cloud_library_select_provider),
                    label = selectedProviderName,
                    selectedKey = selectedProviderId.orEmpty(),
                    options = providerOptions,
                    enabled = providerOptions.size > 1,
                    onSelected = { option ->
                        onProviderSelected(option.key.ifBlank { null })
                    },
                    glassSurface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                    previewGlass = previewGlass,
                    selectedPreviewSurface = selectedPreviewSurface,
                    onGlassSurfaceInteracted = {
                        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                    },
                )
                NuvioDropdownChip(
                    title = stringResource(Res.string.cloud_library_select_type),
                    label = selectedTypeLabel,
                    selectedKey = selectedType?.name.orEmpty(),
                    options = typeOptions,
                    enabled = typeOptions.size > 1,
                    onSelected = { option ->
                        val type = option.key
                            .takeIf { it.isNotBlank() }
                            ?.let(CloudLibraryItemType::valueOf)
                        onTypeSelected(type)
                    },
                    glassSurface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                    previewGlass = previewGlass,
                    selectedPreviewSurface = selectedPreviewSurface,
                    onGlassSurfaceInteracted = {
                        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                    },
                )
            }
            val refreshShape = liquidGlassShape(
                surface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                defaultShape = CircleShape,
                preview = previewGlass,
            )
            IconButton(
                enabled = uiState.isEnabled && !uiState.isRefreshing,
                onClick = {
                    onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                    onRefresh()
                },
                modifier = Modifier
                    .size(40.dp)
                    .then(
                        if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_FILTERS && previewGlass) {
                            Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape).padding(2.dp)
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (cloudFiltersGlassEnabled) {
                            Modifier.liquidGlassForSurface(
                                surface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                                shape = refreshShape,
                                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                                fallback = MaterialTheme.colorScheme.surfaceContainerLow,
                                blurRadius = 12.dp,
                                refractionHeight = 6.dp,
                                refractionAmount = 9.dp,
                                preview = previewGlass,
                            )
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (uiState.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(18.dp)
                            .semantics {
                                contentDescription = stringResource(Res.string.cloud_library_refresh)
                            },
                        strokeWidth = 2.dp,
                        color = liquidGlassIconTint(
                            LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.cloud_library_refresh),
                        tint = liquidGlassIconTint(
                            LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        }
        if (showClearFilters) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onClearFilters) {
                    Text(stringResource(Res.string.cloud_library_clear_filters))
                }
            }
        }
    }
}


@Composable
internal fun CloudLibraryRow(
    item: CloudLibraryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    val playableCount = item.playableFiles.size
    val colorScheme = MaterialTheme.colorScheme
    val tokens = MaterialTheme.nuvio
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = RoundedCornerShape(20.dp),
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val openItem = {
        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
        onClick()
    }
    val cloudActionDescription = if (playableCount > 1) {
        stringResource(Res.string.cloud_library_choose_file_for, item.name)
    } else {
        stringResource(Res.string.cloud_library_play_item, item.name)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.18f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_CARDS) {
                    Modifier.border(2.dp, colorScheme.primary, glassShape)
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) {
                if (playableCount > 0) contentDescription = cloudActionDescription
            }
            .clickable(
                enabled = playableCount > 0,
                role = Role.Button,
                onClick = openItem,
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
        contentColor = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
        border = if (renderGlass) null else BorderStroke(
            1.dp,
            colorScheme.outlineVariant.copy(alpha = 0.38f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = cloudLibrarySubtitle(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (renderGlass) tokens.colors.textSecondary else colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (playableCount > 0) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = CircleShape,
                        color = colorScheme.primaryContainer,
                        contentColor = colorScheme.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playableCount > 1) {
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CloudLibraryMetadataPill(label = item.providerName)
                CloudLibraryMetadataPill(label = cloudLibraryTypeLabel(item.type))
            }

            Text(
                text = cloudLibraryStatusLine(item),
                style = MaterialTheme.typography.labelMedium,
                color = if (renderGlass) tokens.colors.textMuted else colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            item.progressFraction?.takeIf { it in 0f..0.999f }?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = colorScheme.primary,
                    trackColor = colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryMetadataPill(label: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Emits a Cloud file picker into the Library's existing LazyColumn. The header and file rows
 * are separate stable items, so a large remote archive never creates a nested vertical scroller
 * or eagerly composes every playable file.
 */
internal fun LazyListScope.cloudLibraryFilePickerContent(
    cloudItem: CloudLibraryItem,
    keyPrefix: String,
    onBack: () -> Unit,
    onFileSelected: (CloudLibraryFile) -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    item(key = "$keyPrefix-header", contentType = "cloud_file_picker_header") {
        LiquidGlassTextContrastScope(enabled = glassEnabled) {
            CloudLibraryFilePickerHeader(
                item = cloudItem,
                onBack = onBack,
                modifier = modifier,
                glassEnabled = glassEnabled,
                previewGlass = previewGlass,
                selectedPreviewSurface = selectedPreviewSurface,
            )
        }
    }

    val files = cloudItem.playableFiles
    if (files.isEmpty()) {
        item(key = "$keyPrefix-empty", contentType = "cloud_file_picker_empty") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(Res.string.cloud_library_no_files_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(Res.string.cloud_library_no_files_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        items(
            items = files,
            key = { file -> "$keyPrefix-file-${file.id.length}-${file.id}" },
            contentType = { "cloud_library_file_row" },
        ) { file ->
            LiquidGlassTextContrastScope(enabled = glassEnabled) {
                CloudLibraryFileRow(
                    file = file,
                    onClick = { onFileSelected(file) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    glassEnabled = glassEnabled,
                    previewGlass = previewGlass,
                    onPreviewSurfaceSelected = onPreviewSurfaceSelected,
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryFilePickerHeader(
    item: CloudLibraryItem,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
) {
    val tokens = MaterialTheme.nuvio
    val colorScheme = MaterialTheme.colorScheme
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = MaterialTheme.shapes.medium,
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.18f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else Modifier,
            )
            .then(
                if (selectedPreviewSurface == LiquidGlassSurface.LIBRARY_CLOUD_CARDS) {
                    Modifier.border(2.dp, colorScheme.primary, glassShape)
                } else Modifier,
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.action_back),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(Res.string.cloud_library_file_picker_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CloudLibraryMetadataPill(label = item.providerName)
                    CloudLibraryMetadataPill(label = cloudLibraryTypeLabel(item.type))
                }
            }
        }
    }
}

@Composable
private fun CloudLibraryFileRow(
    file: CloudLibraryFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = false,
    previewGlass: Boolean = false,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val colorScheme = MaterialTheme.colorScheme
    val glassShape = liquidGlassShape(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        defaultShape = RoundedCornerShape(16.dp),
        preview = previewGlass,
    )
    val renderGlass = glassEnabled && isLiquidGlassSurfaceEffectivelyEnabled(
        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
        preview = previewGlass,
        platformSupported = if (previewGlass) isLiquidGlassAvailable() else isLiquidGlassSupported(),
    )
    val fileActionDescription = stringResource(Res.string.cloud_library_play_file_named, file.name)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .then(
                if (renderGlass) {
                    Modifier.liquidGlassForSurface(
                        surface = LiquidGlassSurface.LIBRARY_CLOUD_CARDS,
                        shape = glassShape,
                        tint = colorScheme.surface.copy(alpha = 0.16f),
                        fallback = tokens.colors.surfaceCard,
                        blurRadius = 12.dp,
                        refractionHeight = 6.dp,
                        refractionAmount = 9.dp,
                        withShadow = true,
                        preview = previewGlass,
                    )
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = fileActionDescription
            }
            .clickable(
                role = Role.Button,
                onClick = {
                    onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_CARDS)
                    onClick()
                },
            ),
        shape = glassShape,
        color = if (renderGlass) Color.Transparent else colorScheme.surfaceContainerLow,
        border = if (renderGlass) null else BorderStroke(
            1.dp,
            colorScheme.outlineVariant.copy(alpha = 0.32f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (renderGlass) tokens.colors.textPrimary else colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val fileDetail = file.sizeBytes?.let(::formatCloudBytes)
                    ?: file.mimeType?.takeIf(String::isNotBlank)
                if (!fileDetail.isNullOrBlank()) {
                    Text(
                        text = fileDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (renderGlass) tokens.colors.textSecondary else colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                color = colorScheme.primaryContainer,
                contentColor = colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun cloudLibrarySubtitle(item: CloudLibraryItem): String {
    val fileLine = when (val playableCount = item.playableFiles.size) {
        0 -> stringResource(Res.string.cloud_library_no_playable_files)
        1 -> item.playableFiles.first().name
        else -> stringResource(Res.string.cloud_library_playable_file_count, playableCount)
    }
    return fileLine
}

@Composable
private fun cloudLibraryStatusLine(item: CloudLibraryItem): String {
    val fallback = if (item.playableFiles.isEmpty()) {
        stringResource(Res.string.cloud_library_no_playable_files)
    } else {
        stringResource(Res.string.cloud_library_status_ready)
    }
    return listOfNotNull(
        item.status?.toDisplayStatus(),
        item.sizeBytes?.let(::formatCloudBytes),
        item.progressFraction?.let { formatDownloadPercent(it) },
    ).joinToString(" • ").ifBlank { fallback }
}

@Composable
private fun cloudLibraryTypeLabel(type: CloudLibraryItemType): String =
    when (type) {
        CloudLibraryItemType.Torrent -> stringResource(Res.string.cloud_library_type_torrents)
        CloudLibraryItemType.Usenet -> stringResource(Res.string.cloud_library_type_usenet)
        CloudLibraryItemType.WebDownload -> stringResource(Res.string.cloud_library_type_web)
        CloudLibraryItemType.File -> stringResource(Res.string.cloud_library_type_files)
    }

internal fun formatCloudBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 ${localizedByteUnit("B")}"
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    val value = bytes.toDouble()
    fun formatted(unit: Double): String = "${((value / unit) * 10.0).roundToLong() / 10.0}"
    return when {
        value >= gib -> "${formatted(gib)} ${localizedByteUnit("GB")}"
        value >= mib -> "${formatted(mib)} ${localizedByteUnit("MB")}"
        value >= kib -> "${formatted(kib)} ${localizedByteUnit("KB")}"
        else -> "$bytes ${localizedByteUnit("B")}"
    }
}

private fun String.toDisplayStatus(): String =
    replace('_', ' ')
        .lowercase()
        .replaceFirstChar { it.titlecase() }

@Composable
private fun CloudLibrarySkeletonToolbar(
    modifier: Modifier = Modifier,
) {
    val brush = rememberCloudLibrarySkeletonBrush()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CloudSkeletonBlock(brush = brush, width = 112.dp, height = 36.dp, cornerRadius = 12.dp)
            CloudSkeletonBlock(brush = brush, width = 92.dp, height = 36.dp, cornerRadius = 12.dp)
        }
    }
}

@Composable
private fun CloudLibrarySkeletonRow(
    modifier: Modifier = Modifier,
) {
    val brush = rememberCloudLibrarySkeletonBrush()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.74f),
                        height = 18.dp,
                        cornerRadius = 6.dp,
                    )
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.9f),
                        height = 14.dp,
                        cornerRadius = 6.dp,
                    )
                    CloudSkeletonBlock(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth(0.52f),
                        height = 12.dp,
                        cornerRadius = 6.dp,
                    )
                }
                CloudSkeletonBlock(brush = brush, width = 48.dp, height = 48.dp, cornerRadius = 24.dp)
            }
        }
    }
}

@Composable
private fun rememberCloudLibrarySkeletonBrush(): Brush {
    val shimmerColors = listOf(
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
    )
    val translateAnim by rememberScreenActiveInfiniteFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
    )
    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(translateAnim - 200f, 0f),
        end = Offset(translateAnim, 0f),
    )
}

@Composable
private fun CloudSkeletonBlock(
    brush: Brush,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp,
    cornerRadius: Dp,
) {
    val sizeModifier = if (width != null) {
        modifier.size(width = width, height = height)
    } else {
        modifier.height(height)
    }
    Box(
        modifier = sizeModifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush),
    )
}
