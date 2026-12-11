package com.nuvio.app.features.streams

import com.nuvio.app.core.storage.ProfileScopedKey

internal fun streamLinkCacheStorageKey(hashedKey: String, profileId: Int): String =
    ProfileScopedKey.of(hashedKey, profileId)

internal expect object StreamLinkCacheStorage {
    fun loadEntry(hashedKey: String): String?
    fun saveEntry(hashedKey: String, payload: String)
    fun removeEntry(hashedKey: String)
    fun loadEntryForProfile(hashedKey: String, profileId: Int): String?
    fun saveEntryForProfile(hashedKey: String, payload: String, profileId: Int)
}
