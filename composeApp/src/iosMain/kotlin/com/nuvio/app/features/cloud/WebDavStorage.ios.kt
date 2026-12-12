package com.nuvio.app.features.cloud

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.servers.ServerStorage
import platform.Foundation.NSUserDefaults

internal actual object WebDavStorage {
    private const val connectionsKey = "webdav_connections"

    actual fun load(): String? {
        val key = ProfileScopedKey.of(connectionsKey)
        ServerStorage.read(key)?.let { encryptedPayload ->
            NSUserDefaults.standardUserDefaults.removeObjectForKey(key)
            return encryptedPayload
        }

        // Migrate old UserDefaults data into the existing Keychain-backed store.
        val legacyPayload = NSUserDefaults.standardUserDefaults.stringForKey(key) ?: return null
        ServerStorage.write(key, legacyPayload)
        NSUserDefaults.standardUserDefaults.removeObjectForKey(key)
        return legacyPayload
    }

    actual fun save(payload: String) {
        val key = ProfileScopedKey.of(connectionsKey)
        ServerStorage.write(key, payload)
        NSUserDefaults.standardUserDefaults.removeObjectForKey(key)
    }
}
