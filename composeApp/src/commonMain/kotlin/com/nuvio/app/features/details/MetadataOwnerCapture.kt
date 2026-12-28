package com.nuvio.app.features.details

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Opaque record association. A null row is distinct from a legacy row with blank IDs. */
internal data class MetadataProfileRowKey(
    val profileIndex: Int?,
    val userId: String?,
    val recordId: String?,
) {
    internal fun matches(row: NuvioProfile?): Boolean =
        profileIndex == row?.profileIndex && userId == row?.userId && recordId == row?.id

    override fun toString(): String = "MetadataProfileRowKey"
}

internal fun metadataProfileRowKey(row: NuvioProfile?): MetadataProfileRowKey =
    MetadataProfileRowKey(row?.profileIndex, row?.userId, row?.id)

private fun currentMetadataProfileRowKey(): MetadataProfileRowKey =
    metadataProfileRowKey(ProfileRepository.state.value.activeProfile)

/** Value equality across repeated captures, never a log or persisted cache key. */
private data class MetadataOwnerKey(
    val profile: ProfileSettingsOwner,
    val session: Any,
    val cachedAssociation: CachedProfileAssociation?,
    val row: MetadataProfileRowKey,
) {
    override fun toString(): String = "MetadataOwnerKey"
}

internal fun captureMetadataAccessOwner(): MetadataAccessOwner? {
    val profile = ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId) ?: return null
    val row = ProfileRepository.runIfCurrentSettingsOwner(profile) {
        currentMetadataProfileRowKey()
    } ?: return null
    if (row.profileIndex != null && row.profileIndex != profile.profileId) return null
    var association: CachedProfileAssociation? = null
    val session = AuthRepository.captureLocalProfileSessionLease {
        ProfileRepository.captureCachedProfileAssociation(profile).also { association = it }?.accountId
    } ?: return null
    if (session is AuthRepository.LocalProfileSessionLease.Live &&
        !row.userId.isNullOrBlank() && row.userId != session.lease.identity.userId
    ) return null
    val sessionKey = when (session) {
        is AuthRepository.LocalProfileSessionLease.Live -> session.lease.identity to session.lease.resetRevision
        is AuthRepository.LocalProfileSessionLease.Cached -> session.identity to session.stamp
    }
    val cachedAssociation = association
    val owner = MetadataAccessOwner(MetadataOwnerKey(profile, sessionKey, cachedAssociation, row)) { action ->
        var ran = false
        AuthRepository.runIfLocalProfileSessionLeaseCurrent(session) {
            ProfileRepository.runIfCurrentSettingsOwner(profile) {
                val associationCurrent = session !is AuthRepository.LocalProfileSessionLease.Cached ||
                    (cachedAssociation != null &&
                        ProfileRepository.captureCachedProfileAssociation(profile) == cachedAssociation)
                if (associationCurrent && row.matches(ProfileRepository.state.value.activeProfile)) {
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
    // Row replacement can publish under the profile lock without changing the slot revision.
    // Cross a dispatcher boundary before any metadata observer may reacquire auth ownership.
    ProfileRepository.state.map { metadataProfileRowKey(it.activeProfile) }
        .distinctUntilChanged().flowOn(Dispatchers.Default),
) { _, _, _, _ -> Unit }
