package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals

class LocalVoiceTitleIndexFairnessTest {
    @Test
    fun largeHomeCatalogueDoesNotCrowdOutLibraryOfflineOrDownloads() {
        val home = (0 until 100).map { LocalTitleCandidate("home-$it", "movie", "Home $it") }
        val library = listOf(LocalTitleCandidate("library-1", "movie", "Library One"))
        val offline = listOf(LocalTitleCandidate("offline-1", "series", "Offline One"))
        val downloads = listOf(LocalTitleCandidate("download-1", "movie", "Downloaded One"))

        val selected = selectFairVoiceSearchCandidates(
            sources = listOf(home, library, offline, downloads),
            maxCandidates = 8,
        )

        assertEquals(
            listOf("home-0", "library-1", "offline-1", "download-1", "home-1", "home-2", "home-3", "home-4"),
            selected.map { it.id },
        )
    }


    @Test
    fun duplicateLocalCandidatesMergeAllArtworkAndDisplayMetadata() {
        val selected = selectFairVoiceSearchCandidates(
            sources = listOf(
                listOf(
                    LocalTitleCandidate(
                        id = "arrival",
                        type = "movie",
                        title = "Arrival",
                        artworkUrl = "poster",
                    ),
                ),
                listOf(
                    LocalTitleCandidate(
                        id = "arrival",
                        type = "movie",
                        title = "Arrival",
                        artworkUrl = "landscape",
                        artworkFallbackUrls = listOf("banner"),
                        releaseYear = 2016,
                        imdbRating = "7.9",
                        logoUrl = "official-logo",
                    ),
                ),
            ),
        )

        val candidate = selected.single()
        assertEquals("poster", candidate.artworkUrl)
        assertEquals(listOf("landscape", "banner"), candidate.artworkFallbackUrls)
        assertEquals(2016, candidate.releaseYear)
        assertEquals("7.9", candidate.imdbRating)
        assertEquals("official-logo", candidate.logoUrl)
    }

    @Test
    fun identicalIdsFromDifferentMetadataProvidersRemainDistinctInTheLocalIndex() {
        val first = LocalTitleCandidate(
            id = "shared-id",
            type = "movie",
            title = "The Matrix",
            preferredMetaProviderKey = "provider-a",
        )
        val second = LocalTitleCandidate(
            id = "shared-id",
            type = "movie",
            title = "The Matrix Reloaded",
            preferredMetaProviderKey = "provider-b",
        )

        val selected = selectFairVoiceSearchCandidates(sources = listOf(listOf(first), listOf(second)))

        assertEquals(listOf("provider-a", "provider-b"), selected.map { it.preferredMetaProviderKey })
    }

    @Test
    fun duplicateMediaAcrossSourcesIsKeptOnceAndArtworkIsEnriched() {
        val selected = selectFairVoiceSearchCandidates(
            sources = listOf(
                listOf(LocalTitleCandidate("42", "movie", "The Matrix")),
                listOf(LocalTitleCandidate("42", "movie", "The Matrix", artworkUrl = "https://example.test/matrix.jpg")),
            ),
            maxCandidates = 10,
        )

        assertEquals(1, selected.size)
        assertEquals("https://example.test/matrix.jpg", selected.single().artworkUrl)
    }
}
