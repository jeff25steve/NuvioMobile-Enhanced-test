package com.nuvio.app.features.library

import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.shouldDrawNuvioInputFieldOutline
import com.nuvio.app.core.ui.glass.isLiquidGlassBackdropReady
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassTextContrastScope
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.core.ui.glass.liquidGlassShape
import com.nuvio.app.core.ui.glass.liquidGlassIconTint
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioNativeLiquidGlassSearchField
import com.nuvio.app.core.ui.isNativeLiquidGlassControlsAvailable
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.cloud.cloudLibraryHasActiveFilters
import com.nuvio.app.features.cloud.clearCloudLibraryFilters
import com.nuvio.app.features.cloud.effectiveCloudLibraryProviderId
import com.nuvio.app.features.cloud.findCloudLibraryItemByKey
import com.nuvio.app.features.cloud.projectCloudLibraryItems
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Only the Saved title header needs an opaque backing beneath its fading scrim. */

internal fun LazyListScope.cloudLibraryContent(
    uiState: CloudLibraryUiState,
    artworkBackgroundActive: Boolean,
    cloudFiltersGlassEnabled: Boolean,
    cloudSearchGlassEnabled: Boolean,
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
    posterMode: Boolean = false,
    gridColumns: Int = 2,
    onToggleViewMode: (() -> Unit)? = null,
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
                )
            } else {
                stickyHeader(key = "cloud-library-search", contentType = "cloud_search_toolbar") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(libraryCloudToolbarBackgroundColor(artworkBackgroundActive)),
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
                            posterMode = posterMode,
                            onToggleViewMode = onToggleViewMode,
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
                    item(key = "cloud-error-${providerState.providerId}", contentType = "cloud_error") {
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
                    item(key = "cloud-library-results-count", contentType = "cloud_results_header") {
                        CloudLibraryResultsHeader(resultCount = filteredItems.size)
                    }
                }

                if (uiState.isRefreshing && filteredItems.isEmpty()) {
                    cloudLibrarySkeletonItems()
                } else if (filteredItems.isEmpty() && failedProviderStates.isEmpty()) {
                    item(key = "cloud-library-empty-state", contentType = "library_empty_state") {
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
                } else if (posterMode) {
                    cloudOwnedPosterGrid(filteredItems, gridColumns, onItemSelected)
                } else {
                    items(
                        items = filteredItems,
                        key = { item -> item.stableKey },
                        contentType = { "cloud_library_row" },
                    ) { item ->
                        CloudLibraryRow(
                            item = item,
                            onClick = { onItemSelected(item) },
                        )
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
    item(key = "cloud-library-connect-torbox-api-key", contentType = "cloud_connect_button") {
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
    item(key = "cloud-library-skeleton-toolbar", contentType = "cloud_skeleton_toolbar") {
        CloudLibrarySkeletonToolbar(
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    items(
        count = 3,
        key = { "cloud-library-skeleton-row:$it" },
        contentType = { "cloud_skeleton_row" },
    ) {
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
    posterMode: Boolean = false,
    onToggleViewMode: (() -> Unit)? = null,
) {
    val refreshLabel = stringResource(Res.string.cloud_library_refresh)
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
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("library_cloud_provider_filter_chip"),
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
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("library_cloud_type_filter_chip"),
                )
            }
            val refreshShape = liquidGlassShape(
                surface = LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                defaultShape = CircleShape,
                preview = previewGlass,
            )
            if (onToggleViewMode != null) {
                val modeLabel = stringResource(
                    if (posterMode) Res.string.cloud_library_view_list else Res.string.cloud_library_view_posters,
                )
                IconButton(
                    enabled = uiState.isEnabled,
                    onClick = {
                        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                        onToggleViewMode()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("cloud_library_view_mode_button")
                        .semantics { contentDescription = modeLabel }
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
                    Icon(
                        imageVector = if (posterMode) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = null,
                        tint = liquidGlassIconTint(
                            LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
            IconButton(
                enabled = uiState.isEnabled && !uiState.isRefreshing,
                onClick = {
                    onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_CLOUD_FILTERS)
                    onRefresh()
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("cloud_library_refresh_button")
                    .semantics { contentDescription = refreshLabel }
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
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = liquidGlassIconTint(
                            LiquidGlassSurface.LIBRARY_CLOUD_FILTERS,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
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
