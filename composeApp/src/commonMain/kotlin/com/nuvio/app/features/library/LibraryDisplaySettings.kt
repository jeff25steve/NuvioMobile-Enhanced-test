package com.nuvio.app.features.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class LibraryLayoutMode {
    HORIZONTAL,
    VERTICAL,
    LIST,
}

enum class LibrarySortOption {
    DEFAULT,
    ADDED_DESC,
    ADDED_ASC,
    RELEASED_DESC,
    RELEASED_ASC,
    TITLE_ASC,
    TITLE_DESC,
}

enum class LibraryWatchedFilter {
    ALL,
    WATCHED,
    UNWATCHED,
}

enum class LibraryListDensity {
    COMFORTABLE,
    COMPACT,
}

enum class LibraryGridDensity {
    READABLE,
    DENSE,
}

data class LibraryDisplaySettingsUiState(
    val layoutMode: LibraryLayoutMode = LibraryLayoutMode.HORIZONTAL,
    val sortOption: LibrarySortOption = LibrarySortOption.DEFAULT,
    val viewMode: LibraryViewMode = LibraryViewMode.Saved,
    val selectedSectionKey: String? = null,
    val selectedType: String? = null,
    val listDensity: LibraryListDensity = LibraryListDensity.COMFORTABLE,
    val gridDensity: LibraryGridDensity = LibraryGridDensity.READABLE,
)

/** Which collection the Library tab shows. */
enum class LibraryViewMode {
    Saved,
    Downloaded,
    Cloud,
    Servers;

    /** Saved and Downloaded both show titles in library sections, with the same layout and sorting. */
    val showsLibrarySections: Boolean
        get() = this == Saved || this == Downloaded
}

internal fun clearLibrarySavedFilterSettings(
    state: LibraryDisplaySettingsUiState,
): LibraryDisplaySettingsUiState = state.copy(
    selectedSectionKey = null,
    selectedType = null,
)

object LibraryDisplaySettingsRepository {
    private val _uiState = MutableStateFlow(LibraryDisplaySettingsUiState())
    val uiState: StateFlow<LibraryDisplaySettingsUiState> = _uiState.asStateFlow()

    private var hasLoaded = false

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        loadFromDisk()
    }

    fun clearLocalState() {
        hasLoaded = false
        _uiState.value = LibraryDisplaySettingsUiState()
    }

    fun setLayoutMode(layoutMode: LibraryLayoutMode) {
        ensureLoaded()
        if (_uiState.value.layoutMode == layoutMode) return
        _uiState.value = _uiState.value.copy(layoutMode = layoutMode)
        persist()
    }

    fun setSortOption(sortOption: LibrarySortOption) {
        ensureLoaded()
        if (_uiState.value.sortOption == sortOption) return
        _uiState.value = _uiState.value.copy(sortOption = sortOption)
        persist()
    }

    fun setViewMode(viewMode: LibraryViewMode) {
        ensureLoaded()
        if (_uiState.value.viewMode == viewMode) return
        _uiState.value = _uiState.value.copy(viewMode = viewMode)
        persist()
    }

    fun setSelectedSection(sectionKey: String) {
        ensureLoaded()
        val current = _uiState.value
        if (current.selectedSectionKey == sectionKey && current.selectedType == null) return
        _uiState.value = current.copy(selectedSectionKey = sectionKey, selectedType = null)
        persist()
    }

    fun setSelectedType(type: String?) {
        ensureLoaded()
        if (_uiState.value.selectedType == type) return
        _uiState.value = _uiState.value.copy(selectedType = type)
        persist()
    }

    fun setListDensity(density: LibraryListDensity) {
        ensureLoaded()
        if (_uiState.value.listDensity == density) return
        _uiState.value = _uiState.value.copy(listDensity = density)
        persist()
    }

    fun setGridDensity(density: LibraryGridDensity) {
        ensureLoaded()
        if (_uiState.value.gridDensity == density) return
        _uiState.value = _uiState.value.copy(gridDensity = density)
        persist()
    }

    fun clearFilters() {
        ensureLoaded()
        val cleared = clearLibrarySavedFilterSettings(_uiState.value)
        if (cleared == _uiState.value) return
        _uiState.value = cleared
        persist()
    }

    private fun loadFromDisk() {
        hasLoaded = true
        _uiState.value = decodeLibraryDisplaySettings(LibraryDisplaySettingsStorage.loadPayload())
    }

    private fun persist() {
        LibraryDisplaySettingsStorage.savePayload(encodeLibraryDisplaySettings(_uiState.value))
    }
}

