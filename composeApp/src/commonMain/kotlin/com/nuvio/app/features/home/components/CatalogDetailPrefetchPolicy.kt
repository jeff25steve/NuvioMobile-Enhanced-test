package com.nuvio.app.features.home.components

import kotlin.math.abs

internal data class CatalogDetailPrefetchPosition(
    val index: Int,
    val offset: Int,
    val size: Int,
)

/**
 * Chooses the visible catalogue item nearest the horizontal viewport centre.
 *
 * Invalid indices and zero-sized layout entries are ignored. Long arithmetic keeps
 * distance comparisons safe even when layout offsets approach the Int boundaries.
 * Ties preserve LazyRow's visible-item ordering for deterministic selection.
 */
internal fun selectCatalogDetailPrefetchIndex(
    visibleItems: List<CatalogDetailPrefetchPosition>,
    viewportStartOffset: Int,
    viewportEndOffset: Int,
    itemCount: Int,
): Int? {
    if (itemCount <= 0 || viewportEndOffset <= viewportStartOffset) return null

    val viewportCenter = (viewportStartOffset.toLong() + viewportEndOffset.toLong()) / 2L
    return visibleItems.asSequence()
        .filter { it.index in 0 until itemCount && it.size > 0 }
        .minByOrNull { position ->
            val itemCenter = position.offset.toLong() + position.size.toLong() / 2L
            abs(itemCenter - viewportCenter)
        }
        ?.index
}
