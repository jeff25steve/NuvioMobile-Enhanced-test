package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals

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
            listOf("arrival-a", "arrival-z", "quiet", "matrix"),
            sorted.map { it.id },
        )
        assertEquals("Arrival", sorted.first().title)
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
