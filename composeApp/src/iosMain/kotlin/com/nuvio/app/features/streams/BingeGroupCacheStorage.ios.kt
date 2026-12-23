package com.nuvio.app.features.streams

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.profiles.ProfileRepository
import platform.Foundation.NSUserDefaults

actual object BingeGroupCacheStorage {
    actual fun load(hashedKey: String): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(hashedKey))

    actual fun update(changes: Map<String, String?>) {
        val defaults = NSUserDefaults.standardUserDefaults
        val profileId = ProfileRepository.activeProfileId
        changes.forEach { (key, value) ->
            val scopedKey = ProfileScopedKey.of(key, profileId)
            if (value == null) defaults.removeObjectForKey(scopedKey) else defaults.setObject(value, forKey = scopedKey)
        }
    }
}
