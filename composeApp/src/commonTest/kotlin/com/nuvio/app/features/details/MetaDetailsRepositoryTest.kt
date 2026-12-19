package com.nuvio.app.features.details

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

class MetaDetailsRepositoryTest {
    private val preferred = MetaDetails("id", "series", "Localized", poster = "poster", description = "Localized description")
    private val episode = MetaVideo("episode", "Pilot", season = 1, episode = 1)
    private val source = preferred.copy(
        name = "Original",
        poster = "other",
        description = "Original description",
        background = "background",
        seasonPosters = mapOf(1 to "season poster"),
        videos = listOf(episode),
    )

    @Test
    fun fillsMissingEpisodesAndPreservesPreferredMetadata() = runTest {
        for (videos in listOf(emptyList(), listOf(MetaVideo("extra", "Extra")))) {
            val first = preferred.copy(videos = videos)
            val result = resolveMetaFromManifests("series", listOf(null, first, source)) { it }
            assertEquals(mapOf(1 to listOf(episode)), result?.meta?.groupedEpisodesForDisplay())
            assertEquals(
                preferred.copy(
                    videos = source.videos,
                    seasonPosters = source.seasonPosters,
                    background = source.background,
                ),
                result?.meta,
            )
        }
    }

    @Test
    fun stopsAtFirstUsableResponse() = runTest {
        for (first in listOf(source, preferred.copy(type = "movie"))) {
            val result = resolveMetaFromManifests(first.type, listOf(1, 2)) {
                assertEquals(1, it)
                first
            }
            assertEquals(1, result?.manifest)
            assertSame(first, result?.meta)
        }
    }

    @Test
    fun returnsFirstAvailableResponseWhenNoEpisodesExist() = runTest {
        val result = resolveMetaFromManifests("series", listOf(preferred, preferred.copy(name = "Other"))) { it }
        assertSame(preferred, result?.manifest)
        assertSame(preferred, result?.meta)
        assertNull(resolveMetaFromManifests("series", listOf(1, 2)) { null })
    }

    @Test
    fun fetchTimeoutDoesNotConsumeTheSubsequentEnrichmentBudget() = runTest {
        val result = fetchMetaWithTimeoutThenEnrich(
            fetchTimeoutMs = 5_000L,
            fetch = {
                delay(4_000L)
                preferred
            },
            enrich = { meta ->
                delay(4_000L)
                meta.copy(description = "Enriched after provider response")
            },
        )

        assertEquals("Enriched after provider response", result?.description)
    }

    @Test
    fun fetchTimeoutStillRejectsAnAddonThatExceedsItsOwnBudget() = runTest {
        var enrichmentStarted = false
        val result = fetchMetaWithTimeoutThenEnrich(
            fetchTimeoutMs = 5_000L,
            fetch = {
                delay(6_000L)
                preferred
            },
            enrich = { meta ->
                enrichmentStarted = true
                meta
            },
        )

        assertNull(result)
        assertFalse(enrichmentStarted)
    }

    @Test
    fun tmdbCatalogueIdRemainsTheEnrichmentIdentityWhenAddonLookupUsesImdb() {
        assertEquals(
            "tmdb:603",
            resolveTmdbEnrichmentItemId(
                originalItemId = "tmdb:603",
                resolvedLookupId = "tt0133093",
            ),
        )
    }

    @Test
    fun imdbCatalogueRequestsKeepTheirResolvedIdentity() {
        assertEquals(
            "tt0133093",
            resolveTmdbEnrichmentItemId(
                originalItemId = "tt0133093",
                resolvedLookupId = "tt0133093",
            ),
        )
    }

    @Test
    fun addonMetadataWithMatchingImdbIdIsCanonicalizedToTheRequestedIdentity() {
        val returned = MetaDetails(
            id = "tmdb:603",
            type = "movie",
            name = "The Matrix",
            imdbId = "tt0133093",
        )

        assertEquals(
            returned.copy(id = "tt0133093"),
            canonicalizeAddonMetaIdentity(returned, type = "movie", requestedId = "tt0133093"),
        )
    }

    @Test
    fun addonMetadataWithDifferentImdbIdIsRejected() {
        val returned = MetaDetails(
            id = "tmdb:603",
            type = "movie",
            name = "The Matrix",
            imdbId = "tt0234215",
        )

        assertNull(canonicalizeAddonMetaIdentity(returned, type = "movie", requestedId = "tt0133093"))
    }

    @Test
    fun addonMetadataWithMatchingImdbIdButWrongMediaTypeIsRejected() {
        val returned = MetaDetails(
            id = "tmdb:603",
            type = "series",
            name = "The Matrix",
            imdbId = "tt0133093",
        )

        assertNull(canonicalizeAddonMetaIdentity(returned, type = "movie", requestedId = "tt0133093"))
    }

    @Test
    fun exactAddonIdentityIsPreservedWithoutAnImdbAlias() {
        val returned = MetaDetails(
            id = "tt0133093",
            type = "movie",
            name = "The Matrix",
        )

        assertSame(
            returned,
            canonicalizeAddonMetaIdentity(returned, type = "movie", requestedId = "tt0133093"),
        )
    }
}
