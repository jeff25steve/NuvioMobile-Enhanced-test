package com.nuvio.app.features.home.components

/** Composition-local settled media identity, not a feed/source owner or provider payload. */
internal class HomeHeroSelectionMemory(var selectedKey: String? = null)

/** Map the retained settled item to the new centred infinite pager, or the first available item. */
internal fun homeHeroInitialPage(itemKeys: List<String>, selectedKey: String?): Int {
    val size = itemKeys.size
    if (size <= 1) return 0
    val selectedIndex = selectedKey?.let(itemKeys::indexOf)?.coerceAtLeast(0) ?: 0
    val midpoint = Int.MAX_VALUE / 2
    return midpoint - midpoint % size + selectedIndex
}
