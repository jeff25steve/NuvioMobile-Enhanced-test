package com.nuvio.app.features.watchprogress

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object ResumePromptStorage {
    private const val wasInPlayerKey = "nuvio_resume_prompt_was_in_player"
    private const val lastPlayerVideoIdKey = "nuvio_resume_prompt_last_player_video_id"
    private const val identityKey = "nuvio_resume_prompt_last_player_identity"

    actual fun savePendingPrompt(profileId: Int, identity: ResumePromptIdentity?) {
        val defaults = NSUserDefaults.standardUserDefaults
        val flag = ProfileScopedKey.of(wasInPlayerKey, profileId)
        val video = ProfileScopedKey.of(lastPlayerVideoIdKey, profileId)
        val payload = ProfileScopedKey.of(identityKey, profileId)
        defaults.setBool(false, forKey = flag)
        if (identity != null) {
            defaults.setObject(identity.videoId, forKey = video)
            defaults.setObject(identity.encode(), forKey = payload)
            defaults.setBool(true, forKey = flag)
        } else {
            defaults.removeObjectForKey(video)
            defaults.removeObjectForKey(payload)
        }
    }

    actual fun consumePendingPrompt(profileId: Int): ResumePromptIdentity? {
        val defaults = NSUserDefaults.standardUserDefaults
        if (!defaults.boolForKey(ProfileScopedKey.of(wasInPlayerKey, profileId))) return null
        val videoId = defaults.stringForKey(ProfileScopedKey.of(lastPlayerVideoIdKey, profileId))
        val payload = defaults.stringForKey(ProfileScopedKey.of(identityKey, profileId))
        savePendingPrompt(profileId, null)
        return decodeResumePromptIdentity(videoId, payload)
    }
}
