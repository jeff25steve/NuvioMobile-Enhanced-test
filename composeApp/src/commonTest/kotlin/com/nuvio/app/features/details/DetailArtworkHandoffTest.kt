package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals

class DetailArtworkHandoffTest {
    @Test fun noInitialArtworkProducesNoFallbackLayer() = assertEquals(0f, detailInitialArtworkAlpha(null, 0f))
    @Test fun initialArtworkStaysVisibleBeforeDestinationArtworkLoads() = assertEquals(1f, detailInitialArtworkAlpha("poster.jpg", 0f))
    @Test fun initialArtworkCrossfadesAsDestinationArtworkAppears() = assertEquals(0.65f, detailInitialArtworkAlpha("poster.jpg", 0.35f))
    @Test fun initialArtworkDisappearsAfterDestinationArtworkIsRevealed() = assertEquals(0f, detailInitialArtworkAlpha("poster.jpg", 1f))
    @Test fun destinationRevealProgressIsClamped() = assertEquals(0f, detailInitialArtworkAlpha("poster.jpg", 1.5f))
    @Test fun failedDestinationArtworkKeepsInitialArtworkVisible() = assertEquals(1f, detailInitialArtworkAlpha("poster.jpg", 1f, primaryArtworkLoaded = false))

    @Test
    fun lateImageFailureFromAnOlderDetailRequestCannotAdvanceTheCurrentArtwork() {
        assertEquals(
            false,
            shouldAdvanceDetailArtworkFallback(
                isCurrentRequest = false,
                activeArtworkUrl = "shared-poster.jpg",
                failedArtworkUrl = "shared-poster.jpg",
            ),
        )
    }

    @Test
    fun failureFromAReplacedArtworkUrlCannotAdvanceTheCurrentFallback() {
        assertEquals(
            false,
            shouldAdvanceDetailArtworkFallback(
                isCurrentRequest = true,
                activeArtworkUrl = "fallback-poster.jpg",
                failedArtworkUrl = "primary-poster.jpg",
            ),
        )
    }

    @Test
    fun activeArtworkFailureAdvancesOnlyForTheCurrentRequest() {
        assertEquals(
            true,
            shouldAdvanceDetailArtworkFallback(
                isCurrentRequest = true,
                activeArtworkUrl = "poster.jpg",
                failedArtworkUrl = "poster.jpg",
            ),
        )
    }

    @Test
    fun failedInitialArtworkAdvancesToTheNextDistinctAvailableUrl() {
        assertEquals(
            "raw-poster.jpg",
            nextDetailArtworkFallback(
                listOf("poster.jpg", " ", "raw-poster.jpg", "raw-poster.jpg", "backdrop.jpg"),
                "poster.jpg",
            ),
        )
    }

    @Test
    fun failedInitialArtworkReturnsNullAfterAllAlternatesAreExhausted() {
        assertEquals(
            null,
            nextDetailArtworkFallback(listOf("poster.jpg", "backdrop.jpg"), "backdrop.jpg"),
        )
    }
}

class DetailHeroRecoveryTest {
    @Test fun prefersLandscapeUntilFailure() {
        assertEquals("wide", detailHeroSource("wide","poster",null,false))
        assertEquals("poster", detailHeroSource("wide","poster",null,true))
        assertEquals("poster", detailHeroSource("  ","poster",null,false))
    }

    @Test fun preservesExistingHandoffAndNeverRetriesTheSameUrl() {
        assertEquals(null, detailHeroSource("wide","poster","handoff",true))
        assertEquals(null, detailHeroSource("wide","wide",null,true))
        assertEquals(null, detailHeroSource("wide",null,null,true))
        assertEquals("poster", detailHeroSource(null,"poster",null,false))
    }
}
