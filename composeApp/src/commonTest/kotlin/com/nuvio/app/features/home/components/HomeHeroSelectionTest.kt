package com.nuvio.app.features.home.components

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeHeroSelectionTest {
    @Test
    fun settledMediaIdentityMapsToItsNewIndexAcrossReorderAndResize() {
        val original = listOf("movie:a", "movie:b", "series:a")
        assertEquals(2, homeHeroInitialPage(original, "series:a") % original.size)
        val reordered = listOf("series:a", "movie:a", "movie:b")
        assertEquals(0, homeHeroInitialPage(reordered, "series:a") % reordered.size)
        val resized = listOf("movie:c", "movie:a", "series:a", "movie:b")
        assertEquals(2, homeHeroInitialPage(resized, "series:a") % resized.size)
    }

    @Test
    fun removedOrUnknownSelectionStartsAtFirstItemAndSingleItemStartsAtZero() {
        val keys = listOf("movie:a", "movie:b")
        assertEquals(0, homeHeroInitialPage(keys, "series:a") % keys.size)
        assertEquals(0, homeHeroInitialPage(keys, null) % keys.size)
        assertEquals(0, homeHeroInitialPage(listOf("movie:a"), "movie:a"))
        assertEquals(0, homeHeroInitialPage(emptyList(), null))
    }
}
