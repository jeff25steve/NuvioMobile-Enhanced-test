package com.nuvio.app.features.watchprogress

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object ResumePromptStorage {
    private const val preferencesName = "nuvio_resume_prompt"
    private const val wasInPlayerKey = "was_in_player"
    private const val lastPlayerVideoIdKey = "last_player_video_id"
    private const val identityKey = "last_player_identity"

    private val lock = Any()
    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        synchronized(lock) {
            preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        }
    }

    actual fun savePendingPrompt(profileId: Int, identity: ResumePromptIdentity?) {
        synchronized(lock) {
            val prefs = preferences ?: return
            writePrompt(prefs, profileId, identity)
        }
    }

    actual fun consumePendingPrompt(profileId: Int): ResumePromptIdentity? = synchronized(lock) {
        val prefs = preferences ?: return@synchronized null
        if (!prefs.getBoolean(ProfileScopedKey.of(wasInPlayerKey, profileId), false)) return@synchronized null
        val videoId = prefs.getString(ProfileScopedKey.of(lastPlayerVideoIdKey, profileId), null)
        val payload = prefs.getString(ProfileScopedKey.of(identityKey, profileId), null)
        writePrompt(prefs, profileId, null)
        decodeResumePromptIdentity(videoId, payload)
    }

    private fun writePrompt(prefs: SharedPreferences, profileId: Int, identity: ResumePromptIdentity?) {
        val editor = prefs.edit()
        editor.putBoolean(ProfileScopedKey.of(wasInPlayerKey, profileId), identity != null)
        if (identity != null) {
            editor.putString(ProfileScopedKey.of(lastPlayerVideoIdKey, profileId), identity.videoId)
            editor.putString(ProfileScopedKey.of(identityKey, profileId), identity.encode())
        } else {
            editor.remove(ProfileScopedKey.of(lastPlayerVideoIdKey, profileId))
            editor.remove(ProfileScopedKey.of(identityKey, profileId))
        }
        // Keep the flag, legacy playback ID and identity together in one preference transaction.
        editor.apply()
    }
}
