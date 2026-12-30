package com.nuvio.app.features.library

import nuvio.composeapp.generated.resources.library_filter_collapsed

import nuvio.composeapp.generated.resources.action_cancel

import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.LiquidGlassSurfaceRecipe
import com.nuvio.app.core.ui.glass.liquidGlassForSurface
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.PosterGridRow
import com.nuvio.app.features.home.components.PosterGridSkeletonRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_density_list
import nuvio.composeapp.generated.resources.library_density_grid
import nuvio.composeapp.generated.resources.library_density_comfortable
import nuvio.composeapp.generated.resources.library_density_compact
import nuvio.composeapp.generated.resources.library_density_readable
import nuvio.composeapp.generated.resources.library_density_dense
import nuvio.composeapp.generated.resources.library_layout_display
import nuvio.composeapp.generated.resources.library_layout_show_horizontal
import nuvio.composeapp.generated.resources.library_layout_show_vertical
import nuvio.composeapp.generated.resources.library_layout_show_list
import nuvio.composeapp.generated.resources.library_filter_all_types
import nuvio.composeapp.generated.resources.library_filter_genre
import nuvio.composeapp.generated.resources.library_filter_list
import nuvio.composeapp.generated.resources.library_filter_more_active
import nuvio.composeapp.generated.resources.library_filter_open
import nuvio.composeapp.generated.resources.library_filter_title
import nuvio.composeapp.generated.resources.action_apply
import nuvio.composeapp.generated.resources.library_filter_sort
import nuvio.composeapp.generated.resources.library_filter_type
import nuvio.composeapp.generated.resources.library_filter_watched
import nuvio.composeapp.generated.resources.library_filter_year
import nuvio.composeapp.generated.resources.library_search_saved
import nuvio.composeapp.generated.resources.library_search_saved_clear
import nuvio.composeapp.generated.resources.library_saved_clear_filters
import nuvio.composeapp.generated.resources.library_type_all
import nuvio.composeapp.generated.resources.library_watched_filter_all
import nuvio.composeapp.generated.resources.library_watched_filter_unwatched
import nuvio.composeapp.generated.resources.library_watched_filter_watched
import nuvio.composeapp.generated.resources.library_sort_added_asc
import nuvio.composeapp.generated.resources.library_sort_added_desc
import nuvio.composeapp.generated.resources.library_sort_title_asc
import nuvio.composeapp.generated.resources.library_sort_title_desc
import nuvio.composeapp.generated.resources.library_sort_rating_desc
import nuvio.composeapp.generated.resources.library_sort_provider_order
import nuvio.composeapp.generated.resources.library_sort_released_asc
import nuvio.composeapp.generated.resources.library_sort_released_desc
import org.jetbrains.compose.resources.stringResource

internal val LIBRARY_POSTER_GRID_MAX_CONTENT_WIDTH = 1440.dp

private fun Modifier.libraryFilterControl(testTag: String): Modifier =
    heightIn(min = 48.dp).testTag(testTag)

