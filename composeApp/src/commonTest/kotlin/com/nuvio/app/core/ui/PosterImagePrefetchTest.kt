package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class PosterImagePrefetchTest {
    @Test
    fun customPosterKeepsOriginalAsFallback() {
        assertEquals(
            ResolvedPosterImageUrls(
                primaryUrl = "https://images.example/custom.jpg",
                fallbackUrl = "https://images.example/original.jpg",
            ),
            resolvePosterImageUrls(
                imageUrl = "https://images.example/custom.jpg",
                fallbackImageUrl = "https://images.example/original.jpg",
            ),
        )
    }

    @Test
    fun blankCustomPosterUsesOriginalArtworkAsPrimary() {
        assertEquals(
            ResolvedPosterImageUrls(
                primaryUrl = "https://images.example/original.jpg",
                fallbackUrl = null,
            ),
            resolvePosterImageUrls(
                imageUrl = " ",
                fallbackImageUrl = "https://images.example/original.jpg",
            ),
        )
    }

    @Test
    fun matchingPrimaryAndFallbackAreNotRequestedTwice() {
        assertEquals(
            ResolvedPosterImageUrls(
                primaryUrl = "https://images.example/poster.jpg",
                fallbackUrl = null,
            ),
            resolvePosterImageUrls(
                imageUrl = "https://images.example/poster.jpg",
                fallbackImageUrl = "https://images.example/poster.jpg",
            ),
        )
    }

    @Test
    fun missingArtworkReturnsNoImageUrl() {
        assertEquals(
            ResolvedPosterImageUrls(primaryUrl = null, fallbackUrl = null),
            resolvePosterImageUrls(imageUrl = null, fallbackImageUrl = " "),
        )
    }
}
