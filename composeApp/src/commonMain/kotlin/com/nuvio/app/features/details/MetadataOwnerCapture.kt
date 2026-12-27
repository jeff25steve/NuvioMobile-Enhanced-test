package com.nuvio.app.features.details

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** Value equality across repeated captures, never a log or persisted cache key. */
private data class MetadataOwnerKey(
    val profile: ProfileSettingsOwner,
    val session: Any,
    val cachedAssociation: CachedProfileAssociation?,
) {
    override fun toString(): String = "MetadataOwnerKey"
}

internal fun captureMetadataAccessOwner(): MetadataAccessOwner? {
    val profile = ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId) ?: return null
    var association: CachedProfileAssociation? = null
    val session = AuthRepository.captureLocalProfileSessionLease {
        ProfileRepository.captureCachedProfileAssociation(profile).also { association = it }?.accountId
    } ?: return null
    val sessionKey = when (session) {
        is AuthRepository.LocalProfileSessionLease.Live -> session.lease.identity to session.lease.resetRevision
        is AuthRepository.LocalProfileSessionLease.Cached -> session.identity to session.stamp
    }
    val cachedAssociation = association
    val owner = MetadataAccessOwner(MetadataOwnerKey(profile, sessionKey, cachedAssociation)) { action ->
        var ran = false
        AuthRepository.runIfLocalProfileSessionLeaseCurrent(session) {
            ProfileRepository.runIfCurrentSettingsOwner(profile) {
                val associationCurrent = session !is AuthRepository.LocalProfileSessionLease.Cached ||
                    (cachedAssociation != null &&
                        ProfileRepository.captureCachedProfileAssociation(profile) == cachedAssociation)
                if (associationCurrent) {
                    action()
                    ran = true
                }
            }
        }
        ran
    }
    return owner.takeIf { it.isCurrent() }
}

internal fun metadataOwnershipChanges(): Flow<Unit> = combine(
    AuthRepository.openSessionOwnershipChanges,
    ProfileRepository.profileSettingsRevocations,
    ProfileRepository.profileSettingsAvailability,
) { _, _, _ -> Unit }