internal fun libraryHasActiveSavedFilters(
    selectedSectionKey: String?,
    selectedType: String?,
    selectedGenre: String?,
    selectedYear: String?,
    watchedFilter: LibraryWatchedFilter,
    searchQuery: String = "",
): Boolean =
    !selectedSectionKey.isNullOrBlank() ||
        !selectedType.isNullOrBlank() ||
        !selectedGenre.isNullOrBlank() ||
        !selectedYear.isNullOrBlank() ||
        watchedFilter != LibraryWatchedFilter.ALL ||
        searchQuery.isNotBlank()

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun LibrarySavedControls(
    layoutMode: LibraryLayoutMode,
    sourceMode: LibrarySourceMode,
    sortOption: LibrarySortOption,
    verticalProjection: LibraryVerticalProjection,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    searchExpanded: Boolean = true,
    watchedFilter: LibraryWatchedFilter = LibraryWatchedFilter.ALL,
    onSectionSelected: (String) -> Unit,
    onTypeSelected: (String?) -> Unit,
    onGenreSelected: (String?) -> Unit = {},
    onYearSelected: (String?) -> Unit = {},
    onWatchedFilterSelected: (LibraryWatchedFilter) -> Unit = {},
    onSortSelected: (LibrarySortOption) -> Unit,
    modifier: Modifier = Modifier,
    typeGlassSurface: LiquidGlassSurface? = null,
    sortGlassSurface: LiquidGlassSurface? = null,
    previewGlass: Boolean = false,
    selectedPreviewSurface: LiquidGlassSurface? = null,
    onPreviewSurfaceSelected: ((LiquidGlassSurface) -> Unit)? = null,
    showClearFilters: Boolean = false,
    onClearFilters: () -> Unit = {},
    searchGlassRecipe: LiquidGlassSurfaceRecipe? = null,
    searchGlassEnabled: Boolean = false,
) {
    val sortOptions = availableLibrarySortOptions(sourceMode)
    var showFilterSheet by remember { mutableStateOf(false) }
    var draftGenre by remember { mutableStateOf<String?>(null) }
    var draftYear by remember { mutableStateOf<String?>(null) }
    var draftWatchedFilter by remember { mutableStateOf(watchedFilter) }
    val activeAdvancedFilterCount =
        (if (!verticalProjection.selectedGenre.isNullOrBlank()) 1 else 0) +
            (if (!verticalProjection.selectedYear.isNullOrBlank()) 1 else 0) +
            (if (watchedFilter != LibraryWatchedFilter.ALL) 1 else 0)
    val allTypesLabel = stringResource(Res.string.library_filter_all_types)
    val allLabel = stringResource(Res.string.library_type_all)
    val filterOpenAccessibilityLabel = stringResource(Res.string.library_filter_open)
    val filterCollapsedAccessibilityLabel = stringResource(Res.string.library_filter_collapsed)
    val facetChips: @Composable (Boolean, Boolean, LibraryVerticalProjection, LibraryWatchedFilter, (String?) -> Unit, (String?) -> Unit, (LibraryWatchedFilter) -> Unit) -> Unit = { fillWidth, selectedOnly, projection, selectedWatchedFilter, genreSelected, yearSelected, watchedSelected ->
        val selectedGenre = projection.selectedGenre?.takeIf { it.isNotBlank() }
        val genreOptions = libraryFacetOptions(allLabel, projection.availableGenres).let { options ->
            if (selectedGenre != null && options.none { it.key == selectedGenre }) {
                options + NuvioDropdownOption(key = selectedGenre, label = selectedGenre)
            } else {
                options
            }
        }
        if (
            projection.availableGenres.isNotEmpty() || selectedGenre != null
        ) {
            if (!selectedOnly || selectedGenre != null) {
                val genreTitle = stringResource(Res.string.library_filter_genre)
                FacetSlot(fillWidth) {
                    NuvioDropdownChip(
                        title = genreTitle,
                        label = "$genreTitle: ${selectedGenre ?: allLabel}",
                        selectedKey = selectedGenre.orEmpty(),
                        options = genreOptions,
                        onSelected = { option -> genreSelected(option.key.ifBlank { null }) },
                        fillWidth = fillWidth,
                        modifier = Modifier.libraryFilterControl("library_saved_genre_filter_chip"),
                    )
                }
            }
        }

        val selectedYear = projection.selectedYear?.takeIf { it.isNotBlank() }
        val yearOptions = libraryFacetOptions(allLabel, projection.availableYears).let { options ->
            if (selectedYear != null && options.none { it.key == selectedYear }) {
                options + NuvioDropdownOption(key = selectedYear, label = selectedYear)
            } else {
                options
            }
        }
        if (
            projection.availableYears.isNotEmpty() || selectedYear != null
        ) {
            if (!selectedOnly || selectedYear != null) {
                val yearTitle = stringResource(Res.string.library_filter_year)
                FacetSlot(fillWidth) {
                    NuvioDropdownChip(
                        title = yearTitle,
                        label = "$yearTitle: ${selectedYear ?: allLabel}",
                        selectedKey = selectedYear.orEmpty(),
                        options = yearOptions,
                        onSelected = { option -> yearSelected(option.key.ifBlank { null }) },
                        fillWidth = fillWidth,
                        modifier = Modifier.libraryFilterControl("library_saved_year_filter_chip"),
                    )
                }
            }
        }

        if (!selectedOnly || selectedWatchedFilter != LibraryWatchedFilter.ALL) {
            val watchedTitle = stringResource(Res.string.library_filter_watched)
            FacetSlot(fillWidth) {
                NuvioDropdownChip(
                    title = watchedTitle,
                    label = "$watchedTitle: ${libraryWatchedFilterLabel(selectedWatchedFilter)}",
                    selectedKey = selectedWatchedFilter.name,
                    options = LibraryWatchedFilter.entries.map { filter ->
                        NuvioDropdownOption(key = filter.name, label = libraryWatchedFilterLabel(filter))
                    },
                    onSelected = { option ->
                        LibraryWatchedFilter.entries
                            .firstOrNull { it.name == option.key }
                            ?.let(watchedSelected)
                    },
                    fillWidth = fillWidth,
                    modifier = Modifier.libraryFilterControl("library_saved_watched_filter_chip"),
                )
            }
        }
    }

    val leadingChips: @Composable (Boolean) -> Unit = { fillWidth ->
        if (libraryLayoutUsesFacetedControls(layoutMode) && sourceMode.isRemoteTrackingSource) {
            val selectedSection = verticalProjection.availableSections
                .firstOrNull { section -> section.type == verticalProjection.selectedSectionKey }
            FacetSlot(fillWidth) {
                NuvioDropdownChip(
                    title = stringResource(Res.string.library_filter_list),
                    label = selectedSection?.let { section -> localizedLibrarySectionTitle(section.type, section.displayTitle) }.orEmpty(),
                    selectedKey = verticalProjection.selectedSectionKey,
                    options = verticalProjection.availableSections.map { section ->
                        NuvioDropdownOption(key = section.type, label = localizedLibrarySectionTitle(section.type, section.displayTitle))
                    },
                    enabled = verticalProjection.availableSections.size > 1,
                    onSelected = { option -> onSectionSelected(option.key) },
                    fillWidth = fillWidth,
                    modifier = Modifier.libraryFilterControl("library_saved_section_filter_chip"),
                )
            }
        }

        if (libraryLayoutUsesFacetedControls(layoutMode)) {
            val typeOptions = buildList {
                add(NuvioDropdownOption(key = "", label = "$allTypesLabel (${verticalProjection.allTypesCount})"))
                addAll(
                    verticalProjection.availableTypes.map { type ->
                        NuvioDropdownOption(
                            key = type,
                            label = "${localizedMediaTypeLabel(type)} (${verticalProjection.typeCounts[type] ?: 0})",
                        )
                    },
                )
            }
            FacetSlot(fillWidth) {
                NuvioDropdownChip(
                    title = stringResource(Res.string.library_filter_type),
                    label = verticalProjection.selectedType
                        ?.let(::localizedMediaTypeLabel)
                        ?: allTypesLabel,
                    selectedKey = verticalProjection.selectedType.orEmpty(),
                    options = typeOptions,
                    enabled = typeOptions.size > 1,
                    onSelected = { option -> onTypeSelected(option.key.ifBlank { null }) },
                    fillWidth = fillWidth,
                    glassSurface = typeGlassSurface,
                    previewGlass = previewGlass,
                    selectedPreviewSurface = selectedPreviewSurface,
                    onGlassSurfaceInteracted = { onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_SAVED_TYPE_FILTER) },
                    modifier = Modifier.libraryFilterControl("library_saved_type_filter_chip"),
                )
            }
        }

        FacetSlot(fillWidth) {
            NuvioDropdownChip(
                title = stringResource(Res.string.library_filter_sort),
                label = librarySortOptionLabel(sortOption),
                selectedKey = sortOption.name,
                options = sortOptions.map { option ->
                    NuvioDropdownOption(key = option.name, label = librarySortOptionLabel(option))
                },
                enabled = sortOptions.size > 1,
                onSelected = { option ->
                    LibrarySortOption.entries
                        .firstOrNull { it.name == option.key }
                        ?.let(onSortSelected)
                },
                fillWidth = fillWidth,
                glassSurface = sortGlassSurface,
                previewGlass = previewGlass,
                selectedPreviewSurface = selectedPreviewSurface,
                onGlassSurfaceInteracted = { onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER) },
                modifier = Modifier.libraryFilterControl("library_saved_sort_filter_chip"),
            )
        }

    }

    val hasFacetedControls = libraryLayoutUsesFacetedControls(layoutMode)
    val moreFiltersAction: @Composable () -> Unit = {
        if (hasFacetedControls) {
            TextButton(
                onClick = {
                    draftGenre = verticalProjection.selectedGenre
                    draftYear = verticalProjection.selectedYear
                    draftWatchedFilter = watchedFilter
                    showFilterSheet = true
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("library_saved_more_filters")
                    .semantics {
                        contentDescription = filterOpenAccessibilityLabel
                        stateDescription = filterCollapsedAccessibilityLabel
                    },
            ) {
                Text(
                    if (activeAdvancedFilterCount > 0) {
                        stringResource(Res.string.library_filter_more_active, activeAdvancedFilterCount)
                    } else {
                        stringResource(Res.string.library_filter_open)
                    },
                )
            }
        }
    }
    val clearFiltersAction: @Composable () -> Unit = {
        if (showClearFilters) {
            TextButton(
                onClick = onClearFilters,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("library_saved_clear_filters"),
            ) {
                Text(stringResource(Res.string.library_saved_clear_filters))
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        val scaledMinimumChipWidth = CompactFilterMinChipWidth * fontScale.coerceIn(1f, 1.6f)
        val scaledChipSpacing = FilterChipSpacing * fontScale.coerceIn(1f, 1.35f)
        val primaryControlCount =
            (if (sourceMode.isRemoteTrackingSource) 1 else 0) +
                2 +
                (if (hasFacetedControls) 1 else 0) +
                (if (showClearFilters) 1 else 0)
        val available = minOf(maxWidth, CompactFilterRowMaxWidth)
        val primaryControlsFit = hasFacetedControls &&
            scaledMinimumChipWidth * primaryControlCount +
                scaledChipSpacing * (primaryControlCount - 1) <= available

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (librarySavedSearchFieldVisible(searchExpanded, searchQuery)) {
                LibrarySavedSearchField(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    autoFocus = searchExpanded,
                    glassEnabled = searchGlassEnabled && searchGlassRecipe != null && sortGlassSurface != null,
                    modifier = if (searchGlassEnabled && searchGlassRecipe != null && sortGlassSurface != null) {
                        Modifier.liquidGlassForSurface(
                            surface = sortGlassSurface,
                            shape = RoundedCornerShape(16.dp),
                            tint = MaterialTheme.colorScheme.surface.copy(alpha = searchGlassRecipe.tintOpacity),
                            fallback = MaterialTheme.colorScheme.surface,
                            blurRadius = searchGlassRecipe.blurRadiusDp.dp,
                            refractionHeight = searchGlassRecipe.refractionHeightDp.dp,
                            refractionAmount = searchGlassRecipe.refractionAmountDp.dp,
                            preview = previewGlass,
                        )
                    } else {
                        Modifier
                    },
                    onGlassSurfaceInteracted = {
                        onPreviewSurfaceSelected?.invoke(LiquidGlassSurface.LIBRARY_SAVED_SORT_FILTER)
                    },
                )
            }
            if (primaryControlsFit) {
                LibraryFilterRow(
                    modifier = Modifier
                        .widthIn(max = CompactFilterRowMaxWidth)
                        .testTag("library_saved_primary_filter_row"),
                    shrinkToFit = true,
                ) {
                    leadingChips(true)
                    moreFiltersAction()
                    clearFiltersAction()
                }
            } else {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = CompactFilterRowMaxWidth)
                        .testTag("library_saved_primary_filter_flow"),
                    horizontalArrangement = Arrangement.spacedBy(FilterChipSpacing),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    leadingChips(false)
                    moreFiltersAction()
                    clearFiltersAction()
                }
            }

            if (
                libraryLayoutUsesFacetedControls(layoutMode) &&
                activeAdvancedFilterCount > 0
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = CompactFilterRowMaxWidth)
                        .testTag("library_saved_active_facets_flow"),
                    horizontalArrangement = Arrangement.spacedBy(FilterChipSpacing),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LibraryActiveFilterChips(
                        projection = verticalProjection,
                        watchedFilter = watchedFilter,
                        onGenreRemoved = { onGenreSelected(null) },
                        onYearRemoved = { onYearSelected(null) },
                        onWatchedRemoved = { onWatchedFilterSelected(LibraryWatchedFilter.ALL) },
                    )
                }
            }

            if (showFilterSheet) {
                val draftProjection = verticalProjection.copy(selectedGenre = draftGenre, selectedYear = draftYear)
                ModalBottomSheet(
                    onDismissRequest = { showFilterSheet = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(Res.string.library_filter_title), style = MaterialTheme.typography.titleLarge)
                        facetChips(
                            false,
                            false,
                            draftProjection,
                            draftWatchedFilter,
                            { draftGenre = it },
                            { draftYear = it },
                            { draftWatchedFilter = it },
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TextButton(onClick = { showFilterSheet = false }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(Res.string.action_cancel))
                            }
                            androidx.compose.material3.Button(
                                onClick = {
                                    onGenreSelected(draftGenre)
                                    onYearSelected(draftYear)
                                    onWatchedFilterSelected(draftWatchedFilter)
                                    showFilterSheet = false
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(Res.string.action_apply)) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryActiveFilterChips(
    projection: LibraryVerticalProjection,
    watchedFilter: LibraryWatchedFilter,
    onGenreRemoved: () -> Unit,
    onYearRemoved: () -> Unit,
    onWatchedRemoved: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().widthIn(max = CompactFilterRowMaxWidth),
        horizontalArrangement = Arrangement.spacedBy(FilterChipSpacing),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        projection.selectedGenre?.takeIf { it.isNotBlank() }?.let { genre ->
            FilterChip(
                selected = true,
                onClick = onGenreRemoved,
                label = { Text("${stringResource(Res.string.library_filter_genre)}: $genre") },
                trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
            )
        }
        projection.selectedYear?.takeIf { it.isNotBlank() }?.let { year ->
            FilterChip(
                selected = true,
                onClick = onYearRemoved,
                label = { Text("${stringResource(Res.string.library_filter_year)}: $year") },
                trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
            )
        }
        if (watchedFilter != LibraryWatchedFilter.ALL) {
            FilterChip(
                selected = true,
                onClick = onWatchedRemoved,
                label = { Text("${stringResource(Res.string.library_filter_watched)}: ${libraryWatchedFilterLabel(watchedFilter)}") },
                trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
            )
        }
    }
}

@Composable
internal fun LibrarySavedSearchToggle(
    isExpanded: Boolean,
    query: String,
    onExpandedChange: (Boolean) -> Unit,
    onCancelSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val searchActive = isExpanded || query.isNotBlank()
    val focusManager = LocalFocusManager.current
    val actionLabel = stringResource(
        if (searchActive) Res.string.action_cancel else Res.string.library_search_saved,
    )
    IconButton(
        onClick = {
            if (searchActive) {
                focusManager.clearFocus(force = true)
                onCancelSearch()
            } else {
                onExpandedChange(true)
            }
        },
        modifier = modifier
            .size(48.dp)
            .testTag("library_saved_search_toggle")
            .semantics {
                contentDescription = actionLabel
                selected = searchActive
            },
    ) {
        Icon(
            imageVector = if (searchActive) Icons.Rounded.Close else Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun LibrarySavedSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
    glassEnabled: Boolean = false,
    onGlassSurfaceInteracted: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autoFocus) {
        if (autoFocus) runCatching { focusRequester.requestFocus() }
    }
    val clearSearchLabel = stringResource(Res.string.library_search_saved_clear)
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onGlassSurfaceInteracted?.invoke() }
            .testTag("library_saved_search_field"),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text(stringResource(Res.string.library_search_saved)) },
        leadingIcon = {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.semantics {
                        contentDescription = clearSearchLabel
                    },
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null)
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
            focusedBorderColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.outline,
            unfocusedBorderColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.outlineVariant,
        ),
    )
}

