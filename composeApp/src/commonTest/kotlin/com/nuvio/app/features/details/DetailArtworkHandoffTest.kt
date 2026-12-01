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
}
