package com.nuvio.app.features.voice

import kotlin.test.Test
import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.HomeUiState
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class LocalVoiceTitleIndexCacheTest {
    @Test
    fun unchangedSourceRevisionsReuseTheCachedCandidates() {
        val cache = LocalVoiceTitleIndexCache<String>()
        val revision = LocalVoiceTitleIndexRevision(
            profileIndex = 1,
            profileIdentity = "user-a|profile-a|1",
            homeSnapshotRevision = 10,
            libraryContentRevision = 20,
            downloadMetadataRevision = 30,
            offlineMetadataRevision = 40,
        )
        var buildCount = 0

        val first = cache.getOrBuild(revision) {
            buildCount += 1
            listOf("The Matrix")
        }
        val second = cache.getOrBuild(revision) {
            buildCount += 1
            listOf("unexpected rebuild")
        }

        assertEquals(listOf("The Matrix"), first)
        assertEquals(listOf("The Matrix"), second)
        assertEquals(1, buildCount)
    }

    @Test
    fun aChangeInAnyLocalSourceRevisionRebuildsTheCandidates() {
        val cache = LocalVoiceTitleIndexCache<String>()
        val base = LocalVoiceTitleIndexRevision(1, "user-a|profile-a|1", 10, 20, 30, 40)
        var buildCount = 0
        val revisions = listOf(
            base,
            base.copy(homeSnapshotRevision = 11),
            base.copy(libraryContentRevision = 21),
            base.copy(downloadMetadataRevision = 31),
            base.copy(offlineMetadataRevision = 41),
        )

        revisions.forEachIndexed { index, revision ->
            cache.getOrBuild(revision) {
                buildCount += 1
                listOf("revision-$index")
            }
        }

        assertEquals(5, buildCount)
    }

    @Test
    fun unchangedRevisionReusesTheSortedCandidateView() {
        val revision = LocalVoiceTitleIndexRevision(1, "user-a|profile-a|1", 10, 20, 30, 40)
        val sourceCache = LocalVoiceTitleIndexCache<String>()
        val sortedCache = LocalVoiceTitleIndexCache<String>()
        val sourceOrdered = sourceCache.getOrBuild(revision) {
            listOf("The Matrix", "Arrival", "Breaking Bad")
        }
        var sortCount = 0

        val first = sortedCache.getOrBuild(revision) {
            sortCount += 1
            sourceOrdered.sorted()
        }
        val second = sortedCache.getOrBuild(revision) {
            sortCount += 1
            listOf("unexpected")
        }

        assertEquals(listOf("Arrival", "Breaking Bad", "The Matrix"), first)
        assertEquals(first, second)
        assertEquals(1, sortCount)
    }

    @Test
    fun aChangeInLibraryRevisionInvalidatesTheSortedView() {
        val cache = LocalVoiceTitleIndexCache<String>()
        val firstRevision = LocalVoiceTitleIndexRevision(1, "user-a|profile-a|1", 10, 20, 30, 40)
        val secondRevision = firstRevision.copy(libraryContentRevision = 21)
        var buildCount = 0

        cache.getOrBuild(firstRevision) { buildCount += 1; listOf("Arrival") }
        cache.getOrBuild(secondRevision) { buildCount += 1; listOf("The Matrix") }

        assertEquals(2, buildCount)
    }

    @Test
    fun candidateSortUsesCachedCaseInsensitiveKeysAndStableTieBreakers() {
        val candidates = listOf(
            LocalTitleCandidate("matrix", "movie", "The Matrix"),
            LocalTitleCandidate("arrival-z", "movie", "arrival"),
            LocalTitleCandidate("quiet", "movie", "A Quiet Place"),
            LocalTitleCandidate("arrival-a", "movie", "Arrival"),
        )

        val sorted = sortLocalVoiceTitleCandidates(candidates)

        assertEquals(
            listOf("quiet", "arrival-a", "arrival-z", "matrix"),
            sorted.map { it.id },
        )
        assertEquals("Arrival", sorted[1].title)
    }

    @Test
    fun `currently visible Home poster is indexed before the snapshot is saved`() {
        val manifestUrl = "https://catalog.example/manifest.json"
        val state = HomeUiState(
            sections = listOf(
                HomeCatalogSection(
                    key = "popular",
                    title = "Popular",
                    subtitle = "Example Addon",
                    addonName = "Example Addon",
                    target = CatalogTarget.Addon(
                        manifestUrl = manifestUrl,
                        contentType = "movie",
                        catalogId = "popular",
                    ),
                    items = listOf(
                        MetaPreview(
                            id = "tt-brand-new-day",
                            type = "movie",
                            name = "Spider-Man: Brand New Day",
                            poster = "https://images.example/poster.jpg",
                            landscapePoster = "https://images.example/landscape.jpg",
                        ),
                    ),
                ),
            ),
        )

        val candidate = homeStateVoiceSearchCandidates(state).single()

        assertEquals("Spider-Man: Brand New Day", candidate.title)
        assertEquals("tt-brand-new-day", candidate.id)
        assertEquals(voiceSearchProviderKey(manifestUrl), candidate.preferredMetaProviderKey)
        assertEquals("https://images.example/poster.jpg", candidate.artworkUrl)
        assertEquals(
            listOf("https://images.example/landscape.jpg"),
            candidate.artworkFallbackUrls,
        )

        val heroCandidate = homeStateVoiceSearchCandidates(
            HomeUiState(
                heroItems = listOf(
                    MetaPreview(
                        id = "tt-home-hero",
                        type = "movie",
                        name = "Home Hero Title",
                        poster = "https://images.example/hero-poster.jpg",
                    ),
                ),
            ),
        ).single()
        assertEquals("Home Hero Title", heroCandidate.title)
        assertEquals("https://images.example/hero-poster.jpg", heroCandidate.artworkUrl)
    }

    @Test
    fun `unsaved live Home content changes the local voice index revision`() {
        val emptyHomeRevision = homeVoiceSearchContentRevision(HomeUiState())
        val visibleHomeRevision = homeVoiceSearchContentRevision(
            HomeUiState(
                heroItems = listOf(
                    MetaPreview(
                        id = "tt-brand-new-day",
                        type = "movie",
                        name = "Spider-Man: Brand New Day",
                    ),
                ),
            ),
        )

        assertNotEquals(emptyHomeRevision, visibleHomeRevision)
        assertEquals(
            visibleHomeRevision,
            homeVoiceSearchContentRevision(
                HomeUiState(
                    heroItems = listOf(
                        MetaPreview(
                            id = "tt-brand-new-day",
                            type = "movie",
                            name = "Spider-Man: Brand New Day",
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun switchingAccountsWithReusedProfileIndexNeverReturnsPreviousTitles() {
        val cache = LocalVoiceTitleIndexCache<String>()
        val first = cache.getOrBuild(LocalVoiceTitleIndexRevision(1, "user-a|profile-a|1", 1, 1, 1, 1)) {
            listOf("Account A")
        }
        val second = cache.getOrBuild(LocalVoiceTitleIndexRevision(1, "user-b|profile-a|1", 1, 1, 1, 1)) {
            listOf("Account B")
        }

        assertEquals(listOf("Account A"), first)
        assertEquals(listOf("Account B"), second)
    }
}