private val CompactFilterRowMaxWidth = 960.dp
private val CompactFilterMinChipWidth = 112.dp
private val FilterChipSpacing = 8.dp

@Composable
private fun FacetSlot(fillWidth: Boolean, content: @Composable () -> Unit) {
    if (fillWidth) {
        Box(propagateMinConstraints = true) { content() }
    } else {
        content()
    }
}

internal fun resolveRowActiveDownloads(
    entries: List<LibraryVerticalEntry>,
    activeDownloadItemFor: ((LibraryItem) -> ActiveDownloadCard?)?,
): List<ActiveDownloadCard?>? = activeDownloadItemFor?.let { resolver ->
    entries.map { entry -> resolver(entry.item) }
}

internal fun LazyListScope.libraryVerticalContent(
    projection: LibraryVerticalProjection,
    columns: Int,
    releaseInfoFor: (LibraryItem) -> String,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    posterPattern: String,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)?,
    activeDownloadItemFor: ((LibraryItem) -> ActiveDownloadCard?)? = null,
    onActiveDownloadTogglePause: ((ActiveDownloadCard) -> Unit)? = null,
    onActiveDownloadRetry: ((ActiveDownloadCard) -> Unit)? = null,
) {
    items(
        count = projection.rowCount(columns),
        key = { rowIndex ->
            val firstEntry = requireNotNull(projection.firstEntryAtRow(rowIndex, columns))
            "library-vertical:${firstEntry.item.type}:${firstEntry.item.id}"
        },
        contentType = { "library_poster_row" },
    ) { rowIndex ->
        val rowEntries = projection.rowAt(rowIndex, columns)
        val activeDownloads = resolveRowActiveDownloads(rowEntries, activeDownloadItemFor)
        val previews = remember(rowEntries, posterPattern, releaseInfoFor) {
            rowEntries.map { it.item.toPosterPreview(releaseInfoFor, posterPattern) }
        }
        Box(
            modifier = libraryContentTransitionModifier().fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            PosterGridRow(
                items = previews,
                columns = columns,
                modifier = Modifier.widthIn(max = LIBRARY_POSTER_GRID_MAX_CONTENT_WIDTH)
                    .fillMaxWidth().padding(horizontal = 16.dp),
                watchedKeys = watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                onPosterClick = onPosterClick?.let { callback ->
                    { preview -> rowEntries.findEntry(preview)?.item?.let(callback) }
                },
                onPosterLongClick = onPosterLongClick?.let { callback ->
                    { preview -> rowEntries.findEntry(preview)?.let { callback(it.item, it.section) } }
                },
                cellOverride = { index, cellModifier ->
                    activeDownloads?.getOrNull(index)?.let { download ->
                        @Composable {
                            ActiveDownloadPosterCard(
                                item = download,
                                posterPattern = posterPattern,
                                onClick = { onPosterClick?.invoke(rowEntries[index].item) },
                                onTogglePause = onActiveDownloadTogglePause?.let { cb -> { cb(download) } },
                                onRetry = onActiveDownloadRetry?.let { cb -> { cb(download) } },
                                modifier = cellModifier,
                                fillMaxWidth = true,
                            )
                        }
                    }
                },
            )
        }
    }
}

