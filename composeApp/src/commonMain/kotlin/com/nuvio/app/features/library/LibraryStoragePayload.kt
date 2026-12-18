package com.nuvio.app.features.library

import com.nuvio.app.features.library.sync.LibrarySyncKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

@Serializable
internal data class StoredLibraryPayload(
    val items: List<LibraryItem> = emptyList(),
    val deltaCursorEventId: Long = 0L,
    val deltaInitialized: Boolean = false,
    val pendingUpsertKeys: List<LibrarySyncKey> = emptyList(),
    val pendingDeleteKeys: List<LibrarySyncKey> = emptyList(),
    val contentRevision: Long = 0L,
    val snapshotVersion: Int = 0,
)


private fun libraryPayloadFingerprint(payload: String): Long {
    // FNV-1a 64-bit: deterministic across app runs and materially reduces collision risk versus
    // String.hashCode() when a legacy or not-yet-loaded Library has no persisted revision cache.
    var hash = -3750763034362895579L
    payload.forEach { character ->
        hash = (hash xor character.code.toLong()) * 1099511628211L
    }
    return hash
}

/**
 * Caches the revision used by voice indexing without parsing the persisted JSON on each warm
 * activation. A first cold read fingerprints the raw payload; LibraryRepository updates the
 * cache with LibraryLocalSnapshot.contentRevision after every successful save.
 */
internal class LibraryPayloadFingerprintCache(
    private val fingerprint: (String) -> Long = ::libraryPayloadFingerprint,
    maxEntries: Int = 16,
) {
    private val lock = SynchronizedObject()
    private val revisions = linkedMapOf<Int, Long>()
    private val entryLimit = maxEntries.coerceAtLeast(1)

    fun getOrFingerprint(profileId: Int, payload: String): Long = synchronized(lock) {
        revisions[profileId] ?: fingerprint(payload).also { revision ->
            rememberLocked(profileId, revision)
        }
    }

    fun cachedRevision(profileId: Int): Long? = synchronized(lock) {
        revisions[profileId]
    }

    fun rememberRevision(profileId: Int, revision: Long) = synchronized(lock) {
        rememberLocked(profileId, revision)
    }

    fun clear() = synchronized(lock) {
        revisions.clear()
    }

    private fun rememberLocked(profileId: Int, revision: Long) {
        revisions[profileId] = revision
        while (revisions.size > entryLimit) {
            val oldestProfile = revisions.keys.firstOrNull() ?: break
            revisions.remove(oldestProfile)
        }
    }
}

internal object LibraryStorageRevisionCache {
    private val cache = LibraryPayloadFingerprintCache()

    fun getOrFingerprint(profileId: Int, payload: String): Long =
        cache.getOrFingerprint(profileId, payload)

    fun cachedRevision(profileId: Int): Long? = cache.cachedRevision(profileId)

    fun rememberRevision(profileId: Int, revision: Long) =
        cache.rememberRevision(profileId, revision)

    fun clear() = cache.clear()
}

internal data class LibraryPayloadDecodeResult(
    val payload: StoredLibraryPayload?,
    val error: Throwable? = null,
) {
    val isValid: Boolean get() = payload != null && error == null
}

internal object LibraryStoragePayloadCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun decodeResult(payload: String): LibraryPayloadDecodeResult {
        if (payload.isBlank()) return LibraryPayloadDecodeResult(StoredLibraryPayload())
        return try {
            LibraryPayloadDecodeResult(json.decodeFromString<StoredLibraryPayload>(payload))
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            LibraryPayloadDecodeResult(payload = null, error = error)
        }
    }

    /** Legacy convenience for non-recovery consumers; new loading paths must inspect decodeResult. */
    fun decode(payload: String): StoredLibraryPayload =
        decodeResult(payload).payload ?: StoredLibraryPayload()

    /**
     * Read the small persisted revision without materializing LibraryItem objects.
     * Older payloads have no revision and return null so callers can use a one-time legacy hash.
     */
    fun contentRevision(payload: String): Long? = runCatching {
        val root = json.parseToJsonElement(payload) as? kotlinx.serialization.json.JsonObject ?: return null
        root["contentRevision"]?.jsonPrimitive?.longOrNull
    }.getOrNull()

    fun encode(snapshot: LibraryLocalSnapshot): String =
        json.encodeToString(
            StoredLibraryPayload(
                items = snapshot.items.sortedByDescending(LibraryItem::savedAtEpochMs),
                deltaCursorEventId = snapshot.deltaCursorEventId,
                deltaInitialized = snapshot.deltaInitialized,
                pendingUpsertKeys = snapshot.pendingUpsertKeys,
                pendingDeleteKeys = snapshot.pendingDeleteKeys,
                contentRevision = snapshot.contentRevision,
                snapshotVersion = snapshot.snapshotVersion,
            ),
        )
}
