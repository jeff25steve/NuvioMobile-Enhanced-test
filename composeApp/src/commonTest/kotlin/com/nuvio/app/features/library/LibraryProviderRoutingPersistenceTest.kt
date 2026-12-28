package com.nuvio.app.features.library

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.library.sync.LibraryDeltaEvent
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.toDetailRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryProviderRoutingPersistenceTest {
    private val meta = MetaDetails(id = "tmdb:123", type = "movie", name = "Fixture")
    private val pinned = meta.toLibraryItem(
        savedAtEpochMs = 30L,
        preferredMetaProviderKey = "voice-provider",
        catalogMetaProviderKey = "catalog-provider",
    )

    @Test
    fun savedProviderKeysSurviveLocalStorageAndReopenAsSeparateRouteFields() {
        val state = loadedState()
        val saved = state.toggle(pinned)
        assertTrue(saved.isSaved)
        val restored = LibraryStoragePayloadCodec.decode(LibraryStoragePayloadCodec.encode(saved.snapshot)).items.single()

        assertRoutePins(restored, "voice-provider", "catalog-provider")
    }

    @Test
    fun localStatusUpdateWithoutProviderKeysKeepsPreviouslySavedRouting() {
        val state = loadedState(listOf(pinned))
        val statusUpdate = meta.toLibraryItem(savedAtEpochMs = 40L).copy(
            status = TrackingListStatus.WATCHING,
            statusUpdatedAt = 40L,
        )
        val updated = state.upsert(statusUpdate).items.single()

        assertEquals(TrackingListStatus.WATCHING, updated.status)
        assertEquals(40L, updated.statusUpdatedAt)
        assertRoutePins(updated, "voice-provider", "catalog-provider")

        val explicitReplacement = state.upsert(statusUpdate.copy(
            preferredMetaProviderKey = "new-voice-provider",
        )).items.single()
        assertRoutePins(explicitReplacement, "new-voice-provider", "catalog-provider")
    }

    @Test
    fun remoteSnapshotUpdatesMetadataAndStatusButKeepsLocalRouting() {
        val state = loadedState(listOf(pinned))
        val remote = meta.toLibraryItem(savedAtEpochMs = 50L).copy(
            name = "Remote title",
            status = TrackingListStatus.WATCHING,
            statusUpdatedAt = 50L,
        )
        val merged = assertNotNull(state.applyServerItems(state.snapshot(), listOf(remote))).snapshot
        val updated = merged.items.single()
        assertEquals("Remote title", updated.name)
        assertEquals(TrackingListStatus.WATCHING, updated.status)
        assertTrue(merged.pendingUpsertKeys.isEmpty())
        assertRoutePins(updated, "voice-provider", "catalog-provider")
    }

    @Test
    fun remoteDeltaKeepsRoutingForExistingItemButNotAfterDeleteAndReadd() {
        val state = loadedState(listOf(pinned))
        val token = state.snapshot().token
        val remote = meta.toLibraryItem(savedAtEpochMs = 50L).copy(name = "Updated title")
        val first = assertNotNull(state.applyDeltaEvents(token, listOf(LibraryDeltaEvent(1L, "upsert", remote))))
        assertEquals("Updated title", first.items.single().name)
        assertRoutePins(first.items.single(), "voice-provider", "catalog-provider")

        val readded = assertNotNull(state.applyDeltaEvents(token, listOf(
            LibraryDeltaEvent(2L, "delete", remote),
            LibraryDeltaEvent(3L, "upsert", remote),
        )))
        assertRoutePins(readded.items.single(), null, null)
        assertEquals(3L, readded.deltaCursorEventId)
    }

    @Test
    fun aDifferentContentTypeOrProfileCannotInheritSavedRouting() {
        val state = loadedState(listOf(pinned))
        val oldToken = state.snapshot().token
        val anotherType = meta.toLibraryItem(savedAtEpochMs = 50L).copy(type = "series")
        val snapshot = assertNotNull(state.applyServerItems(state.snapshot(), listOf(anotherType))).snapshot
        assertRoutePins(snapshot.items.single(), null, null)

        val next = state.beginProfileLoad(2).snapshot.token
        assertNotNull(state.completeProfileLoad(next, activeProfileId = 2, items = emptyList()))
        val otherProfileItem = state.upsert(meta.toLibraryItem(savedAtEpochMs = 60L)).items.single()
        assertRoutePins(otherProfileItem, null, null)
        assertNull(state.applyDeltaEvents(oldToken, listOf(LibraryDeltaEvent(1L, "upsert", pinned))))
        assertRoutePins(state.snapshot().items.single(), null, null)
    }

    private fun loadedState(items: List<LibraryItem> = emptyList()): LibraryLocalState = LibraryLocalState().also { state ->
        val token = state.beginProfileLoad(1).snapshot.token
        assertNotNull(state.completeProfileLoad(token, activeProfileId = 1, items = items))
    }

    private fun assertRoutePins(item: LibraryItem, preferred: String?, catalog: String?) {
        val route = item.toMetaPreview().toDetailRoute()
        assertEquals(preferred, item.preferredMetaProviderKey)
        assertEquals(catalog, item.catalogMetaProviderKey)
        assertEquals(preferred, route.preferredMetaProviderKey)
        assertEquals(catalog, route.catalogMetaProviderKey)
    }
}
