package com.nuvio.app.features.player

import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import com.nuvio.app.features.profiles.cachedProfileAssociation
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutomaticEpisodeProfileAuthorityTest {
    @Test
    fun exactReadyAuthorityRejectsSameIndexReplacementAndUnknownLease() {
        val profiles = ProfileSettingsOwnership(1)
        var account = "account-a"
        var row = "row-a"
        fun capture(): AutomaticEpisodeProfileAuthority {
            val lease = profiles.capture(1)
            val capturedAccount = account
            val capturedRow = row
            val association = lease?.let { cachedProfileAssociation(account, 1, 1, account, row) }
            val metadata = lease?.let { owner ->
                MetadataAccessOwner(Triple(owner, capturedAccount, capturedRow)) { action ->
                    profiles.runIfCurrent(owner) {
                        if (account != capturedAccount || row != capturedRow) false
                        else { action(); true }
                    } == true
                }
            }
            return AutomaticEpisodeProfileAuthority(metadata, lease, association) { owner, expected ->
                profiles.runIfCurrent(owner) {
                    cachedProfileAssociation(account, 1, 1, account, row) == expected
                } == true
            }
        }
        val unknown = capture()
        assertFalse(unknown.isCurrent(network = false, routeAllowed = true))
        assertTrue(profiles.finishSelection(profiles.beginSelection(1) {}))
        val first = capture()
        assertTrue(first.isCurrent(network = false, routeAllowed = true))
        assertTrue(first.isCurrent(network = true, routeAllowed = true))
        assertFalse(first.isCurrent(network = true, routeAllowed = false))
        val replacement = profiles.beginSelection(1) {}
        assertFalse(first.isCurrent(network = true, routeAllowed = true))
        account = "account-b"
        row = "row-b"
        assertTrue(profiles.finishSelection(replacement))
        assertFalse(first.isCurrent(network = false, routeAllowed = true))
        assertFalse(first.isCurrent(network = true, routeAllowed = true))
        assertTrue(capture().isCurrent(network = true, routeAllowed = true))
    }

    @Test
    fun readyLocalAssociationStillAllowsOfflineDownloadButNotNetworkWithoutMetadataLease() {
        val profiles = ProfileSettingsOwnership(1)
        assertTrue(profiles.finishSelection(profiles.beginSelection(1) {}))
        val owner = checkNotNull(profiles.capture(1))
        val association = cachedProfileAssociation("account", 1, 1, "account", "row")
        val local = AutomaticEpisodeProfileAuthority(null, owner, association) { expected, expectedAssociation ->
            profiles.runIfCurrent(expected) { expectedAssociation == association } == true
        }
        assertTrue(local.isCurrent(network = false, routeAllowed = true))
        assertFalse(local.isCurrent(network = true, routeAllowed = true))
        profiles.invalidate()
        assertFalse(local.isCurrent(network = false, routeAllowed = true))
    }
}
