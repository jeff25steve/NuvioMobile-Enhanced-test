package com.nuvio.app.features.streams

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.profiles.ProfileRepository

actual object BingeGroupCacheStorage {
    private const val preferencesName = "nuvio_binge_group_cache"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun load(hashedKey: String): String? =
        preferences?.getString(ProfileScopedKey.of(hashedKey), null)

    actual fun update(changes: Map<String, String?>) {
        val editor = preferences?.edit() ?: return
        val profileId = ProfileRepository.activeProfileId
        changes.forEach { (key, value) ->
            val scopedKey = ProfileScopedKey.of(key, profileId)
            if (value == null) editor.remove(scopedKey) else editor.putString(scopedKey, value)
        }
        editor.apply()
    }
}