internal data class LibraryVerticalEntry(
    val item: LibraryItem,
    val section: LibrarySection,
)

internal data class LibraryFilterOption(
    val key: String,
    val count: Int,
)

internal data class LibraryVerticalProjection(
    val availableSections: List<LibrarySection>,
    val selectedSectionKey: String?,
    val availableTypes: List<String>,
    val selectedType: String?,
    val entries: List<LibraryVerticalEntry>,
    val typeCounts: Map<String, Int> = emptyMap(),
    val allTypesCount: Int = 0,
    val availableGenres: List<LibraryFilterOption> = emptyList(),
    val selectedGenre: String? = null,
    val availableYears: List<LibraryFilterOption> = emptyList(),
    val selectedYear: String? = null,
) {
    fun rowCount(columns: Int): Int {
        if (columns <= 0 || entries.isEmpty()) return 0
        return (entries.size + columns - 1) / columns
    }

    fun rowAt(index: Int, columns: Int): List<LibraryVerticalEntry> {
        if (columns <= 0 || index < 0 || index >= rowCount(columns)) return emptyList()
        val start = index.toLong() * columns
        val end = minOf(start + columns, entries.size.toLong())
        return entries.subList(start.toInt(), end.toInt())
    }

    /** Returns the first visible entry for a grid row without creating a subList view. */
    fun firstEntryAtRow(index: Int, columns: Int): LibraryVerticalEntry? {
        if (columns <= 0 || index < 0) return null
        val firstIndex = index.toLong() * columns
        if (firstIndex >= entries.size.toLong()) return null
        return entries[firstIndex.toInt()]
    }
}

private val ReleaseSortOptions = setOf(LibrarySortOption.RELEASED_DESC, LibrarySortOption.RELEASED_ASC)

internal fun availableLibrarySortOptions(sourceMode: LibrarySourceMode): List<LibrarySortOption> =
    when {
        sourceMode == LibrarySourceMode.MDBLIST -> LibrarySortOption.entries
        sourceMode.isRemoteTrackingSource -> LibrarySortOption.entries.filterNot { it in ReleaseSortOptions }
        else -> LibrarySortOption.entries.filterNot { it == LibrarySortOption.DEFAULT || it in ReleaseSortOptions }
    }

// The sort option is shared by all sources, so one a source does not offer falls back to its default.
internal fun effectiveLibrarySortOption(
    selected: LibrarySortOption,
    sourceMode: LibrarySourceMode,
): LibrarySortOption =
    when {
        selected in availableLibrarySortOptions(sourceMode) -> selected
        sourceMode.isRemoteTrackingSource -> LibrarySortOption.DEFAULT
        else -> LibrarySortOption.ADDED_DESC
    }

internal fun sortLibraryItems(
    items: List<LibraryItem>,
    selected: LibrarySortOption,
    sourceMode: LibrarySourceMode,
    listKey: String? = null,
    providerOrder: Map<String, Int>? = null,
): List<LibraryItem> {
    val option = effectiveLibrarySortOption(selected, sourceMode)
    val usesProviderOrder = option == LibrarySortOption.ADDED_ASC ||
        option == LibrarySortOption.ADDED_DESC || option in ReleaseSortOptions
    if (providerOrder != null && usesProviderOrder) {
        return items.sortedByLibraryKey(naturalOrder()) { providerOrder[libraryDisplayItemKey(it)] ?: Int.MAX_VALUE }
    }
    return when (option) {
        LibrarySortOption.DEFAULT -> items.sortedWith(
            compareBy<LibraryItem> { it.listRanks[listKey] ?: it.traktRank ?: Int.MAX_VALUE }
                .thenByDescending { it.savedAtEpochMs }
                .thenBy { libraryTitleTieBreakKey(it) }
                .thenBy { it.id },
        )
        LibrarySortOption.ADDED_DESC -> items.sortedWith(
            compareByDescending<LibraryItem> { it.savedAtEpochMs }
                .thenBy { libraryTitleTieBreakKey(it) }
                .thenBy { it.id },
        )
        LibrarySortOption.ADDED_ASC -> items.sortedWith(
            compareBy<LibraryItem> { it.savedAtEpochMs }
                .thenBy { libraryTitleTieBreakKey(it) }
                .thenBy { it.id },
        )
        LibrarySortOption.RELEASED_DESC, LibrarySortOption.RELEASED_ASC -> {
            val order = if (option == LibrarySortOption.RELEASED_DESC) reverseOrder<Int>() else naturalOrder()
            items.sortedByLibraryKey(nullsLast(order), breakTiesByTitle = true, key = ::libraryReleaseYear)
        }
        LibrarySortOption.TITLE_ASC -> items.sortedByLibraryKey(naturalOrder(), key = ::libraryTitleSortKey)
        LibrarySortOption.TITLE_DESC -> items.sortedByLibraryKey(reverseOrder(), key = ::libraryTitleSortKey)
    }
}

