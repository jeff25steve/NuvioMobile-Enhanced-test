package com.nuvio.app.features.watchprogress

import android.app.Application
import android.content.Context
import com.nuvio.app.core.storage.ProfileScopedKey
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ResumePromptIdentityStorageTest {
    private val profile = 7
    private val otherProfile = 9
    private val identity = ResumePromptIdentity("shared-video", "show-a", 1, 2)

    @Before
    fun initialize() {
        prefs().edit().clear().commit()
        ResumePromptStorage.initialize(RuntimeEnvironment.getApplication())
    }

    @Test
    fun persistedLaunchIdentitySelectsCorrectAliasAndIsConsumedOnce() {
        val wanted = WatchProgressEntry(
            contentType = "series", parentMetaId = "show-a", parentMetaType = "series",
            videoId = "shared-video", title = "A", seasonNumber = 1, episodeNumber = 2,
            lastPositionMs = 20_000, durationMs = 100_000, lastUpdatedEpochMs = 1,
        )
        val otherAlias = wanted.copy(parentMetaId = "show-b", title = "B", lastUpdatedEpochMs = 2)
        val rows = listOf(wanted, otherAlias)
        assertNull(rows.resolveProgressForVideo("shared-video"))

        ResumePromptStorage.savePendingPrompt(profile, identity)
        ResumePromptStorage.initialize(RuntimeEnvironment.getApplication())
        val marker = ResumePromptStorage.consumePendingPrompt(profile)!!
        assertEquals(identity, marker)
        assertEquals(wanted, marker.resolve(rows::resolveProgressForVideo))
        assertNull(marker.resolve(listOf(otherAlias)::resolveProgressForVideo))
        assertNull(ResumePromptStorage.consumePendingPrompt(profile))
    }

    @Test
    fun legacyVideoOnlyMarkerRemainsReadable() {
        prefs().edit()
            .putBoolean(ProfileScopedKey.of("was_in_player", profile), true)
            .putString(ProfileScopedKey.of("last_player_video_id", profile), "legacy-video")
            .commit()
        assertEquals(ResumePromptIdentity("legacy-video"), ResumePromptStorage.consumePendingPrompt(profile))
        assertNull(ResumePromptStorage.consumePendingPrompt(profile))
    }

    @Test
    fun normalExitAndConsumptionDoNotClearOtherProfiles() {
        val other = identity.copy(videoId = "other-video", parentMetaId = "other-show")
        ResumePromptStorage.savePendingPrompt(profile, identity)
        ResumePromptStorage.savePendingPrompt(otherProfile, other)
        ResumePromptStorage.savePendingPrompt(profile, null)
        assertNull(ResumePromptStorage.consumePendingPrompt(profile))
        assertEquals(other, ResumePromptStorage.consumePendingPrompt(otherProfile))
    }

    @Test
    fun malformedOrMismatchedIdentityIsNeverUsedToGuessAlias() {
        val editor = prefs().edit()
        editor.putBoolean(ProfileScopedKey.of("was_in_player", profile), true)
            .putString(ProfileScopedKey.of("last_player_video_id", profile), "shared-video")
            .putString(ProfileScopedKey.of("last_player_identity", profile), "{bad-json")
            .commit()
        assertNull(ResumePromptStorage.consumePendingPrompt(profile))

        ResumePromptStorage.savePendingPrompt(profile, identity)
        prefs().edit().putString(ProfileScopedKey.of("last_player_video_id", profile), "mismatch").commit()
        assertNull(ResumePromptStorage.consumePendingPrompt(profile))
    }

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("nuvio_resume_prompt", Context.MODE_PRIVATE)
}
