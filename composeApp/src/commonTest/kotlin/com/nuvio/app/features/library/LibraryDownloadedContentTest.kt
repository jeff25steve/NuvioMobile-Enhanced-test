package com.nuvio.app.features.library

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.StoredOfflineMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertSame

class LibraryDownloadedContentTest {
    @Test
    fun collidingMovieAndSeriesIdsRemainSeparateAcrossDownloadedSectionsAndActions() {
        val movie = item("shared-id", "movie")
        val show = item("shared-id", "series")
        val downloads = listOf(
            movieDownload("movie-download", "shared-id", DownloadStatus.Completed),
            episode("show-download", "shared-id", 1, 1, DownloadStatus.Failed),
        )

        val sections = buildDownloadedSections(
            savedSections = emptyList(),
            savedItems = listOf(movie, show),
            downloadItems = downloads,
            offlineMetadataFor = { null },
        )

        assertEquals(setOf("movie", "series"), sections.map { it.type }.toSet())
        assertEquals(setOf("movie", "series"), sections.flatMap { it.items }.map { it.type }.toSet())
        assertEquals(2, sections.flatMap { it.items }.map { downloadedLibraryContentKey(it.id, it.type) }.distinct().size)

        val projection = projectDownloadedLibrary(sections, downloads)
        assertEquals(listOf("series"), projection.activeEntries.map { it.libraryItem.type })
        assertEquals(listOf("movie"), projection.completedSections.flatMap { it.items }.map { it.type })

        assertEquals(null, activeDownloadShelfItem(movie, listOf(episode("wrong-show", "shared-id", 1, 1, DownloadStatus.Failed))))
        assertEquals(null, activeDownloadShelfItem(show, listOf(movieDownload("wrong-movie", "shared-id", DownloadStatus.Downloading))))
    }

    @Test
    fun offlineMetadataForASeriesCannotPopulateAMovieWithTheSameId() {
        val downloads = listOf(
            movieDownload("movie-download", "shared-id", DownloadStatus.Completed),
            episode("show-download", "shared-id", 1, 1, DownloadStatus.Failed),
        )

        val sections = buildDownloadedSections(
            savedSections = emptyList(),
            savedItems = emptyList(),
            downloadItems = downloads,
            offlineMetadataFor = { id ->
                StoredOfflineMeta(
                    showId = id,
                    title = "Series offline metadata",
                    type = "series",
                    poster = "https://images.example/series.jpg",
                )
            },
        )

        val movie = sections.single { it.type == "movie" }.items.single()
        val show = sections.single { it.type == "series" }.items.single()
        assertEquals("shared-id", movie.id)
        assertEquals("shared-id", show.id)
        assertEquals("shared-id", movie.name)
        assertEquals("Series offline metadata", show.name)
        assertEquals(null, movie.poster)
        assertEquals("https://images.example/series.jpg", show.poster)
    }

    @Test
    fun animeEpisodesStayInProgressShelfWithTheirOwnRetryIdentity() {
        val anime = item("same-id", "anime")
        val series = item("same-id", "series")
        val downloads = listOf(
            episode("anime-completed", "same-id", 1, 1, DownloadStatus.Completed).copy(parentMetaType = "anime"),
            episode("anime-failed", "same-id", 1, 2, DownloadStatus.Failed).copy(parentMetaType = "anime"),
            episode("anime-playing", "same-id", 1, 3, DownloadStatus.Downloading, 25, 100).copy(parentMetaType = "anime"),
            episode("series-failed", "same-id", 1, 2, DownloadStatus.Failed),
        )
        val sections = buildDownloadedSections(emptyList(), listOf(anime, series), downloads) { null }
        val projection = projectDownloadedLibrary(sections, downloads)
        val active = projection.activeEntries.single { it.libraryItem.type == "anime" }.activeCard
        assertTrue(active.isShow)
        assertEquals("anime", active.contentType)
        assertEquals(DownloadStatus.Downloading, active.status)
        assertEquals(listOf(1f, 0f, 0.25f), active.segmentProgresses)
        assertEquals(listOf("anime-failed"), failedSeriesDownloadIds("same-id", downloads, active.contentType))
        assertTrue(projection.completedSections.flatMap { it.items }.none { it.type == "anime" })
        val finished = downloads.map { if (it.parentMetaType == "anime") it.copy(status = DownloadStatus.Completed) else it }
        val completed = projectDownloadedLibrary(sections, finished)
        assertTrue(completed.activeEntries.none { it.libraryItem.type == "anime" })
        assertEquals(listOf("anime"), completed.completedSections.flatMap { it.items }.map { it.type })
    }

