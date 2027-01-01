package com.nuvio.app.features.profiles

import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.NetworkCondition

/**
 * One transient AppGate admission, never an authentication or PIN credential.
 * Repeated cached-route effects may keep the already selected exact profile
 * instead of re-running every synchronous profile repository reload.
 * Confined to the AppGate UI lifetime; explicit selection always clears it.
 */
internal class CachedAutomaticProfileSelection {
    private class Admission(
        val profile: NuvioProfile,
        val owner: ProfileSettingsOwner,
        val association: CachedProfileAssociation,
        val auth: AuthState,
        var needsOnlineAdmission: Boolean,
    )

    private var admission: Admission? = null

    fun clear() {
        admission = null
    }

    fun record(
        profile: NuvioProfile,
        auth: AuthState,
        network: NetworkCondition,
        syncOnEnter: Boolean,
        owner: ProfileSettingsOwner?,
        association: CachedProfileAssociation?,
        exactCurrent: (ProfileSettingsOwner, CachedProfileAssociation, NuvioProfile) -> Boolean,
    ) {
        // Unknown/legacy local rows stay on the original path; matching only a
        // reusable numeric profile index does not establish a prior admission.
        admission = if (auth.isCachedGate() && !syncOnEnter &&
            !profile.pinEnabled && profile.userId.isNotBlank() && profile.id.isNotBlank() &&
            owner != null && owner.profileId == profile.profileIndex &&
            association != null && association.profileIndex == profile.profileIndex &&
            association.accountId == profile.userId && association.profileRecordId == profile.id &&
            exactCurrent(owner, association, profile)
        ) Admission(profile, owner, association, auth, network != NetworkCondition.Online) else null
    }

    fun retain(
        profile: NuvioProfile?,
        auth: AuthState,
        network: NetworkCondition,
        gateIsMain: Boolean,
        selectionInProgress: Boolean,
        syncOnEnter: Boolean,
        exactCurrent: (ProfileSettingsOwner, CachedProfileAssociation, NuvioProfile) -> Boolean,
    ): Boolean {
        val existing = admission ?: return false
        if (!gateIsMain || selectionInProgress || syncOnEnter || !auth.isCachedGate() || auth != existing.auth ||
            profile == null || profile.pinEnabled || profile != existing.profile ||
            !exactCurrent(existing.owner, existing.association, profile)
        ) return false

        // Preserve the ordinary first-online selection after startup, and
        // reactivation after a real offline transition. A transient Checking
        // probe on an established connection is not a new profile selection.
        if (network == NetworkCondition.Online && existing.needsOnlineAdmission) return false
        if (network == NetworkCondition.NoInternet || network == NetworkCondition.ServersUnreachable) {
            existing.needsOnlineAdmission = true
        }
        return true
    }

    private fun AuthState.isCachedGate(): Boolean =
        this is AuthState.Loading || this is AuthState.Unauthenticated
}
