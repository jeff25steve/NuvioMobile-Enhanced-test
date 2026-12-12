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

    actual fun load(): String? {
        val key = ProfileScopedKey.of(connectionsKey)
        ServerStorage.read(key)?.let { encryptedPayload ->
            legacyPreferences?.let { preferences ->
                if (preferences.contains(key)) {
                    check(preferences.edit().remove(key).commit()) {
                        "Unable to remove legacy plaintext WebDAV credentials"
                    }
                }
            }
            return encryptedPayload
        }

        // One-time migration from the old plaintext preferences file. Never delete the
        // legacy value until the encrypted write has been committed successfully.
        val legacyPayload = legacyPreferences?.getString(key, null) ?: return null
        ServerStorage.write(key, legacyPayload)
        check(legacyPreferences?.edit()?.remove(key)?.commit() == true) {
            "Unable to remove legacy plaintext WebDAV credentials"
        }
        return legacyPayload
    }

    actual fun save(payload: String) {
        val key = ProfileScopedKey.of(connectionsKey)
        ServerStorage.write(key, payload)
        check(legacyPreferences?.edit()?.remove(key)?.commit() == true) {
            "Unable to remove legacy plaintext WebDAV credentials"
        }
    }
}
