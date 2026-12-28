package com.nuvio.app.features.library

import com.nuvio.app.features.library.sync.LibraryDeltaEvent
import com.nuvio.app.features.library.sync.LibrarySyncKey

internal data class LibrarySnapshotReconciliation(
    val itemsByKey: MutableMap<String, LibraryItem>,
    val pendingUpsertKeysByKey: MutableMap<String, LibrarySyncKey>,
    val pendingDeleteKeysByKey: MutableMap<String, LibrarySyncKey>,
    val preservedLocalItems: Boolean,
)

internal data class LibraryDeltaReconciliation(
    val itemsByKey: MutableMap<String, LibraryItem>,
    val changed: Boolean,
    val cursorEventId: Long,
    val hasUnsupportedOperation: Boolean = false,
)

internal fun reconcileLibrarySnapshot(
    serverItems: Collection<LibraryItem>,
    localItemsByKey: Map<String, LibraryItem>,
    pendingUpsertKeysByKey: Map<String, LibrarySyncKey>,
    pendingDeleteKeysByKey: Map<String, LibrarySyncKey>,
): LibrarySnapshotReconciliation {
    val serverItemsByKey = serverItems.associateTo(mutableMapOf()) { item ->
        val key = libraryItemKey(item.id, item.type)
        key to item.withPreservedLocalFields(localItemsByKey[key])
    }
    val pendingUpserts = pendingUpsertKeysByKey.toMutableMap()
    val pendingDeletes = pendingDeleteKeysByKey.toMutableMap()
    pendingDeletes.keys.forEach(serverItemsByKey::remove)
    pendingUpserts.keys.forEach { key ->
        localItemsByKey[key]?.let { item -> serverItemsByKey[key] = item.withNewerStatusFrom(serverItemsByKey[key]) }
    }

    return LibrarySnapshotReconciliation(
        itemsByKey = serverItemsByKey,
        pendingUpsertKeysByKey = pendingUpserts,
        pendingDeleteKeysByKey = pendingDeletes,
        preservedLocalItems = pendingUpserts.isNotEmpty() || pendingDeletes.isNotEmpty(),
    )
}

internal fun reconcileLibraryDelta(
    events: Collection<LibraryDeltaEvent>,
    currentItemsByKey: Map<String, LibraryItem>,
    pendingUpsertKeysByKey: Map<String, LibrarySyncKey>,
    pendingDeleteKeysByKey: Map<String, LibrarySyncKey>,
    currentCursorEventId: Long,
): LibraryDeltaReconciliation {
    val items = currentItemsByKey.toMutableMap()
    var lastAppliedEventId = currentCursorEventId
    var unsupportedOperation = false
    val orderedEvents = events.sortedBy(LibraryDeltaEvent::eventId)

    for (event in orderedEvents) {
        if (event.eventId <= currentCursorEventId) continue
        val operation = event.operation.trim().lowercase()
        if (operation != "upsert" && operation != "delete") {
            unsupportedOperation = true
            break
        }

        val key = libraryItemKey(event.item.id, event.item.type)
        if (key !in pendingUpsertKeysByKey && key !in pendingDeleteKeysByKey) {
            when (operation) {
                "upsert" -> items[key] = event.item.withPreservedLocalFields(items[key])
                "delete" -> items.remove(key)
            }
        }
        // A locally conflicted event is safely reconciled against the outbox and can be
        // acknowledged. An unknown operation cannot be acknowledged without losing data.
        lastAppliedEventId = event.eventId
    }

    return LibraryDeltaReconciliation(
        itemsByKey = items,
        changed = items != currentItemsByKey,
        cursorEventId = lastAppliedEventId,
        hasUnsupportedOperation = unsupportedOperation,
    )
}

private fun LibraryItem.withPreservedLocalFields(localItem: LibraryItem?): LibraryItem {
    val item = withPreservedLocalProviderKeys(localItem)
    return if (status == null && localItem?.status != null) {
        item.copy(status = localItem.status, statusUpdatedAt = localItem.statusUpdatedAt)
    } else {
        item
    }
}

private fun LibraryItem.withNewerStatusFrom(remoteItem: LibraryItem?): LibraryItem {
    val remoteStatus = remoteItem?.status ?: return this
    return if (remoteItem.statusUpdatedAt > statusUpdatedAt) {
        copy(status = remoteStatus, statusUpdatedAt = remoteItem.statusUpdatedAt)
    } else {
        this
    }
}
