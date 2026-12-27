package com.nuvio.app.features.cloud

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.servers.ServerStorage

internal actual object WebDavStorage {
    private const val preferencesName = "nuvio_webdav"
    private const val connectionsKey = "webdav_connections"

    private var legacyPreferences: SharedPreferences? = null

    fun initialize(context: Context) {
        legacyPreferences = context.applicationContext.getSharedPreferences(
            preferencesName,
            Context.MODE_PRIVATE,
        )
        // ServerStorage is initialized earlier in MainActivity and encrypts values with
        // AES-GCM using an Android Keystore-managed key.
    }

    private fun removeLegacyEntries(preferences: SharedPreferences, profileKey: String) {
        if (!preferences.contains(profileKey) && !preferences.contains(connectionsKey)) return
        check(preferences.edit().remove(profileKey).remove(connectionsKey).commit()) {
            "Unable to remove legacy plaintext WebDAV credentials"
        }
    }

    actual fun load(profileId: Int): String? {
        val key = ProfileScopedKey.of(connectionsKey, profileId)
        val preferences = legacyPreferences
        ServerStorage.read(key)?.let { encryptedPayload ->
            preferences?.let { removeLegacyEntries(it, key) }
            return encryptedPayload
        }

        // Older versions used the unscoped "webdav_connections" key. A previous
        // profile-scoped migration may also have left the suffixed key behind, so prefer
        // that value when both exist, then remove both plaintext forms after secure write.
        val legacyPayload = preferences?.let {
            it.getString(key, null) ?: it.getString(connectionsKey, null)
        } ?: return null
        ServerStorage.write(key, legacyPayload)
        preferences?.let { removeLegacyEntries(it, key) }
        return legacyPayload
    }

    actual fun save(payload: String, profileId: Int) {
        val key = ProfileScopedKey.of(connectionsKey, profileId)
        ServerStorage.write(key, payload)
        legacyPreferences?.let { removeLegacyEntries(it, key) }
    }
}
