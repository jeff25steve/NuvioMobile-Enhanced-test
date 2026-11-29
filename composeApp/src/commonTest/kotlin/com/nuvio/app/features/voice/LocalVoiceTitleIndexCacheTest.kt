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
    fun switchingProfilesNeverReturnsThePreviousProfilesCandidates() {
        val cache = LocalVoiceTitleIndexCache<String>()
        val first = cache.getOrBuild(LocalVoiceTitleIndexRevision(1, "user-a|profile-a|1", 1, 1, 1, 1)) {
            listOf("Profile one")
        }
        val second = cache.getOrBuild(LocalVoiceTitleIndexRevision(2, "user-b|profile-b|2", 1, 1, 1, 1)) {
            listOf("Profile two")
        }

        assertEquals(listOf("Profile one"), first)
        assertEquals(listOf("Profile two"), second)
    }
}
