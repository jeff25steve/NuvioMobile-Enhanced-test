package com.nuvio.app.features.profiles

import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.NetworkCondition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CachedAutomaticProfileSelectionTest {
    private val profile = NuvioProfile(id = "row-a", userId = "account-a", profileIndex = 2)
    private class Fixture(initial: NuvioProfile) {
        val ownership = ProfileSettingsOwnership(initial.profileIndex)
        val admission = CachedAutomaticProfileSelection()
        var current = initial
        var cachedAccount = initial.userId
        var selections = 0

        private fun association(owner: ProfileSettingsOwner): CachedProfileAssociation? =
            ownership.runIfCurrent(owner) {
                cachedProfileAssociation(cachedAccount, owner.profileId, current.profileIndex, current.userId, current.id)
            }

        fun exactCurrent(owner: ProfileSettingsOwner, expected: CachedProfileAssociation, expectedProfile: NuvioProfile): Boolean =
            ownership.runIfCurrent(owner) {
                cachedProfileAssociation(cachedAccount, owner.profileId, current.profileIndex, current.userId, current.id) == expected &&
                    current == expectedProfile
            } == true

        fun enter(
            profile: NuvioProfile = current,
            auth: AuthState = AuthState.Loading,
            network: NetworkCondition = NetworkCondition.Checking,
            gateIsMain: Boolean = selections > 0,
            selectionInProgress: Boolean = false,
            syncOnEnter: Boolean = false,
        ): Boolean {
            if (admission.retain(profile, auth, network, gateIsMain, selectionInProgress, syncOnEnter, ::exactCurrent)) return false
            // The real AppGate clears its old automatic admission before every actual selection.
            admission.clear()
            selections++
            val owner = ownership.beginSelection(profile.profileIndex) { current = profile }
            check(ownership.finishSelection(owner))
            admission.record(profile, auth, network, syncOnEnter, owner, association(owner), ::exactCurrent)
            return true
        }
    }

    @Test
    fun repeatedCachedLoadingAndUnauthenticatedEventsAvoidCompleteSelectionReload() {
        val f = Fixture(profile)
        assertTrue(f.enter(network = NetworkCondition.Unknown))
        // Same gate, same ready account/row and no online reactivation. The real
        // selectProfile body is the ~38-repository callback that must not repeat.
        repeat(50) {
            assertFalse(f.enter(auth = AuthState.Loading, network = NetworkCondition.Checking))
        }
        assertTrue(f.enter(auth = AuthState.Unauthenticated, network = NetworkCondition.NoInternet),
            "An actual cached auth-state transition still performs ordinary selection")
        repeat(49) {
            assertFalse(f.enter(auth = AuthState.Unauthenticated, network = NetworkCondition.NoInternet))
            assertFalse(f.enter(auth = AuthState.Unauthenticated, network = NetworkCondition.ServersUnreachable))
        }
        assertFalse(f.enter(auth = AuthState.Unauthenticated, network = NetworkCondition.ServersUnreachable))
        assertEquals(2, f.selections)
    }

    @Test
    fun firstOrRestoredOnlineAndExplicitSyncStillUseOrdinarySelection() {
        val f = Fixture(profile)
        assertTrue(f.enter(network = NetworkCondition.Unknown))
        assertTrue(f.enter(network = NetworkCondition.Online))
        assertFalse(f.enter(network = NetworkCondition.Checking))
        assertFalse(f.enter(network = NetworkCondition.Online), "A probe alone is not connectivity loss")
        assertFalse(f.enter(network = NetworkCondition.NoInternet))
        assertTrue(f.enter(network = NetworkCondition.Online), "Real network reactivation remains ordinary")
        assertTrue(f.enter(auth = AuthState.Authenticated("account-a", null, false),
            network = NetworkCondition.Online, syncOnEnter = true))
        assertEquals(4, f.selections)
    }

    @Test
    fun sameIndexReplacementAndChangedRowNeverReuseOldAdmission() {
        val f = Fixture(profile)
        assertTrue(f.enter())
        val oldLease = checkNotNull(f.ownership.capture(profile.profileIndex))
        val replacement = profile.copy(id = "row-b", userId = "account-b")
        val owner = f.ownership.beginSelection(profile.profileIndex) {
            f.current = replacement
            f.cachedAccount = replacement.userId
        }
        assertFalse(f.ownership.runIfCurrent(oldLease) { true } == true)
        assertTrue(f.ownership.finishSelection(owner))
        assertTrue(f.enter(replacement))
        val changedRow = replacement.copy(usesPrimaryAddons = true)
        f.current = changedRow
        assertTrue(f.enter(changedRow))
        assertEquals(3, f.selections)
    }

    @Test
    fun pinUnknownAssociationOrRetiredGateCannotSuppressReload() {
        val f = Fixture(profile)
        assertTrue(f.enter())
        assertFalse(f.admission.retain(profile.copy(pinEnabled = true), AuthState.Unauthenticated,
            NetworkCondition.NoInternet, true, false, false, f::exactCurrent))
        assertTrue(f.enter(gateIsMain = false))
        assertTrue(f.enter(selectionInProgress = true))
        f.admission.clear()
        assertTrue(f.enter())
        f.ownership.invalidate()
        assertTrue(f.enter())
        val unknown = Fixture(profile.copy(id = ""))
        assertTrue(unknown.enter())
        assertTrue(unknown.enter(), "Missing exact record identity is not eligible")
    }

    @Test
    fun authenticatingOrNewSyncCannotReuseAReadyCachedAdmission() {
        val f = Fixture(profile)
        assertTrue(f.enter())
        assertFalse(f.admission.retain(profile, AuthState.Authenticated("account-a", null, false),
            NetworkCondition.Checking, true, false, false, f::exactCurrent))
        assertFalse(f.admission.retain(profile, AuthState.Loading,
            NetworkCondition.Checking, true, false, true, f::exactCurrent))
    }
}