    @Test
    fun standaloneAnimeDownloadKeepsMovieStyleControls() {
        val anime = item("anime-movie", "anime")
        val download = movieDownload("movie", "anime-movie", DownloadStatus.Paused).copy(parentMetaType = "anime")
        val active = requireNotNull(activeDownloadShelfItem(anime, listOf(download)))
        assertFalse(active.isShow)
        assertEquals(download, active.movieDownload)
        assertEquals("anime", active.contentType)
    }

    @Test
    fun mixedAnimeRecordsPrioritizeUnfinishedStandaloneBeforeEpisodeControls() {
        val anime = item("mixed", "anime")
        val movie = movieDownload("movie", "mixed", DownloadStatus.Paused).copy(parentMetaType = "anime")
        val episode = episode("episode", "mixed", 1, 1, DownloadStatus.Completed).copy(parentMetaType = "anime")
        for (episodeStatus in listOf(DownloadStatus.Completed, DownloadStatus.Failed)) {
            val active = requireNotNull(activeDownloadShelfItem(anime, listOf(episode.copy(status = episodeStatus), movie)))
            assertFalse(active.isShow)
            assertEquals(movie, active.movieDownload)
        }
        val completedMovie = movie.copy(status = DownloadStatus.Completed)
        val activeEpisode = requireNotNull(activeDownloadShelfItem(anime, listOf(completedMovie, episode.copy(status = DownloadStatus.Failed))))
        assertTrue(activeEpisode.isShow)
        assertEquals(DownloadStatus.Failed, activeEpisode.status)
        assertEquals("anime", activeEpisode.contentType)
    }

    @Test
    fun failedOnlySeriesRemainsInTheActiveShelf() {
        val show = item("show", "series")
        val active = activeDownloadShelfItem(show, listOf(episode("failed", "show", 1, 1, DownloadStatus.Failed)))
        assertEquals(DownloadStatus.Failed, active?.status)
        assertEquals(listOf(0f), active?.segmentProgresses)
    }

    @Test
    fun activeAndCompletedTitlesAreSeparatedWithoutDuplicatingTheSeries() {
        val show = item("show", "series")
        val movie = item("movie")
        val section = LibrarySection("saved", "Saved", listOf(show, movie))
        val downloads = listOf(
            episode("show-failed", "show", 1, 1, DownloadStatus.Failed),
            movieDownload("movie-completed", "movie", DownloadStatus.Completed),
        )
        val projection = projectDownloadedLibrary(listOf(section), downloads)
        assertEquals(listOf("show"), projection.activeEntries.map { it.libraryItem.id })
        assertEquals(listOf("movie"), projection.completedSections.flatMap { it.items }.map { it.id })
        assertFalse(projection.completedSections.flatMap { it.items }.any { it.id == "show" })
    }

    @Test
    fun mixedSeriesPreservesCompletedAndUnfinishedEpisodeSegments() {
        val show = item("show", "series")
        val active = activeDownloadShelfItem(
            show,
            listOf(
                episode("one", "show", 1, 1, DownloadStatus.Completed, 100, 100),
                episode("two", "show", 1, 2, DownloadStatus.Failed),
                episode("three", "show", 1, 3, DownloadStatus.Paused, 25, 100),
            ),
        )
        assertEquals(DownloadStatus.Failed, active?.status)
        assertEquals(1, active?.completedEpisodeCount)
        assertEquals(1, active?.failedEpisodeCount)
        assertEquals(listOf(1f, 0f, 0.25f), active?.segmentProgresses)
    }