internal fun LazyListScope.libraryVerticalSkeletonItems(columns: Int) {
    items(count = 2, key = { "library-vertical-skeleton:$it" }, contentType = { "library_skeleton_row" }) {
        Box(
            modifier = libraryContentTransitionModifier().fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            PosterGridSkeletonRow(
                columns = columns,
                modifier = Modifier.widthIn(max = LIBRARY_POSTER_GRID_MAX_CONTENT_WIDTH)
                    .fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
    }
}

internal fun LazyItemScope.libraryContentTransitionModifier(): Modifier =
    Modifier.animateItem(
        fadeInSpec = tween(durationMillis = 160),
        placementSpec = tween(durationMillis = 180),
        fadeOutSpec = tween(durationMillis = 90),
    )

@Composable
private fun librarySortOptionLabel(option: LibrarySortOption): String =
    when (option) {
        LibrarySortOption.DEFAULT -> stringResource(Res.string.library_sort_provider_order)
        LibrarySortOption.ADDED_DESC -> stringResource(Res.string.library_sort_added_desc)
        LibrarySortOption.ADDED_ASC -> stringResource(Res.string.library_sort_added_asc)
        LibrarySortOption.RELEASED_DESC -> stringResource(Res.string.library_sort_released_desc)
        LibrarySortOption.RELEASED_ASC -> stringResource(Res.string.library_sort_released_asc)
        LibrarySortOption.TITLE_ASC -> stringResource(Res.string.library_sort_title_asc)
        LibrarySortOption.RATING_DESC -> stringResource(Res.string.library_sort_rating_desc)
        LibrarySortOption.TITLE_DESC -> stringResource(Res.string.library_sort_title_desc)
    }

private fun libraryFacetOptions(
    allLabel: String,
    options: List<LibraryFilterOption>,
): List<NuvioDropdownOption> =
    listOf(NuvioDropdownOption(key = "", label = allLabel)) +
        options.map { option -> NuvioDropdownOption(key = option.key, label = "${option.key} (${option.count})") }

@Composable
private fun LibraryFilterRow(
    modifier: Modifier = Modifier,
    shrinkToFit: Boolean = false,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val viewportWidth = constraints.maxWidth
        Layout(
            content = content,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) { measurables, _ ->
            val count = measurables.size
            val spacing = 8.dp.roundToPx()
            val totalSpacing = spacing * (count - 1).coerceAtLeast(0)
            val naturalWidths = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
            val naturalTotal = naturalWidths.sum() + totalSpacing
            val equalShare = if (count > 0) (viewportWidth - totalSpacing) / count else 0
            val minChip = CompactFilterMinChipWidth.roundToPx()
            val available = viewportWidth - totalSpacing
            val widths = when {
                count == 0 -> emptyList()
                naturalWidths.all { it <= equalShare } -> List(count) { index ->
                    if (index == count - 1) viewportWidth - totalSpacing - equalShare * (count - 1) else equalShare
                }
                naturalTotal <= viewportWidth -> {
                    val extra = (viewportWidth - naturalTotal) / count
                    naturalWidths.mapIndexed { index, width ->
                        width + extra + if (index == count - 1) (viewportWidth - naturalTotal) - extra * count else 0
                    }
                }
                shrinkToFit && minChip * count <= available -> {
                    val shrunk = naturalWidths.map { width ->
                        (width.toLong() * available / (naturalTotal - totalSpacing)).toInt().coerceAtLeast(minChip)
                    }
                    val overflow = shrunk.sum() - available
                    if (overflow <= 0) {
                        shrunk.mapIndexed { index, width -> if (index == count - 1) width - overflow else width }
                    } else {
                        val shrinkable = shrunk.sumOf { (it - minChip).coerceAtLeast(0) }.coerceAtLeast(1)
                        val adjusted = shrunk.map { width ->
                            width - ((width - minChip).coerceAtLeast(0).toLong() * overflow / shrinkable).toInt()
                        }
                        adjusted.mapIndexed { index, width ->
                            if (index == count - 1) width + (available - adjusted.sum()) else width
                        }
                    }
                }
                else -> naturalWidths
            }
            val placeables = measurables.mapIndexed { index, measurable ->
                measurable.measure(Constraints.fixedWidth(widths[index]))
            }
            val height = placeables.maxOfOrNull { it.height } ?: 0
            val width = placeables.sumOf { it.width } + totalSpacing
            layout(width, height) {
                var x = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(x, (height - placeable.height) / 2)
                    x += placeable.width + spacing
                }
            }
        }
    }
}

