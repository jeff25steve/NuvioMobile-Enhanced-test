package com.nuvio.app.features.catalog

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class CatalogPrefetchDemandTest {
    @Test
    fun largeCatalogueProjectsOnlyRequestedIndicesAndReusesActiveOverlap() {
        val visited = mutableListOf<Int>()
        val source = CatalogGridPosterPrefetchSource(itemCount = 5_000) { index ->
            visited += index
            if (index == 17) null else CatalogGridPosterPrefetchTarget("primary-$index", "fallback-$index", DpSize(100.dp, 150.dp))
        }
        assertEquals(0, visited.size, "Constructing a source must not project all loaded posters")
        assertEquals(emptyMap(), source.targetsFor(null))
        val first = source.targetsFor(12..19)
        assertEquals((12..19).toList(), visited)
        assertEquals(listOf(12,13,14,15,16,18,19), first.keys.toList())
        val overlap = source.targetsFor(16..23, source) { first[it] }
        // Index 17 has no image; other overlapping active targets are reused.
        assertEquals((12..19).toList() + listOf(17,20,21,22,23), visited)
        assertEquals(listOf(16,18,19,20,21,22,23), overlap.keys.toList())
        assertEquals(first[18], overlap[18])
        assertEquals("fallback-23", overlap[23]?.fallbackImageUrl)
        assertEquals(DpSize(100.dp, 150.dp), overlap[23]?.size)
    }
    @Test
    fun replacementSnapshotNeverReusesOldArtworkAtTheSameIndex() {
        val old = CatalogGridPosterPrefetchSource(1) {
            CatalogGridPosterPrefetchTarget("old", null, DpSize(100.dp, 150.dp))
        }
        val oldTargets = old.targetsFor(0..0)
        var newReads = 0
        val updated = CatalogGridPosterPrefetchSource(1) {
            newReads++
            CatalogGridPosterPrefetchTarget("updated", "updated-fallback", DpSize(120.dp, 180.dp))
        }
        val targets = updated.targetsFor(0..0, old) { oldTargets[it] }
        assertEquals(1, newReads)
        assertEquals("updated", targets[0]?.imageUrl)
        assertEquals("updated-fallback", targets[0]?.fallbackImageUrl)
        assertEquals(DpSize(120.dp, 180.dp), targets[0]?.size)
    }
}