    @Test
    fun seriesRetryTargetsFailedEpisodesOnly() {
        val downloads = listOf(
            episode("failed", "show", 1, 1, DownloadStatus.Failed),
            episode("paused", "show", 1, 2, DownloadStatus.Paused),
            episode("queued", "show", 1, 3, DownloadStatus.Queued),
            episode("completed", "show", 1, 4, DownloadStatus.Completed),
            episode("other-show-failed", "other-show", 1, 1, DownloadStatus.Failed),
        )

        assertEquals(
            listOf("failed"),
            failedSeriesDownloadIds(seriesId = "show", downloads = downloads),
        )
    }

    @Test
    fun failedSeriesRetryIncludesLegacyEpisodeWithMissingParentType() {
        val legacyEpisode = episode("legacy-failed", "show", 1, 1, DownloadStatus.Failed)
            .copy(parentMetaType = "")

        assertEquals(
            listOf("legacy-failed"),
            failedSeriesDownloadIds(seriesId = "show", downloads = listOf(legacyEpisode)),
        )
    }

    @Test
    fun metadataHydrationStillIncludesBothActiveAndCompletedDownloadedTitles() {
        val active = item("active")
        val completed = item("completed")
        val sections = listOf(LibrarySection("movies", "Movies", listOf(active, completed)))

        val hydrated = libraryItemsForMetadataHydration(
            sourceMode = LibraryViewMode.Downloaded,
            allItems = emptyList(),
            sections = sections,
        )

        assertEquals(listOf("active", "completed"), hydrated.map { it.id })
    }

    @Test
    fun completedTitlesNeverAppearInActiveProjection() {
        val movie = item("movie")
        val projection = projectDownloadedLibrary(
            listOf(LibrarySection("movies", "Movies", listOf(movie))),
            listOf(movieDownload("done", "movie", DownloadStatus.Completed)),
        )
        assertTrue(projection.activeEntries.isEmpty())
        assertEquals(listOf("movie"), projection.completedSections.single().items.map { it.id })
    }

    @Test
    fun progressOnlyUpdatesReuseDownloadedSectionsAndCompletedProjection() {
        val cache = DownloadedLibraryProjectionCache()
        val show = item("show", "series")
        val savedSections = emptyList<LibrarySection>()
        val savedItems = listOf(show)
        val firstDownload = episode(
            id = "episode-one",
            show = "show",
            season = 1,
            number = 1,
            status = DownloadStatus.Downloading,
            bytes = 20,
            total = 100,
        )

        val firstRevision = cache.updateDownloads(listOf(firstDownload))
        val firstSections = cache.sectionsFor(savedSections, savedItems, firstRevision) { null }
        val firstProjection = cache.project(firstSections)
        assertEquals(0.2f, firstProjection.activeEntries.single().activeCard.progressFraction)

        val progressUpdate = firstDownload.copy(downloadedBytes = 65, updatedAtEpochMs = 3L)
        val nextRevision = cache.updateDownloads(listOf(progressUpdate))
        assertEquals(firstRevision, nextRevision)

        val nextSections = cache.sectionsFor(savedSections, savedItems, nextRevision) { null }
        assertSame(firstSections, nextSections)
        val nextProjection = cache.project(nextSections)
        assertSame(firstProjection.completedSections, nextProjection.completedSections)
        assertEquals(0.65f, nextProjection.activeEntries.single().activeCard.progressFraction)
    }

    @Test
    fun completionChangesActiveMembershipWithoutRebuildingTitleSections() {
        val cache = DownloadedLibraryProjectionCache()
        val show = item("show", "series")
        val savedSections = emptyList<LibrarySection>()
        val savedItems = listOf(show)
        val activeDownload = episode(
            id = "episode-one",
            show = "show",
            season = 1,
            number = 1,
            status = DownloadStatus.Downloading,
            bytes = 95,
            total = 100,
        )

        val revision = cache.updateDownloads(listOf(activeDownload))
        val sections = cache.sectionsFor(savedSections, savedItems, revision) { null }
        assertEquals(listOf("show"), cache.project(sections).activeEntries.map { it.libraryItem.id })

        val completedDownload = activeDownload.copy(
            status = DownloadStatus.Completed,
            downloadedBytes = 100,
            updatedAtEpochMs = 4L,
        )
        val completedRevision = cache.updateDownloads(listOf(completedDownload))
        assertEquals(revision, completedRevision)
        val completedSections = cache.sectionsFor(savedSections, savedItems, completedRevision) { null }
        assertSame(sections, completedSections)

        val projection = cache.project(completedSections)
        assertTrue(projection.activeEntries.isEmpty())
        assertEquals(listOf("show"), projection.completedSections.flatMap { it.items }.map { it.id })
    }

