package com.nuvio.app.features.cloud

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.servers.ServerStorage
import platform.Foundation.NSUserDefaults

internal actual object WebDavStorage {
    private const val connectionsKey = "webdav_connections"

    private fun removeLegacyEntries(profileKey: String) {
        val defaults = NSUserDefaults.standardUserDefaults
        defaults.removeObjectForKey(profileKey)
        defaults.removeObjectForKey(connectionsKey)
        check(
            defaults.objectForKey(profileKey) == null &&
                defaults.objectForKey(connectionsKey) == null,
        ) {
            "Unable to remove legacy plaintext WebDAV credentials"
        }
    }

    actual fun load(profileId: Int): String? {
        val key = ProfileScopedKey.of(connectionsKey, profileId)
        ServerStorage.read(key)?.let { encryptedPayload ->
            removeLegacyEntries(key)
            return encryptedPayload
        }

        // Older versions wrote the unscoped key into UserDefaults; support both it and
        // the profile-suffixed transitional key before deleting either plaintext copy.
        val defaults = NSUserDefaults.standardUserDefaults
        val legacyPayload = defaults.stringForKey(key) ?: defaults.stringForKey(connectionsKey) ?: return null
        ServerStorage.write(key, legacyPayload)
        removeLegacyEntries(key)
        return legacyPayload
    }

    actual fun save(payload: String, profileId: Int) {
        val key = ProfileScopedKey.of(connectionsKey, profileId)
        ServerStorage.write(key, payload)
        removeLegacyEntries(key)
    }
}
