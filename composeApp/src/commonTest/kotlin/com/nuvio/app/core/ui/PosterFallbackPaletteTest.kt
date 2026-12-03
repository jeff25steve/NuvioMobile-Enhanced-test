package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PosterFallbackPaletteTest {
    @Test
    fun fallbackAccentIndexIsStableForTheSameTitle() {
        val first = posterFallbackAccentIndex("Arrival", paletteSize = 4)
        val second = posterFallbackAccentIndex("Arrival", paletteSize = 4)

        assertEquals(first, second)
    }

    @Test
    fun fallbackAccentIndexAlwaysFitsTheAvailablePalette() {
        for (title in listOf("", "Arrival", "Dune: Part Two", "Severance", "A Very Long Unusual Title")) {
            val index = posterFallbackAccentIndex(title, paletteSize = 4)
            assertTrue(index in 0 until 4, "Unexpected accent index $index for '$title'")
        }
    }

    @Test
    fun emptyPaletteUsesTheSafeBaseIndex() {
        assertEquals(0, posterFallbackAccentIndex("Arrival", paletteSize = 0))
    }
}