@Composable
private fun libraryWatchedFilterLabel(filter: LibraryWatchedFilter): String =
    when (filter) {
        LibraryWatchedFilter.ALL -> stringResource(Res.string.library_watched_filter_all)
        LibraryWatchedFilter.WATCHED -> stringResource(Res.string.library_watched_filter_watched)
        LibraryWatchedFilter.UNWATCHED -> stringResource(Res.string.library_watched_filter_unwatched)
    }

private fun List<LibraryVerticalEntry>.findEntry(preview: MetaPreview): LibraryVerticalEntry? =
    firstOrNull { entry -> entry.item.id == preview.id && entry.item.type == preview.type }

/** The poster preview for [this] item, with its release info and the user's custom poster pattern. */
internal fun LibraryItem.toPosterPreview(
    releaseInfoFor: (LibraryItem) -> String,
    posterPattern: String,
): MetaPreview = toMetaPreview()
    .copy(releaseInfo = releaseInfoFor(this))
    .let { if (posterPattern.isNotBlank()) it.withCustomPosterUrl(posterPattern) else it }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryDensityControls(
    layoutMode: LibraryLayoutMode,
    listDensity: LibraryListDensity,
    onListDensitySelected: (LibraryListDensity) -> Unit,
    gridDensity: LibraryGridDensity,
    onGridDensitySelected: (LibraryGridDensity) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (layoutMode != LibraryLayoutMode.LIST && layoutMode != LibraryLayoutMode.VERTICAL) return
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = CompactFilterRowMaxWidth)
            .testTag("library_saved_density_controls"),
        horizontalArrangement = Arrangement.spacedBy(FilterChipSpacing),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (layoutMode == LibraryLayoutMode.LIST) {
            val densityTitle = stringResource(Res.string.library_density_list)
            val comfortableLabel = stringResource(Res.string.library_density_comfortable)
            val compactLabel = stringResource(Res.string.library_density_compact)
            NuvioDropdownChip(
                title = densityTitle,
                label = "$densityTitle: ${if (listDensity == LibraryListDensity.COMPACT) compactLabel else comfortableLabel}",
                selectedKey = listDensity.name,
                options = listOf(
                    NuvioDropdownOption(LibraryListDensity.COMFORTABLE.name, comfortableLabel),
                    NuvioDropdownOption(LibraryListDensity.COMPACT.name, compactLabel),
                ),
                onSelected = { option ->
                    LibraryListDensity.entries.firstOrNull { it.name == option.key }?.let(onListDensitySelected)
                },
                modifier = Modifier.libraryFilterControl("library_saved_list_density_chip"),
            )
        } else {
            val densityTitle = stringResource(Res.string.library_density_grid)
            val readableLabel = stringResource(Res.string.library_density_readable)
            val denseLabel = stringResource(Res.string.library_density_dense)
            NuvioDropdownChip(
                title = densityTitle,
                label = "$densityTitle: ${if (gridDensity == LibraryGridDensity.DENSE) denseLabel else readableLabel}",
                selectedKey = gridDensity.name,
                options = listOf(
                    NuvioDropdownOption(LibraryGridDensity.READABLE.name, readableLabel),
                    NuvioDropdownOption(LibraryGridDensity.DENSE.name, denseLabel),
                ),
                onSelected = { option ->
                    LibraryGridDensity.entries.firstOrNull { it.name == option.key }?.let(onGridDensitySelected)
                },
                modifier = Modifier.libraryFilterControl("library_saved_grid_density_chip"),
            )
        }
    }
}