    @Test
    fun downloadedTitleMetadataChangesInvalidateTheSectionProjection() {
        val cache = DownloadedLibraryProjectionCache()
        val savedSections = emptyList<LibrarySection>()
        val savedItems = emptyList<LibraryItem>()
        val original = movieDownload("movie-one", "movie", DownloadStatus.Completed)
        val firstRevision = cache.updateDownloads(listOf(original))
        val first = cache.sectionsFor(savedSections, savedItems, firstRevision) { null }

        val renamed = original.copy(title = "Updated movie title")
        val nextRevision = cache.updateDownloads(listOf(renamed))
        assertTrue(nextRevision > firstRevision)
        val next = cache.sectionsFor(savedSections, savedItems, nextRevision) { null }
        assertFalse(first === next)
        assertEquals("Updated movie title", next.single().items.single().name)
    }


    private fun item(id: String, type: String = "movie") =
        LibraryItem(id = id, type = type, name = id, savedAtEpochMs = 1L)

    private fun episode(
        id: String, show: String, season: Int, number: Int, status: DownloadStatus,
        bytes: Long = 0L, total: Long? = null,
    ) = DownloadItem(
        id = id, contentType = "video", parentMetaId = show, parentMetaType = "series",
        videoId = "$season:$number", title = show, seasonNumber = season, episodeNumber = number,
        streamTitle = "stream", providerName = "provider", sourceUrl = "https://example.invalid/$id",
        fileName = "$id.mp4", status = status, downloadedBytes = bytes, totalBytes = total,
        createdAtEpochMs = 1L, updatedAtEpochMs = 2L,
    )

    private fun movieDownload(id: String, movie: String, status: DownloadStatus) = DownloadItem(
        id = id, contentType = "video", parentMetaId = movie, parentMetaType = "movie",
        videoId = movie, title = movie, streamTitle = "stream", providerName = "provider",
        sourceUrl = "https://example.invalid/$id", fileName = "$id.mp4", status = status,
        createdAtEpochMs = 1L, updatedAtEpochMs = 2L,
    )

    @Test
    fun activeDownloadCustomPosterRetainsTheOriginalAsItsErrorFallback() {
        val download = ActiveDownloadCard(
            title = "Fight Club",
            poster = "https://images.example/original.jpg",
            isShow = false,
            contentId = "tt0137523",
            status = DownloadStatus.Downloading,
            progressFraction = 0.4f,
            segmentProgresses = listOf(0.4f),
        )

        val artwork = activeDownloadPosterImageUrls(
            item = download,
            pattern = "https://images.example/custom/{imdb_id}.jpg",
        )

        assertEquals("https://images.example/custom/tt0137523.jpg", artwork.primaryUrl)
        assertEquals("https://images.example/original.jpg", artwork.fallbackUrl)
    }

    @Test
    fun activeDownloadWithoutAResolvedCustomPosterUsesOriginalArtworkDirectly() {
        val download = ActiveDownloadCard(
            title = "Arrival",
            poster = "https://images.example/arrival.jpg",
            isShow = false,
            contentId = "tt2543164",
            status = DownloadStatus.Queued,
            progressFraction = 0f,
            segmentProgresses = listOf(0f),
        )

        val artwork = activeDownloadPosterImageUrls(download, pattern = "")

        assertEquals("https://images.example/arrival.jpg", artwork.primaryUrl)
        assertEquals(null, artwork.fallbackUrl)
    }
}
