package com.nuvio.app.features.details

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class MetaDetailsFallbackTest {
    @Test
    fun firstNumberedEpisodeIsEnoughToPublishWithoutReadingTheRest() = runTest {
        var reads = 0
        val videos = object : AbstractList<MetaVideo>() {
            override val size = 1000
            override fun get(index: Int): MetaVideo {
                reads++
                return MetaVideo(id = "e$index", title = "Episode", season = 1, episode = index + 1)
            }
        }
        val series = MetaDetails(id = "id", name = "Title", type = "series", videos = videos)
        val result = resolveMetaFromManifests("series", listOf(1, 2)) { series }
        assertEquals(1, result?.manifest)
        assertEquals(1, reads)
    }

    @Test
    fun seriesWithoutEpisodesFallsThroughAndMergesPreferredMetadata() = runTest {
        val preferred = MetaDetails(
            id = "tt123",
            type = "series",
            name = "Preferred title",
            imdbId = "tt123",
            poster = "preferred-poster.jpg",
            description = "Preferred description",
            seasonPosters = mapOf(1 to "preferred-season.jpg"),
            defaultVideoId = "stale-video-id",
            videos = listOf(MetaVideo(id = "extra", title = "Extra video")),
        )
        val episodeSource = MetaDetails(
            id = "tt123",
            type = "series",
            name = "Fallback title",
            poster = "fallback-poster.jpg",
            background = "fallback-background.jpg",
            logo = "fallback-logo.png",
            description = "Fallback description",
            defaultVideoId = "s1e1",
            seasonPosters = mapOf(
                1 to "fallback-season.jpg",
                2 to "season-2.jpg",
            ),
            videos = listOf(
                MetaVideo(
                    id = "s1e1",
                    title = "Episode 1",
                    season = 1,
                    episode = 1,
                ),
            ),
        )
        val calls = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "series",
            manifests = listOf("preferred", "episodes"),
        ) { manifest ->
            calls += manifest
            if (manifest == "preferred") preferred else episodeSource
        }

        assertEquals(listOf("preferred", "episodes"), calls)
        assertNotNull(resolved)
        assertEquals("preferred", resolved.manifest)
        assertEquals("Preferred title", resolved.meta.name)
        assertEquals("tt123", resolved.meta.imdbId)
        assertEquals("preferred-poster.jpg", resolved.meta.poster)
        assertEquals("fallback-background.jpg", resolved.meta.background)
        assertEquals("fallback-logo.png", resolved.meta.logo)
        assertEquals("Preferred description", resolved.meta.description)
        assertEquals("s1e1", resolved.meta.defaultVideoId)
        assertEquals(episodeSource.videos, resolved.meta.videos)
        assertEquals(
            mapOf(
                1 to "preferred-season.jpg",
                2 to "season-2.jpg",
            ),
            resolved.meta.seasonPosters,
        )
    }

    @Test
    fun firstCompleteSeriesResponseStopsTheManifestScan() = runTest {
        val complete = MetaDetails(
            id = "tt456",
            type = "series",
            name = "Complete series",
            videos = listOf(
                MetaVideo(
                    id = "s1e1",
                    title = "Episode 1",
                    season = 1,
                    episode = 1,
                ),
            ),
        )
        val calls = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "series",
            manifests = listOf("complete", "must-not-run"),
        ) { manifest ->
            calls += manifest
            complete
        }

        assertEquals(listOf("complete"), calls)
        assertNotNull(resolved)
        assertEquals("complete", resolved.manifest)
        assertEquals(complete, resolved.meta)
    }

    @Test
    fun firstAvailableSeriesIsKeptWhenNoManifestHasEpisodes() = runTest {
        val preferred = MetaDetails(
            id = "tt789",
            type = "series",
            name = "Preferred incomplete series",
            poster = "preferred.jpg",
        )
        val later = MetaDetails(
            id = "tt789",
            type = "series",
            name = "Later incomplete series",
            poster = "later.jpg",
        )
        val calls = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "series",
            manifests = listOf("preferred", "later"),
        ) { manifest ->
            calls += manifest
            if (manifest == "preferred") preferred else later
        }

        assertEquals(listOf("preferred", "later"), calls)
        assertNotNull(resolved)
        assertEquals("preferred", resolved.manifest)
        assertEquals(preferred, resolved.meta)
    }

    @Test
    fun nonSeriesRequestsStillReturnTheFirstAvailableResponse() = runTest {
        val firstMovie = MetaDetails(
            id = "tt999",
            type = "movie",
            name = "First movie response",
        )
        val calls = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "movie",
            manifests = listOf("first", "second"),
        ) { manifest ->
            calls += manifest
            firstMovie
        }

        assertEquals(listOf("first"), calls)
        assertNotNull(resolved)
        assertEquals("first", resolved.manifest)
        assertEquals(firstMovie, resolved.meta)
    }

    @Test
    fun nullResponsesAreSkippedWithoutChangingManifestPriority() = runTest {
        val complete = MetaDetails(
            id = "tt321",
            type = "series",
            name = "Recovered series",
            videos = listOf(
                MetaVideo(
                    id = "s1e1",
                    title = "Episode 1",
                    season = 1,
                    episode = 1,
                ),
            ),
        )
        val calls = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "series",
            manifests = listOf("unavailable", "episodes"),
        ) { manifest ->
            calls += manifest
            if (manifest == "unavailable") null else complete
        }

        assertEquals(listOf("unavailable", "episodes"), calls)
        assertNotNull(resolved)
        assertEquals("episodes", resolved.manifest)
        assertEquals(complete, resolved.meta)
    }

    @Test
    fun firstMovieMetadataIsReportedBeforeResolverReturns() = runTest {
        val movie = MetaDetails(
            id = "tt654",
            type = "movie",
            name = "First movie response",
        )
        val events = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "movie",
            manifests = listOf("preferred", "fallback"),
            onSelectedMeta = { events += "selected:${it.manifest}" },
        ) { manifest ->
            events += "fetch:$manifest"
            movie
        }

        assertEquals(listOf("fetch:preferred", "selected:preferred"), events)
        assertNotNull(resolved)
        assertEquals(movie, resolved.meta)
    }

    @Test
    fun seriesMetadataIsReportedOnlyAfterThePreferredDescriptionHasUsableEpisodes() = runTest {
        val preferred = MetaDetails(
            id = "tt987",
            type = "series",
            name = "Preferred description",
        )
        val episodeSource = MetaDetails(
            id = "tt987",
            type = "series",
            name = "Episode provider title",
            videos = listOf(
                MetaVideo(
                    id = "s1e1",
                    title = "Episode 1",
                    season = 1,
                    episode = 1,
                ),
            ),
        )
        val events = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "series",
            manifests = listOf("preferred", "episodes"),
            onSelectedMeta = { selected ->
                events += "selected:${selected.manifest}:${selected.meta.videos.single().id}"
            },
        ) { manifest ->
            events += "fetch:$manifest"
            if (manifest == "preferred") preferred else episodeSource
        }

        assertEquals(
            listOf("fetch:preferred", "fetch:episodes", "selected:preferred:s1e1"),
            events,
        )
        assertNotNull(resolved)
        assertEquals("preferred", resolved.manifest)
        assertEquals("Preferred description", resolved.meta.name)
        assertEquals("s1e1", resolved.meta.videos.single().id)
    }

    @Test
    fun incompleteSeriesFallbackIsPublishedOnlyAfterEveryProviderWasChecked() = runTest {
        val preferred = MetaDetails(
            id = "tt654",
            type = "series",
            name = "Preferred incomplete series",
        )
        val later = MetaDetails(
            id = "tt654",
            type = "series",
            name = "Later incomplete series",
        )
        val events = mutableListOf<String>()

        val resolved = resolveMetaFromManifests(
            requestedType = "series",
            manifests = listOf("preferred", "fallback"),
            onSelectedMeta = { selected ->
                events += "selected:${selected.manifest}:${selected.meta.name}"
            },
        ) { manifest ->
            events += "fetch:$manifest"
            if (manifest == "preferred") preferred else later
        }

        assertEquals(
            listOf(
                "fetch:preferred",
                "fetch:fallback",
                "selected:preferred:Preferred incomplete series",
            ),
            events,
        )
        assertNotNull(resolved)
        assertEquals("preferred", resolved.manifest)
        assertEquals("Preferred incomplete series", resolved.meta.name)
    }
}
