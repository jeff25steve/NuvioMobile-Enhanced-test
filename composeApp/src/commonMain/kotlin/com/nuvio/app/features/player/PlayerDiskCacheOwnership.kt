package com.nuvio.app.features.player

import androidx.compose.runtime.staticCompositionLocalOf
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.ProfileRepository

/** Local disk-cache ownership only; never authorizes a remote playback request. */
internal class PlayerDiskCacheOwner(
    val accountId: String,
    val backendUrl: String,
    val profileId: Int,
    val profileRecordId: String,
    val selectionRevision: Long,
    private val current: () -> Boolean,
) {
    fun isCurrent(): Boolean = current()
    override fun toString(): String = "PlayerDiskCacheOwner"
}

internal val LocalPlayerDiskCacheOwner = staticCompositionLocalOf<PlayerDiskCacheOwner?> { null }

/** Capture at runtime launch, before an asynchronous source or loader can observe another profile. */
internal fun capturePlayerDiskCacheOwner(expectedProfileId: Int): PlayerDiskCacheOwner? {
    val profile = ProfileRepository.captureProfileSettingsOwner(expectedProfileId) ?: return null
    val session = AuthRepository.captureLocalProfileSessionLease {
        ProfileRepository.captureCachedProfileAssociation(profile)?.accountId
    } ?: return null
    val accountId: String
    val backendUrl: String
    when (session) {
        is AuthRepository.LocalProfileSessionLease.Live -> {
            accountId = session.lease.identity.userId
            backendUrl = session.lease.identity.serverConfiguration.backendUrl
        }
        is AuthRepository.LocalProfileSessionLease.Cached -> {
            accountId = session.identity.accountId
            backendUrl = session.identity.configuration.backendUrl
        }
    }
    if (accountId.isBlank() || backendUrl.isBlank()) return null
    var captured: CachedProfileAssociation? = null
    // Existing auth → profile lock order; association itself checks the exact ready selection.
    if (!AuthRepository.runIfLocalProfileSessionLeaseCurrent(session) {
            captured = ProfileRepository.captureCachedProfileAssociation(profile)
        }
    ) return null
    val association = captured ?: return null
    if (association.accountId != accountId || association.profileIndex != expectedProfileId) return null
    return PlayerDiskCacheOwner(
        accountId = accountId,
        backendUrl = backendUrl,
        profileId = expectedProfileId,
        profileRecordId = association.profileRecordId,
        selectionRevision = profile.revision,
    ) {
        var same = false
        val valid = AuthRepository.runIfLocalProfileSessionLeaseCurrent(session) {
            same = ProfileRepository.captureCachedProfileAssociation(profile) == association
        }
        valid && same
    }
}