// Parse release dates, normalize titles or look up provider ranks once per row.
// Keep keys local to this sort so duplicate IDs and different lists stay independent.
private inline fun <K> List<LibraryItem>.sortedByLibraryKey(
    order: Comparator<K>,
    breakTiesByTitle: Boolean = false,
    key: (LibraryItem) -> K,
): List<LibraryItem> {
    if (size < 2) return toList()
    val keyed = mapTo(ArrayList(size)) { item -> item to key(item) }
    val byKey = compareBy<Pair<LibraryItem, K>, K>(order) { it.second }
    val byKeyAndTitle = if (breakTiesByTitle) byKey.thenBy { libraryTitleTieBreakKey(it.first) } else byKey
    keyed.sortWith(byKeyAndTitle.thenBy { it.first.id })
    return keyed.map { it.first }
}

internal fun sortLibrarySections(
    sections: List<LibrarySection>,
    selected: LibrarySortOption,
    sourceMode: LibrarySourceMode,
    providerOrders: Map<String, Map<String, Int>> = emptyMap(),
): List<LibrarySection> =
    sections.map { section ->
        section.copy(items = sortLibraryItems(section.items, selected, sourceMode, section.type, providerOrders[section.type]))
    }

internal fun filterLibrarySectionsByQuery(
    sections: List<LibrarySection>,
    query: String,
): List<LibrarySection> {
    val normalizedQuery = query.trim()
    if (normalizedQuery.isEmpty()) return sections
    return sections.mapNotNull { section ->
        val matchingItems = section.items.filter { item ->
            item.name.contains(normalizedQuery, ignoreCase = true)
        }
        matchingItems.takeIf { it.isNotEmpty() }?.let { items -> section.copy(items = items) }
    }
}

internal fun buildLibraryVerticalProjection(
    sections: List<LibrarySection>,
    sourceMode: LibrarySourceMode,
    selectedSectionKey: String?,
    selectedType: String?,
    sortOption: LibrarySortOption,
    providerOrders: Map<String, Map<String, Int>> = emptyMap(),
    selectedGenre: String? = null,
    selectedYear: String? = null,
    watchedFilter: LibraryWatchedFilter = LibraryWatchedFilter.ALL,
    isWatched: (LibraryItem) -> Boolean = { false },
    searchQuery: String = "",
): LibraryVerticalProjection =
    LibraryFacetCorpus(sections, sourceMode, selectedSectionKey).project(
        selectedType, sortOption, providerOrders, selectedGenre, selectedYear,
        watchedFilter, isWatched, searchQuery,
    )

private const val MaxRetainedLibraryFacetRows = 20_000

/**
 * One composition-local source stamp. A source change drops the entire corpus;
 * oversized sections still use the same fused ephemeral projection, never a
 * persistent unbounded index. A disabled layout retains no corpus.
 */
internal class LibraryFacetCorpusSlot(
    private val maxRetainedRows: Int = MaxRetainedLibraryFacetRows,
) {
    private var source: List<LibrarySection>? = null
    private var mode: LibrarySourceMode? = null
    private var sectionKey: String? = null
    private var corpus: LibraryFacetCorpus? = null
    var stamp: Any = Any()
        private set

    fun forSource(
        sections: List<LibrarySection>,
        sourceMode: LibrarySourceMode,
        selectedSectionKey: String?,
        enabled: Boolean,
    ): LibraryFacetCorpus? {
        if (!enabled) {
            if (source != null) stamp = Any()
            source = null
            mode = null
            sectionKey = null
            corpus = null
            return null
        }
        if (source !== sections || mode != sourceMode || sectionKey != selectedSectionKey) {
            stamp = Any()
            source = sections
            mode = sourceMode
            sectionKey = selectedSectionKey
            val selected = selectedLibrarySection(sections, sourceMode, selectedSectionKey)
            // Local projections retain the synthetic All rows even when a
            // particular section is selected, so bound the full local corpus.
            val rowCount = if (sourceMode.isRemoteTrackingSource && selected != null) {
                selected.items.size.toLong()
            } else {
                sections.sumOf { it.items.size.toLong() }
            }
            corpus = if (rowCount <= maxRetainedRows) {
                LibraryFacetCorpus(sections, sourceMode, selectedSectionKey)
            } else null
        }
        return corpus
    }
}

