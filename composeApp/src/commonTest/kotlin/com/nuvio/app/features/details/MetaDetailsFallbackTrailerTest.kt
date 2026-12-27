package com.nuvio.app.features.details

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class MetaDetailsFallbackTrailerTest {
    private val preferred = MetaDetails(id = "fixture-series", type = "series", name = "Preferred name")
    private val fallbackTrailer = MetaTrailer(id = "trailer-fallback", key = "abcdefghijk", name = "Fallback trailer", site = "YouTube")
    private val episodeSource = preferred.copy(
        name = "Episode source name",
        videos = listOf(MetaVideo(id = "episode-1", title = "Episode 1", season = 1, episode = 1)),
        trailers = listOf(fallbackTrailer),
    )

    @Test
    fun episodeFallbackSuppliesTrailersWhenPreferredProviderHasNone() = runTest {
        val fetched = mutableListOf<String>()
        val selected = mutableListOf<ResolvedMeta<String>>()
        val result = assertNotNull(resolveMetaFromManifests(
            requestedType = "series", manifests = listOf("preferred", "episodes", "unused"),
            onSelectedMeta = { selected += it },
        ) { manifest ->
            fetched += manifest
            if (manifest == "preferred") preferred else episodeSource
        })
        assertEquals(listOf("preferred", "episodes"), fetched)
        assertEquals("preferred", result.manifest)
        assertEquals("Preferred name", result.meta.name)
        assertEquals(episodeSource.videos, result.meta.videos)
        assertEquals(listOf(fallbackTrailer), result.meta.trailers)
        assertEquals(listOf(result), selected)
    }

    @Test
    fun nonemptyPreferredTrailersRetainTheirOwnIdentityAndOrder() = runTest {
        val preferredTrailers = listOf(
            MetaTrailer(id = "preferred-two", key = "abcdefghijkl", name = "First preferred", site = "YouTube"),
            MetaTrailer(id = "preferred-one", key = fallbackTrailer.key, name = "Second preferred", site = "YouTube"),
        )
        val result = assertNotNull(resolveMetaFromManifests("series", listOf("preferred", "episodes")) {
            if (it == "preferred") preferred.copy(trailers = preferredTrailers) else episodeSource
        })
        assertEquals(preferredTrailers, result.meta.trailers)
        assertEquals(episodeSource.videos, result.meta.videos)
    }
}
