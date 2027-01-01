package com.nuvio.app.features.details.components

import com.nuvio.app.core.ui.PosterCardStyleUiState
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.components.homePosterImages
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class DetailRailArtworkPresentationTest {
    private val item = MetaPreview(
        id = "tmdb:123", type = "movie", name = "Fixture title",
        poster = "https://example.invalid/poster",
        banner = "https://example.invalid/banner",
        landscapePoster = "https://example.invalid/custom",
        rawPosterUrl = "https://example.invalid/raw-poster",
        rawLandscapePosterUrl = "https://example.invalid/raw-landscape",
        posterShape = PosterShape.Landscape,
    )
    private val style = PosterCardStyleUiState()

    @Test
    fun pendingOptionalLookupKeepsRealIdentityAndShapeWithoutIssuingBaseArtworkRequests() {
        val pending = detailRailArtworkItem(item, pending = true, localizedUrl = null)
        assertEquals(item.id, pending.id)
        assertEquals(item.type, pending.type)
        assertEquals(item.name, pending.name)
        assertEquals(item.posterShape, pending.posterShape)
        val images = pending.homePosterImages(style, true)
        assertNull(images.imageUrl)
        assertNull(images.fallbackImageUrl)
        assertEquals(item.homePosterImages(style, true).shape, images.shape)
    }

    @Test
    fun completedMissingLookupRestoresExactOriginalAndSuccessfulLookupPreservesArtPreference() {
        assertSame(item, detailRailArtworkItem(item, pending = false, localizedUrl = null))
        val selected = detailRailArtworkItem(item, pending = false, localizedUrl = "https://example.invalid/localized")
        val expected = item.copy(banner = "https://example.invalid/localized")
        assertEquals(expected, selected)
        // The user-selected landscape poster still wins over localized art;
        // the localized banner stays available as the original fallback.
        assertEquals(expected.homePosterImages(style, true), selected.homePosterImages(style, true))
        assertEquals(item.landscapePoster, selected.homePosterImages(style, true).imageUrl)
        val alwaysClearlogo = style.copy(alwaysShowLandscapeClearlogo = true)
        assertEquals(selected.banner, selected.homePosterImages(alwaysClearlogo, true).imageUrl)
    }
}