private fun selectedLibrarySection(
    sections: List<LibrarySection>,
    sourceMode: LibrarySourceMode,
    selectedSectionKey: String?,
): LibrarySection? =
    if (sourceMode.isRemoteTrackingSource) {
        sections.firstOrNull { it.type == selectedSectionKey } ?: sections.firstOrNull()
    } else {
        sections.firstOrNull { it.type == selectedSectionKey }
    }

private class LibraryFacetRow(
    val entry: LibraryVerticalEntry,
    val type: String,
) {
    private var yearComputed = false
    private var year: String? = null

    fun releaseYear(): String? {
        if (!yearComputed) {
            year = libraryReleaseYear(entry.item)?.toString()
            yearComputed = true
        }
        return year
    }
}

private class LibraryGenreFacetCount(
    val label: String,
    var lastEntryIndex: Int,
    var count: Int = 1,
)

/**
 * The exact first-row projection is independent of genre/year/type/sort/search.
 * Reuse it for the same immutable section snapshot, and parse each release year
 * only when a facet naturally needs that row. No provider or watched state is cached.
 */
internal class LibraryFacetCorpus(
    sections: List<LibrarySection>,
    private val sourceMode: LibrarySourceMode,
    selectedSectionKey: String?,
) {
    private val availableSections = if (sourceMode.isRemoteTrackingSource) {
        sections
    } else {
        listOf(LibrarySection(LOCAL_LIBRARY_ALL_KEY, "All", sections.flatMap(LibrarySection::items))) + sections
    }
    private val selectedSection = selectedLibrarySection(sections, sourceMode, selectedSectionKey)
    private val rows = LinkedHashMap<String, LibraryFacetRow>()

    init {
        val selected = selectedSection
        fun addSection(section: LibrarySection) {
            for (item in section.items) {
                val normalizedType = item.type.normalizedLibraryType()
                val key = "$normalizedType:${item.id.trim()}"
                if (key !in rows) {
                    rows[key] = LibraryFacetRow(
                        LibraryVerticalEntry(item, section),
                        item.mediaCategory?.normalizedLibraryType() ?: normalizedType,
                    )
                }
            }
        }
        if (selected != null) addSection(selected) else sections.forEach(::addSection)
    }

    private val availableTypes = rows.values
        .map { it.type }
        .filter { it.isNotBlank() }
        .distinct()
        .sortedWith(compareBy<String> { type -> LibraryTypeOrder.indexOf(type).takeIf { it >= 0 } ?: LibraryTypeOrder.size }.thenBy { it })

    fun project(
        selectedType: String?,
        sortOption: LibrarySortOption,
        providerOrders: Map<String, Map<String, Int>> = emptyMap(),
        selectedGenre: String? = null,
        selectedYear: String? = null,
        watchedFilter: LibraryWatchedFilter = LibraryWatchedFilter.ALL,
        isWatched: (LibraryItem) -> Boolean = { false },
        searchQuery: String = "",
    ): LibraryVerticalProjection {
        val effectiveType = selectedType?.normalizedLibraryType()?.takeIf { it in availableTypes }
        fun matchesType(row: LibraryFacetRow): Boolean = effectiveType == null || row.type == effectiveType
        val effectiveGenre = selectedGenre?.takeIf { genre ->
            rows.values.any { row -> matchesType(row) && row.entry.item.hasLibraryGenre(genre) }
        }
        val effectiveYear = selectedYear?.takeIf { year ->
            rows.values.any { row -> matchesType(row) && row.releaseYear() == year }
        }
        val genreCounts = LinkedHashMap<String, LibraryGenreFacetCount>()
        val yearCounts = linkedMapOf<String, Int>()
        val typeCounts = linkedMapOf<String, Int>()
        var allTypesCount = 0
        val filteredItems = ArrayList<LibraryItem>()
        val normalizedSearchQuery = searchQuery.trim()

        rows.values.forEachIndexed { index, row ->
            val item = row.entry.item
            val typeMatches = matchesType(row)
            val genreMatches = effectiveGenre == null || item.hasLibraryGenre(effectiveGenre)
            // Rows matching neither cannot contribute to any of the three facets.
            if (!typeMatches && !genreMatches) return@forEachIndexed
            val yearMatches = effectiveYear == null || row.releaseYear() == effectiveYear
            if (typeMatches && yearMatches) {
                for (rawGenre in item.genres) {
                    val label = rawGenre.trim()
                    if (label.isBlank()) continue
                    // Preserve the original case-insensitive, first-label, once-per-title count.
                    val key = buildString(label.length) {
                        for (character in label) append(character.uppercaseChar().lowercaseChar())
                    }
                    val existing = genreCounts[key]
                    if (existing == null) genreCounts[key] = LibraryGenreFacetCount(label, index)
                    else if (existing.lastEntryIndex != index) {
                        existing.lastEntryIndex = index
                        existing.count++
                    }
                }
            }
            if (typeMatches && genreMatches) {
                row.releaseYear()?.let { year -> yearCounts[year] = (yearCounts[year] ?: 0) + 1 }
            }
            if (genreMatches && yearMatches) {
                typeCounts[row.type] = (typeCounts[row.type] ?: 0) + 1
                allTypesCount++
            }
            if (typeMatches && genreMatches && yearMatches &&
                (normalizedSearchQuery.isEmpty() || item.name.contains(normalizedSearchQuery, ignoreCase = true)) &&
                when (watchedFilter) {
                    LibraryWatchedFilter.ALL -> true
                    LibraryWatchedFilter.WATCHED -> isWatched(item)
                    LibraryWatchedFilter.UNWATCHED -> !isWatched(item)
                }
            ) filteredItems += item
        }
        val genreOptions = genreCounts.values.sortedBy { it.label.lowercase() }
            .map { LibraryFilterOption(key = it.label, count = it.count) }
        val displayedGenre = effectiveGenre?.let { selected ->
            genreOptions.firstOrNull { it.key.equals(selected, ignoreCase = true) }?.key ?: selected
        }
        val yearOptions = yearCounts.entries.sortedByDescending { it.key }
            .map { (year, count) -> LibraryFilterOption(key = year, count = count) }
        val sortedEntries = sortLibraryItems(
            items = filteredItems,
            selected = sortOption,
            sourceMode = sourceMode,
            listKey = selectedSection?.type,
            providerOrder = providerOrders[selectedSection?.type],
        ).mapNotNull { item -> rows[libraryDisplayItemKey(item)]?.entry }

        return LibraryVerticalProjection(
            availableSections = availableSections,
            selectedSectionKey = selectedSection?.type ?: LOCAL_LIBRARY_ALL_KEY.takeUnless { sourceMode.isRemoteTrackingSource },
            availableTypes = availableTypes,
            selectedType = effectiveType,
            entries = sortedEntries,
            typeCounts = typeCounts,
            allTypesCount = allTypesCount,
            availableGenres = genreOptions,
            selectedGenre = displayedGenre,
            availableYears = yearOptions,
            selectedYear = effectiveYear,
        )
    }
}