@Composable
private fun LibraryDisplayLayoutOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.62f)
                } else {
                    Color.Transparent
                },
                shape = shape,
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .testTag(testTag)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
        RadioButton(
            selected = selected,
            onClick = null,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryDisplayOptionsSheet(
    layoutMode: LibraryLayoutMode,
    onLayoutModeSelected: (LibraryLayoutMode) -> Unit,
    listDensity: LibraryListDensity,
    onListDensitySelected: (LibraryListDensity) -> Unit,
    gridDensity: LibraryGridDensity,
    onGridDensitySelected: (LibraryGridDensity) -> Unit,
    onDismiss: () -> Unit,
) {
    val layoutTitle = stringResource(Res.string.library_layout_display)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = layoutTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            listOf(
                LibraryLayoutMode.HORIZONTAL to stringResource(Res.string.library_layout_show_horizontal),
                LibraryLayoutMode.VERTICAL to stringResource(Res.string.library_layout_show_vertical),
                LibraryLayoutMode.LIST to stringResource(Res.string.library_layout_show_list),
            ).forEach { (option, label) ->
                LibraryDisplayLayoutOption(
                    label = label,
                    selected = layoutMode == option,
                    onClick = { onLayoutModeSelected(option) },
                    testTag = "library_display_layout_${option.name.lowercase()}",
                )
            }
            LibraryDensityControls(
                layoutMode = layoutMode,
                listDensity = listDensity,
                onListDensitySelected = onListDensitySelected,
                gridDensity = gridDensity,
                onGridDensitySelected = onGridDensitySelected,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
