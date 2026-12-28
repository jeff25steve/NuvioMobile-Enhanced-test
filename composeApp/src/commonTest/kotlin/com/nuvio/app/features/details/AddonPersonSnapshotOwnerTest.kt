package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonPersonSnapshot
import com.nuvio.app.features.addons.AddonPersonSnapshotOwner
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.exactAddonPersonEffectiveRow
import com.nuvio.app.features.profiles.NuvioProfile
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AddonPersonSnapshotOwnerTest {
    @Test
    fun onlyExactNonLegacyEffectiveRowFromSameAccountCanAssociate() {
        val primary = NuvioProfile(id = "primary", userId = "account", profileIndex = 1)
        val secondary = NuvioProfile(id = "secondary", userId = "account", profileIndex = 2)
        assertNotNull(exactAddonPersonEffectiveRow(secondary, listOf(primary, secondary), 1))
        assertNull(exactAddonPersonEffectiveRow(null, listOf(primary), 1))
        assertNull(exactAddonPersonEffectiveRow(secondary, listOf(primary.copy(id = "")), 1))
        assertNull(exactAddonPersonEffectiveRow(secondary, listOf(primary.copy(userId = "other")), 1))
        assertNull(exactAddonPersonEffectiveRow(secondary, listOf(primary, primary.copy(id = "duplicate")), 1))
        assertNull(exactAddonPersonEffectiveRow(secondary, listOf(secondary), 1))
    }

    @Test
    fun onlyGenuineCurrentOwnerAndEffectiveRowCanAuthorizeInstalledSnapshot() {
        var active = true
        var row: String? = "same-slot-row-a"
        val owner = MetadataAccessOwner("account-a") { action -> if (active) { action(); true } else false }
        assertNull(AddonPersonSnapshotOwner.capture(null) { row })
        row = null
        assertNull(AddonPersonSnapshotOwner.capture(owner) { row })
        row = "same-slot-row-a"
        val captured = assertNotNull(AddonPersonSnapshotOwner.capture(owner) { row })
        val snapshot = AddonPersonSnapshot(captured, listOf("https://example.test/installed"))
        assertTrue(snapshot.owner.isCurrent())
        assertTrue(snapshot.includes(ManagedAddon("https://example.test/installed")))
        assertFalse(snapshot.includes(ManagedAddon("https://example.test/unrelated")))
        row = "same-slot-row-b"
        // A newly current caller cannot make the old loaded snapshot eligible.
        assertFalse(snapshot.owner.isCurrent())
        val nextOwner = MetadataAccessOwner("account-b") { action -> action(); true }
        assertNotNull(AddonPersonSnapshotOwner.capture(nextOwner) { row })
        assertFalse(snapshot.owner.isCurrent())
        active = false
        row = "same-slot-row-a"
        assertFalse(snapshot.owner.isCurrent())
    }

    @Test
    fun retiredServerPullOwnerCannotAuthorizeLateResponseEvenIfRowReturns() {
        var active = true
        val owner = MetadataAccessOwner("old-auth-lease") { action -> if (active) { action(); true } else false }
        val beforePull = assertNotNull(AddonPersonSnapshotOwner.capture(owner) { "row" })
        active = false
        assertFalse(beforePull.isCurrent())
        assertNull(AddonPersonSnapshotOwner.capture(owner) { "row" })
    }
}