/**
 * A composition-local memo. A complete projection is useful for every later search,
 * but only build it when the unfiltered view naturally needs it. A first selective
 * query keeps the original filter-before-sort path instead of sorting extra titles.
 * The owner recreates this memo when sections, facets or sort inputs change.
 */
internal class LibraryVerticalProjectionReuse(
    private val build: (String, LibraryWatchedFilter, (LibraryItem) -> Boolean) -> LibraryVerticalProjection,
) {
    private var fullProjection: LibraryVerticalProjection? = null

    fun project(
        searchQuery: String,
        watchedFilter: LibraryWatchedFilter,
        isWatched: (LibraryItem) -> Boolean,
    ): LibraryVerticalProjection {
        fullProjection?.let { return it.filterVisibleEntries(searchQuery, watchedFilter, isWatched) }
        return build(searchQuery, watchedFilter, isWatched).also { result ->
            if (searchQuery.isBlank() && watchedFilter == LibraryWatchedFilter.ALL) fullProjection = result
        }
    }
}

/**
 * Search and watched state only restrict visible entries, not section or facet counts.
 * Restrict the already sorted projection to preserve the same ordering and first-row
 * identity without rescanning sections, rebuilding facets or sorting on each keypress.
 */
internal fun LibraryVerticalProjection.filterVisibleEntries(
    searchQuery: String,
    watchedFilter: LibraryWatchedFilter,
    isWatched: (LibraryItem) -> Boolean,
): LibraryVerticalProjection {
    val query = searchQuery.trim()
    if (query.isEmpty() && watchedFilter == LibraryWatchedFilter.ALL) return this
    return copy(entries = entries.filter { entry ->
        (query.isEmpty() || entry.item.name.contains(query, ignoreCase = true)) &&
            when (watchedFilter) {
                LibraryWatchedFilter.ALL -> true
                LibraryWatchedFilter.WATCHED -> isWatched(entry.item)
                LibraryWatchedFilter.UNWATCHED -> !isWatched(entry.item)
            }
    })
}

