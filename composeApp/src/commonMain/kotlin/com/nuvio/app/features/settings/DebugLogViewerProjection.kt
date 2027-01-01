package com.nuvio.app.features.settings

import com.nuvio.app.core.logging.InAppLogEntry

internal const val DEBUG_LOG_ALL_FILTER_VALUE = "__all__"
private const val DEBUG_LOG_VIEWER_LIMIT = 500

internal data class DebugLogViewerWindow(
    val categoryOptions: List<String>,
    val filteredCount: Int,
    val entries: List<InAppLogEntry>,
)

/** A screen-local, output-sensitive projection. Never retain this beyond its active viewer. */
internal class DebugLogViewerMemo {
    private var retainedSource: List<InAppLogEntry>? = null
    private var category: String? = null
    private var level: String? = null
    private var window: DebugLogViewerWindow? = null
    private var textEntries: List<InAppLogEntry> = emptyList()
    private var text = ""

    fun project(
        entries: List<InAppLogEntry>,
        selectedCategory: String,
        selectedLevel: String,
    ): DebugLogViewerWindow {
        val previous = window
        if (previous != null && retainedSource === entries &&
            category == selectedCategory && level == selectedLevel
        ) return previous

        val categories = HashSet<String>()
        val newest = ArrayList<InAppLogEntry>(minOf(entries.size, DEBUG_LOG_VIEWER_LIMIT))
        val allCategories = selectedCategory == DEBUG_LOG_ALL_FILTER_VALUE
        val allLevels = selectedLevel == DEBUG_LOG_ALL_FILTER_VALUE
        var filteredCount = 0
        // One pass counts ALL filter matches, but only retains references to the visible window.
        for (index in entries.lastIndex downTo 0) {
            val entry = entries[index]
            categories.add(entry.category)
            if ((allCategories || entry.category == selectedCategory) &&
                (allLevels || entry.level.label == selectedLevel)
            ) {
                filteredCount++
                if (newest.size < DEBUG_LOG_VIEWER_LIMIT) newest.add(entry)
            }
        }
        newest.reverse()
        val options = buildList {
            add(DEBUG_LOG_ALL_FILTER_VALUE)
            addAll(categories.sorted())
            if (!allCategories && selectedCategory !in this) add(selectedCategory)
        }
        val visible = previous?.entries?.takeIf { it.sameEntryReferences(newest) } ?: newest
        val result = if (previous != null && previous.entries === visible &&
            previous.filteredCount == filteredCount && previous.categoryOptions == options
        ) previous else DebugLogViewerWindow(options, filteredCount, visible)
        retainedSource = entries
        category = selectedCategory
        level = selectedLevel
        window = result
        // A changed window cannot keep references to a previous, no longer visible text selection.
        if (previous?.entries !== visible) {
            textEntries = emptyList()
            text = ""
        }
        return result
    }

    fun textFor(entries: List<InAppLogEntry>): String {
        if (textEntries.sameEntryReferences(entries)) return text
        textEntries = entries
        text = entries.joinToString(separator = "\n") { it.line }
        return text
    }

    fun clear() {
        retainedSource = null
        category = null
        level = null
        window = null
        textEntries = emptyList()
        text = ""
    }
}

private fun List<InAppLogEntry>.sameEntryReferences(other: List<InAppLogEntry>): Boolean {
    if (this === other) return true
    if (size != other.size) return false
    for (index in indices) if (this[index] !== other[index]) return false
    return true
}

/** A queued Copy cannot expose rows cleared/evicted/replaced after they were rendered. */
internal fun debugLogViewerEntriesStillRetained(
    displayed: List<InAppLogEntry>,
    retained: List<InAppLogEntry>,
): Boolean {
    if (displayed.isEmpty()) return false
    var index = 0
    for (entry in retained) {
        if (entry === displayed[index] && ++index == displayed.size) return true
    }
    return false
}
