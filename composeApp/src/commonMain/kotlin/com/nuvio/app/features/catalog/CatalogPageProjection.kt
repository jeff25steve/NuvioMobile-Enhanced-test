package com.nuvio.app.features.catalog

import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.ui.DuplicateSafeLazyEntry
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey

/** Compute each incoming key once, before entering the repository admission lock. */
internal fun List<MetaPreview>.withCatalogStableKeys(): List<DuplicateSafeLazyEntry<MetaPreview>> =
    map { item -> DuplicateSafeLazyEntry(item, item.stableKey()) }

/**
 * Immutable page chunks. Both the UI list and its unique lazy keys share the
 * same rows; appending a page copies only the page directory, not every poster.
 * Old published snapshots remain readable while a new page is loading.
 */
internal class CatalogProjectedItems private constructor(
    private val chunks: List<List<DuplicateSafeLazyEntry<MetaPreview>>>,
    private val ends: IntArray,
) : AbstractList<MetaPreview>(), RandomAccess {
    override val size: Int get() = ends.lastOrNull() ?: 0

    val keyedEntries: List<DuplicateSafeLazyEntry<MetaPreview>> =
        object : AbstractList<DuplicateSafeLazyEntry<MetaPreview>>(), RandomAccess {
            override val size: Int get() = this@CatalogProjectedItems.size
            override fun get(index: Int): DuplicateSafeLazyEntry<MetaPreview> = entryAt(index)
            override fun iterator(): Iterator<DuplicateSafeLazyEntry<MetaPreview>> =
                chunks.asSequence().flatMap { it.asSequence() }.iterator()
        }

    override fun get(index: Int): MetaPreview = entryAt(index).value

    override fun iterator(): Iterator<MetaPreview> {
        val entries = keyedEntries.iterator()
        return object : Iterator<MetaPreview> {
            override fun hasNext(): Boolean = entries.hasNext()
            override fun next(): MetaPreview = entries.next().value
        }
    }

    private fun entryAt(index: Int): DuplicateSafeLazyEntry<MetaPreview> {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("Index $index, size $size")
        var low = 0
        var high = ends.lastIndex
        while (low < high) {
            val middle = low + (high - low) / 2
            if (index < ends[middle]) high = middle else low = middle + 1
        }
        val start = if (low == 0) 0 else ends[low - 1]
        return chunks[low][index - start]
    }

    internal fun append(page: List<DuplicateSafeLazyEntry<MetaPreview>>): CatalogProjectedItems {
        if (page.isEmpty()) return this
        require(page.size <= Int.MAX_VALUE - size)
        val nextEnds = ends.copyOf(ends.size + 1)
        nextEnds[nextEnds.lastIndex] = size + page.size
        return CatalogProjectedItems(chunks + listOf(page), nextEnds)
    }

    internal fun reproject(transform: (DuplicateSafeLazyEntry<MetaPreview>) -> DuplicateSafeLazyEntry<MetaPreview>): CatalogProjectedItems =
        if (isEmpty()) this else CatalogProjectedItems(chunks.map { it.map(transform) }, ends)

    companion object {
        internal val EMPTY = CatalogProjectedItems(emptyList(), IntArray(0))
    }
}

/**
 * One index per admitted paged catalog. The caller serializes select and
 * commit under its existing admission lock. Projection is immutable and can
 * perform expensive poster resolution outside that lock; obsolete selections
 * cannot update the index (even when a duplicate page reused the same list).
 */
internal class CatalogPageProjection {
    private val identity = Any()
    private val seen = HashSet<Any>()
    private var published = CatalogProjectedItems.EMPTY
    private var posterPattern = ""
    private var revision = 0L

    fun select(incoming: List<DuplicateSafeLazyEntry<MetaPreview>>): CatalogPageSelection {
        val withinPage = HashSet<Any>()
        val additions = incoming.filter { it.lazyKey !in seen && withinPage.add(it.lazyKey) }
        return CatalogPageSelection(identity, revision, published, posterPattern, additions)
    }

    fun commit(selection: CatalogPageSelection, projected: CatalogProjectedItems, pattern: String): Boolean {
        if (selection.owner !== identity || selection.revision != revision) return false
        if (projected.size != published.size + selection.additions.size) return false
        for (entry in selection.additions) seen += entry.lazyKey
        published = projected
        posterPattern = pattern
        revision++
        return true
    }
}

internal class CatalogPageSelection(
    internal val owner: Any,
    internal val revision: Long,
    private val previous: CatalogProjectedItems,
    private val previousPattern: String,
    internal val additions: List<DuplicateSafeLazyEntry<MetaPreview>>,
) {
    fun project(
        pattern: String,
        transform: (MetaPreview, String) -> MetaPreview = MetaPreview::withCustomPosterUrl,
    ): CatalogProjectedItems {
        // Match the existing withCustomPosterUrls behavior exactly, including
        // blank patterns and unresolved slots on a mid-catalog settings change.
        if (pattern.isBlank()) return previous.append(additions)
        val overlay: (DuplicateSafeLazyEntry<MetaPreview>) -> DuplicateSafeLazyEntry<MetaPreview> = { entry ->
            val value = transform(entry.value, pattern)
            if (value === entry.value) entry else entry.copy(value = value)
        }
        val base = if (pattern == previousPattern) previous else previous.reproject(overlay)
        return base.append(additions.map(overlay))
    }
}
