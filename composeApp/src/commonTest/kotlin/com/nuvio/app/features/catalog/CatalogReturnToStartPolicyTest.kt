package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CatalogReturnToStartPolicyTest {
    private val target = CatalogTarget.Addon("https://fixture.invalid/manifest.json", "movie", "feature")
    private val owner = CatalogStateOwner(target, false)
    private val other = CatalogStateOwner(target.copy(catalogId = "other"), false)
    private val filtered = CatalogStateOwner(target, true)
    private val state = CatalogUiState(
        items = List(12) { MetaPreview("fixture-$it", "movie", "Fixture $it") },
        owner = owner,
        publicationGeneration = 7L,
    )

    @Test fun onlyLaidOutCurrentGridBeyondFirstRowOffersReturn() {
        assertTrue(catalogReturnToStartAllowed(state, owner, 7L, true, true, 3, true))
        assertTrue(catalogReturnToStartAllowed(state, owner, 7L, true, true, 12, true))
        assertFalse(catalogReturnToStartAllowed(state, owner, 7L, true, true, 0, true))
        assertFalse(catalogReturnToStartAllowed(state, owner, 7L, true, true, 3, false))
        assertFalse(catalogReturnToStartAllowed(state.copy(items = emptyList()), owner, 7L, true, true, 3, true))
    }

    @Test fun visiblePosterIdentityRejectsSkeletonFooterAndOldKeysOrPositions() {
        val keys = listOf("poster-a", "poster-b", "poster-c")
        fun matches(index: Int, key: Any?, type: Any?): Boolean =
            catalogVisiblePosterMatchesCurrent(index, key, type) { keys.getOrNull(it) }
        assertTrue(matches(1, "poster-b", CATALOG_POSTER_CONTENT_TYPE))
        assertFalse(matches(1, "poster-b", "catalog-skeleton"))
        assertFalse(matches(1, "poster-b", "catalog-footer"))
        assertFalse(matches(1, "old-poster", CATALOG_POSTER_CONTENT_TYPE))
        assertFalse(matches(1, "poster-a", CATALOG_POSTER_CONTENT_TYPE))
        assertFalse(matches(99, "poster-b", CATALOG_POSTER_CONTENT_TYPE))
    }

    @Test fun staleOwnerGenerationFilterAndInactiveScreenCannotAdmit() {
        assertFalse(catalogReturnToStartAllowed(state, other, 7L, true, true, 3, true))
        assertFalse(catalogReturnToStartAllowed(state, owner, 8L, true, true, 3, true))
        assertFalse(catalogReturnToStartAllowed(state, filtered, 7L, true, true, 3, true))
        assertFalse(catalogReturnToStartAllowed(state, owner, 7L, true, false, 3, true))
        assertFalse(catalogReturnToStartAllowed(state, owner, 7L, false, true, 3, true))
        assertFalse(catalogReturnToStartAllowed(state.copy(publicationGeneration = 0), owner, 0L, true, true, 3, true))
    }
}
