package com.nuvio.app.features.home.components

/** A composition-local remembered settled media key, never an old item or provider payload. */
internal class HomeHeroSelectionMemory(var selectedKey: String? = null)

/** Keep the same centered infinite pager mapping while choosing the retained item if it still exists. */
internal fun homeHeroInitialPage(itemKeys: List<String>, selectedKey: String?): Int {
    val size = itemKeys.size
    if (size <= 1) return 0
    val selectedIndex = selectedKey?.let(itemKeys::indexOf)?.coerceAtLeast(0) ?: 0
    val midpoint = Int.MAX_VALUE / 2
    return midpoint - midpoint % size + selectedIndex
}