private val LibraryTypeOrder = listOf("movie", "series", "tv", "show", "anime")

private fun LibraryItem.hasLibraryGenre(genre: String): Boolean =
    genres.any { it.trim().equals(genre, ignoreCase = true) }

internal fun encodeLibraryDisplaySettings(state: LibraryDisplaySettingsUiState): String =
    LibraryDisplaySettingsJson.encodeToString(
        StoredLibraryDisplaySettings(
            layoutMode = state.layoutMode.name,
            sortOption = state.sortOption.name,
            viewMode = state.viewMode.name,
            selectedSectionKey = state.selectedSectionKey,
            selectedType = state.selectedType,
            listDensity = state.listDensity.name,
            gridDensity = state.gridDensity.name,
        ),
    )

internal fun decodeLibraryDisplaySettings(payload: String?): LibraryDisplaySettingsUiState {
    val stored = payload
        ?.takeIf { it.isNotBlank() }
        ?.let { value ->
            runCatching {
                LibraryDisplaySettingsJson.decodeFromString<StoredLibraryDisplaySettings>(value)
            }.getOrNull()
        }
    return LibraryDisplaySettingsUiState(
        layoutMode = stored?.layoutMode
            ?.let { value -> LibraryLayoutMode.entries.firstOrNull { it.name == value } }
            ?: LibraryLayoutMode.HORIZONTAL,
        sortOption = stored?.sortOption
            ?.let { value -> LibrarySortOption.entries.firstOrNull { it.name == value } }
            ?: LibrarySortOption.DEFAULT,
        viewMode = stored?.viewMode
            ?.let { value -> LibraryViewMode.entries.firstOrNull { it.name == value } }
            ?: LibraryViewMode.Saved,
        selectedSectionKey = stored?.selectedSectionKey,
        selectedType = stored?.selectedType,
        listDensity = stored?.listDensity
            ?.let { value -> LibraryListDensity.entries.firstOrNull { it.name == value } }
            ?: LibraryListDensity.COMFORTABLE,
        gridDensity = stored?.gridDensity
            ?.let { value -> LibraryGridDensity.entries.firstOrNull { it.name == value } }
            ?: LibraryGridDensity.READABLE,
    )
}

private val LibraryDisplaySettingsJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val LeadingLibraryTitleArticle = Regex("^(the|an|a)\\s+", RegexOption.IGNORE_CASE)

internal fun libraryTitleSortKey(item: LibraryItem): String =
    libraryTitleTieBreakKey(item)
        .trim()
        .replace(LeadingLibraryTitleArticle, "")

private val LibraryReleaseYear = Regex("""\d{4}""")

private fun libraryReleaseYear(item: LibraryItem): Int? =
    item.releaseInfo?.let { LibraryReleaseYear.find(it)?.value?.toIntOrNull() }

private fun libraryTitleTieBreakKey(item: LibraryItem): String =
    item.name
        .ifBlank { item.id }
        .lowercase()

internal fun libraryDisplayItemKey(item: LibraryItem): String =
    "${item.type.normalizedLibraryType()}:${item.id.trim()}"

private fun String.normalizedLibraryType(): String = trim().lowercase()

internal val LibrarySourceMode.isRemoteTrackingSource: Boolean
    get() = this != LibrarySourceMode.LOCAL

@Serializable
private data class StoredLibraryDisplaySettings(
    @SerialName("layout_mode") val layoutMode: String = LibraryLayoutMode.HORIZONTAL.name,
    @SerialName("sort_option") val sortOption: String = LibrarySortOption.DEFAULT.name,
    @SerialName("view_mode") val viewMode: String? = null,
    @SerialName("selected_section_key") val selectedSectionKey: String? = null,
    @SerialName("selected_type") val selectedType: String? = null,
    @SerialName("list_density") val listDensity: String? = null,
    @SerialName("grid_density") val gridDensity: String? = null,
)
