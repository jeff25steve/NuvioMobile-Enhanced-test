package com.nuvio.app.features.library

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingLibraryTabKind
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.tracking.TrackingProviderId
import kotlinx.coroutines.Job
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class LibraryRepositoryTest {

    @Test
    fun `meta preview mapping preserves exact type and poster shape`() {
        val item = LibraryItem(
            id = "tt1",
            type = "anime-series",
            name = "Title",
            poster = "poster",
            banner = "banner",
            logo = "logo",
            description = "desc",
            releaseInfo = "2024",
            imdbRating = "8.4",
            genres = listOf("Drama"),
            posterShape = PosterShape.Poster,
            savedAtEpochMs = 1L,
        )

        val preview = item.toMetaPreview()

        assertEquals("anime-series", preview.type)
        assertEquals(PosterShape.Poster, preview.posterShape)
        assertEquals("banner", preview.banner)
    }

    @Test
    fun `metadata mappings keep imdb ids for Trakt-compatible sync`() {
        val previewItem = MetaPreview(
            id = "tt1234567",
            type = "movie",
            name = "Movie",
        ).toLibraryItem(savedAtEpochMs = 1L)
        val detailsItem = MetaDetails(
            id = "tt7654321",
            type = "series",
            name = "Show",
        ).toLibraryItem(savedAtEpochMs = 2L)
        val tmdbOnlyItem = MetaPreview(
            id = "tmdb:42",
            type = "movie",
            name = "TMDB",
        ).toLibraryItem(savedAtEpochMs = 3L)

        assertEquals("tt1234567", previewItem.imdbId)
        assertEquals("tt7654321", detailsItem.imdbId)
        assertEquals(null, tmdbOnlyItem.imdbId)
    }

    @Test
    fun `library tabs list the local statuses before Trakt tabs`() {
        val traktTab = TrackingLibraryTab(
            key = "trakt:watchlist",
            title = "Watchlist",
            providerId = TrackingProviderId.TRAKT,
            kind = TrackingLibraryTabKind.WATCHLIST,
        )

        val tabs = libraryTabsWithLocal(listOf(traktTab))

        assertEquals(
            listOf(
                "local:status:watching",
                "local:status:plantowatch",
                "local:status:hold",
                "local:status:completed",
                "local:status:dropped",
                "trakt:watchlist",
            ),
            tabs.map { it.key },
        )
        assertEquals("Plan to Watch", tabs[1].title)
        assertTrue(tabs.take(5).all { tab -> tab.providerId == null && tab.selectionGroup == tabs.first().selectionGroup })
    }

    @Test
    fun `library membership marks the local status before Trakt membership`() {
        val membership = libraryMembershipWithLocal(
            localStatus = TrackingListStatus.ON_HOLD,
            providerMembership = mapOf("trakt:watchlist" to false),
        )

        assertEquals(
            listOf(
                "local:status:watching" to false,
                "local:status:plantowatch" to false,
                "local:status:hold" to true,
                "local:status:completed" to false,
                "local:status:dropped" to false,
                "trakt:watchlist" to false,
            ),
            membership.toList(),
        )
    }

    @Test
    fun `metadata-only snapshot revision reuses the item list instance`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        val loaded = assertNotNull(
            state.completeProfileLoad(
                token = token,
                activeProfileId = 1,
                items = listOf(libraryItem(id = "saved", savedAtEpochMs = 1L)),
            ),
        )

        val afterPushCompletion = assertNotNull(state.markPushCompleted(loaded))
        assertSame(loaded.items, afterPushCompletion.items)

        val afterContentChange = state.upsert(libraryItem(id = "new", savedAtEpochMs = 2L))
        assertNotSame(afterPushCompletion.items, afterContentChange.items)
    }

    @Test
    fun `local library projection is reused until content revision changes`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        val loaded = assertNotNull(
            state.completeProfileLoad(
                token = token,
                activeProfileId = 1,
                items = listOf(
                    libraryItem(id = "older", savedAtEpochMs = 1L),
                    libraryItem(id = "newer", savedAtEpochMs = 2L),
                ),
            ),
        )
        val cache = LibraryContentProjectionCache()
        var buildCount = 0

        fun buildProjection(items: List<LibraryItem>): LibraryContentProjection {
            buildCount += 1
            val sortedItems = items.sortedByDescending { it.savedAtEpochMs }
            val sections = sortedItems
                .groupBy { it.type }
                .map { (type, typeItems) ->
                    LibrarySection(type, type.toLibraryDisplayTitle(), typeItems)
                }
                .sortedBy { it.displayTitle }
            return LibraryContentProjection(sortedItems, sections)
        }

        val first = cache.getOrCreate(loaded, ::buildProjection)
        val metadataOnly = assertNotNull(state.markPushCompleted(loaded))
        val second = cache.getOrCreate(metadataOnly, ::buildProjection)

        assertSame(first, second)
        assertEquals(1, buildCount)
        assertEquals(listOf("newer", "older"), second.items.map { it.id })

        val changed = state.upsert(libraryItem(id = "newest", savedAtEpochMs = 3L))
        val third = cache.getOrCreate(changed, ::buildProjection)

        assertNotSame(second, third)
        assertEquals(2, buildCount)
        assertEquals(listOf("newest", "newer", "older"), third.items.map { it.id })
    }

    @Test
    fun `local snapshot remains attached to its profile after replacement`() {
        val state = LibraryLocalState()
        val profileOneLoad = state.beginProfileLoad(profileId = 1).snapshot
        assertFalse(profileOneLoad.hasLoaded)
        assertTrue(profileOneLoad.isLoading)

        val profileOneSnapshot = assertNotNull(
            state.completeProfileLoad(
                token = profileOneLoad.token,
                activeProfileId = 1,
                items = listOf(libraryItem(id = "profile-one", savedAtEpochMs = 1L)),
            ),
        )
        assertTrue(profileOneSnapshot.hasLoaded)
        assertFalse(profileOneSnapshot.isLoading)

        val profileTwoToken = state.beginProfileLoad(profileId = 2).snapshot.token
        state.completeProfileLoad(
            token = profileTwoToken,
            activeProfileId = 2,
            items = listOf(libraryItem(id = "profile-two", savedAtEpochMs = 2L)),
        )
        val profileTwoSnapshot = state.snapshot()

        assertEquals(1, profileOneSnapshot.token.profileId)
        assertEquals(listOf("profile-one"), profileOneSnapshot.items.map { it.id })
        assertEquals(2, profileTwoSnapshot.token.profileId)
        assertEquals(listOf("profile-two"), profileTwoSnapshot.items.map { it.id })
    }

    @Test
    fun `stale profile load cannot replace current profile items`() {
        val state = LibraryLocalState()
        val staleToken = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = staleToken,
            activeProfileId = 1,
            items = listOf(libraryItem(id = "old", savedAtEpochMs = 1L)),
        )
        val staleSnapshot = state.snapshot()

        val currentToken = state.beginProfileLoad(profileId = 2).snapshot.token
        state.completeProfileLoad(
            token = currentToken,
            activeProfileId = 2,
            items = listOf(libraryItem(id = "current", savedAtEpochMs = 2L)),
        )

        val staleCommit = state.completeProfileLoad(
            token = staleToken,
            activeProfileId = 1,
            items = listOf(libraryItem(id = "stale", savedAtEpochMs = 3L)),
        )

        assertNull(staleCommit)
        var stalePersistenceAccepted = false
        assertFalse(
            state.runIfContentCurrent(staleSnapshot) {
                stalePersistenceAccepted = true
            },
        )
        assertFalse(stalePersistenceAccepted)
        assertEquals(2, state.snapshot().token.profileId)
        assertEquals(listOf("current"), state.snapshot().items.map { it.id })
    }

    @Test
    fun `stale publication revision is rejected after same profile mutation`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = listOf(libraryItem(id = "first", savedAtEpochMs = 1L)),
        )
        val staleSnapshot = state.snapshot()
        state.upsert(libraryItem(id = "second", savedAtEpochMs = 2L))

        var committed = false
        val accepted = state.runIfCurrent(staleSnapshot) {
            committed = true
        }

        assertFalse(accepted)
        assertFalse(committed)
        assertEquals(setOf("first", "second"), state.snapshot().items.map { it.id }.toSet())
    }

    @Test
    fun `pull lifecycle does not invalidate pending local push`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = emptyList(),
        )
        val localSnapshot = state.upsert(libraryItem(id = "local", savedAtEpochMs = 1L))

        state.markPullStarted(token)

        assertTrue(state.isContentCurrent(localSnapshot))
    }

    @Test
    fun `server pull preserves local items awaiting push`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = listOf(libraryItem(id = "remote-old", savedAtEpochMs = 1L)),
        )
        state.upsert(libraryItem(id = "local-new", savedAtEpochMs = 2L))
        val pullSnapshot = assertNotNull(state.markPullStarted(token))

        val result = assertNotNull(
            state.applyServerItems(
                pullSnapshot = pullSnapshot,
                serverItems = listOf(libraryItem(id = "remote-old", savedAtEpochMs = 1L)),
            ),
        )

        assertTrue(result.preservedLocalItems)
        assertEquals(
            setOf("remote-old", "local-new"),
            result.snapshot.items.map { it.id }.toSet(),
        )
    }

    @Test
    fun `server pull preserves a local mutation made while pulling`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = listOf(libraryItem(id = "remote-old", savedAtEpochMs = 1L)),
        )
        val pullSnapshot = assertNotNull(state.markPullStarted(token))
        state.upsert(libraryItem(id = "local-new", savedAtEpochMs = 2L))

        val result = assertNotNull(
            state.applyServerItems(
                pullSnapshot = pullSnapshot,
                serverItems = listOf(libraryItem(id = "remote-old", savedAtEpochMs = 1L)),
            ),
        )

        assertTrue(result.preservedLocalItems)
        assertEquals(
            setOf("remote-old", "local-new"),
            result.snapshot.items.map { it.id }.toSet(),
        )
    }

    @Test
    fun `server pull applies after local push completes`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = listOf(libraryItem(id = "remote-old", savedAtEpochMs = 1L)),
        )
        val localSnapshot = state.upsert(libraryItem(id = "local-new", savedAtEpochMs = 2L))
        state.markPushCompleted(localSnapshot)
        val pullSnapshot = assertNotNull(state.markPullStarted(token))

        val result = assertNotNull(
            state.applyServerItems(
                pullSnapshot = pullSnapshot,
                serverItems = listOf(libraryItem(id = "remote-new", savedAtEpochMs = 3L)),
            ),
        )

        assertFalse(result.preservedLocalItems)
        assertEquals(listOf("remote-new"), result.snapshot.items.map { it.id })
    }

    @Test
    fun `same snapshot upload is recognized and old completion cannot clear a newer job`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(token, 1, emptyList())
        val firstSnapshot = state.upsert(libraryItem("first", 1L))
        val firstJob = Job()

        assertFalse(state.hasActivePushJob(firstSnapshot))
        assertTrue(state.installPushJob(firstSnapshot, firstJob).installed)
        assertTrue(state.hasActivePushJob(firstSnapshot))

        val secondSnapshot = state.upsert(libraryItem("second", 2L))
        assertFalse(state.hasActivePushJob(firstSnapshot))
        assertFalse(state.hasActivePushJob(secondSnapshot))

        val secondJob = Job()
        val install = state.installPushJob(secondSnapshot, secondJob)
        assertTrue(install.installed)
        assertSame(firstJob, install.detachedPushJob)
        assertTrue(state.hasActivePushJob(secondSnapshot))

        firstJob.cancel()
        state.clearPushJob(firstJob)
        assertTrue(state.hasActivePushJob(secondSnapshot))

        secondJob.cancel()
        state.clearPushJob(secondJob)
        assertFalse(state.hasActivePushJob(secondSnapshot))
    }

    @Test
    fun `removeById removes every matching type and records only those deletions`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = listOf(
                libraryItem(id = "shared", savedAtEpochMs = 1L),
                libraryItem(id = "shared", savedAtEpochMs = 2L).copy(type = "series"),
                libraryItem(id = "untouched", savedAtEpochMs = 3L),
            ),
        )
        state.upsert(libraryItem(id = "shared", savedAtEpochMs = 4L))
        state.upsert(libraryItem(id = "shared", savedAtEpochMs = 5L).copy(type = "series"))

        val mutation = state.removeById("shared")

        assertEquals(2, mutation.affectedCount)
        assertEquals(listOf("untouched"), mutation.snapshot.items.map { it.id })
        assertTrue(mutation.snapshot.pendingUpsertKeys.isEmpty())
        assertEquals(setOf("shared"), mutation.snapshot.pendingDeleteKeys.map { it.contentId }.toSet())
        assertEquals(setOf("movie", "series"), mutation.snapshot.pendingDeleteKeys.map { it.contentType }.toSet())
    }

    private fun libraryItem(id: String, savedAtEpochMs: Long): LibraryItem =
        LibraryItem(
            id = id,
            type = "movie",
            name = id,
            savedAtEpochMs = savedAtEpochMs,
        )
}
