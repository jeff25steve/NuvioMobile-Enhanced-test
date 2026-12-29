package com.nuvio.app.features.home.components

import com.nuvio.app.features.home.HomeHeroArtworkSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeroArtworkSelectionTest {
    @Test
    fun keepsThePreferredArtworkWhenBothAreAvailable() {
        val poster = "https://art.example/poster.jpg?sig=poster%2B1"
        val backdrop = "https://art.example/backdrop.jpg?sig=scene%2F2"
        assertEquals(poster, selectHomeHeroArtworkUrl(poster, backdrop, HomeHeroArtworkSource.POSTER))
        assertEquals(backdrop, selectHomeHeroArtworkUrl(poster, backdrop, HomeHeroArtworkSource.BACKDROP))
    }

    @Test
    fun blankPreferredArtworkUsesTheExistingAlternative() {
        for (missing in listOf(null, "", " ", "\t\n")) {
            assertEquals("poster", selectHomeHeroArtworkUrl("poster", missing, HomeHeroArtworkSource.BACKDROP))
            assertEquals("backdrop", selectHomeHeroArtworkUrl(missing, "backdrop", HomeHeroArtworkSource.POSTER))
        }
    }

    @Test
    fun missingBothAvoidsCreatingAnArtworkRequest() {
        for (missing in listOf(null, "", " \t")) {
            assertNull(selectHomeHeroArtworkUrl(missing, " ", HomeHeroArtworkSource.POSTER))
            assertNull(selectHomeHeroArtworkUrl("", missing, HomeHeroArtworkSource.BACKDROP))
        }
    }

    @Test
    fun doesNotRewriteAnyNonblankProviderUrl() {
        val raw = " https://art.example/image?token=A%2BB%2FC&order=1 "
        assertEquals(raw, selectHomeHeroArtworkUrl(raw, "other", HomeHeroArtworkSource.POSTER))
        assertEquals(raw, selectHomeHeroArtworkUrl(null, raw, HomeHeroArtworkSource.POSTER))
        assertEquals(raw, selectHomeHeroArtworkUrl("other", raw, HomeHeroArtworkSource.BACKDROP))
        assertEquals(raw, selectHomeHeroArtworkUrl(raw, "\t", HomeHeroArtworkSource.BACKDROP))
    }
}
