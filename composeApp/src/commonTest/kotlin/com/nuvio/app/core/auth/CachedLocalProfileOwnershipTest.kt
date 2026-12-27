package com.nuvio.app.core.auth

import com.nuvio.app.core.network.ServerCapabilities
import com.nuvio.app.core.network.ServerConfiguration
import com.nuvio.app.features.debrid.DebridCredentialCommit
import com.nuvio.app.features.debrid.DebridCredentialOperation
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import com.nuvio.app.features.profiles.cachedProfileAssociation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CachedLocalProfileOwnershipTest {
    private val backend = ServerConfiguration("https://synthetic.invalid", "synthetic-public", ServerCapabilities(false, false), false)
    private fun capture(
        state: AuthState = AuthState.Loading,
        sdkUserId: String? = null,
        generation: Long = 1,
        stateRevision: Long = 2,
        sdkRevision: Long = 3,
        configuration: ServerConfiguration = backend,
        account: String? = "cached-a",
    ) = captureCachedLocalAuthIdentity(account, state, sdkUserId, generation, stateRevision, sdkRevision, configuration)

    @Test
    fun `cached offline association permits missing legacy row ids but not conflicting account`() {
        assertNotNull(cachedProfileAssociation("cached-a", 1, 1, "", ""))
        assertNotNull(cachedProfileAssociation("cached-a", 1, 1, "cached-a", "profile-1"))
        assertNull(cachedProfileAssociation("cached-a", 1, 1, "cached-b", "profile-1"))
        assertNull(cachedProfileAssociation(null, 1, 1, "cached-a", "profile-1"))
        assertNull(cachedProfileAssociation("cached-a", 1, 2, "cached-a", "profile-1"))
        assertNull(cachedProfileAssociation("cached-a", 1, null, null, null))
    }

    @Test
    fun `cached offline loading or unauthenticated permits absent or matching SDK user only`() {
        assertNotNull(capture())
        assertNotNull(capture(AuthState.Unauthenticated))
        assertNotNull(capture(sdkUserId = "cached-a"))
        assertNull(capture(sdkUserId = "different"))
        assertNull(capture(sdkUserId = ""))
        assertNull(capture(account = ""))
        assertNull(capture(state = AuthState.Authenticated("cached-a", null, false), sdkUserId = "cached-a"))
    }

    @Test
    fun `every relevant auth context change revokes cached identity including ABA revisions`() {
        val old = assertNotNull(capture())
        assertEquals(old, capture())
        assertFalse(old == capture(AuthState.Unauthenticated))
        assertFalse(old == capture(generation = 2))
        assertFalse(old == capture(stateRevision = 3))
        assertFalse(old == capture(sdkRevision = 4))
        assertFalse(old == capture(sdkUserId = "cached-a"))
        assertFalse(old == capture(configuration = backend.copy(backendUrl = "https://replacement.invalid")))
        assertFalse(old == capture(account = "cached-b"))
    }

    @Test
    fun `pending or finished auth import permanently revokes cached local stamp`() {
        val gate = AuthSessionOperationGate()
        val initial = assertNotNull(gate.captureIdleLocalStamp { it })
        val job = Job()
        val operation = assertNotNull(gate.beginOperation(job))
        assertNull(gate.captureIdleLocalStamp { it })
        assertFalse(gate.runIfIdleLocalStampCurrent(initial) { error("Stale lease ran") })
        gate.finishOperation(operation)
        job.cancel()
        assertFalse(gate.runIfIdleLocalStampCurrent(initial) { error("Reopened old lease ran") })
        assertTrue(gate.runIfIdleLocalStampCurrent(assertNotNull(gate.captureIdleLocalStamp { it })) {})
    }

    @Test
    fun `reset reserve and reopen permanently revoke cached local stamp`() = runTest {
        val gate = AuthSessionOperationGate()
        val initial = assertNotNull(gate.captureIdleLocalStamp { it })
        gate.beginReset()
        try {
            assertNull(gate.captureIdleLocalStamp { it })
            assertFalse(gate.runIfIdleLocalStampCurrent(initial) {})
        } finally {
            gate.endReset()
        }
        assertFalse(gate.runIfIdleLocalStampCurrent(initial) {})
        assertTrue(gate.runIfIdleLocalStampCurrent(assertNotNull(gate.captureIdleLocalStamp { it })) {})
    }

    @Test
    fun `legitimate offline local commit allowed and delayed ABA commit rejected`() = runTest {
        val gate = AuthSessionOperationGate()
        val profiles = ProfileSettingsOwnership(1)
        val owner = profiles.beginSelection(1) {}
        assertTrue(profiles.finishSelection(owner))
        val association = assertNotNull(cachedProfileAssociation("cached-a", 1, 1, "", ""))
        val identity = assertNotNull(capture(AuthState.Unauthenticated))
        val stamp = assertNotNull(gate.captureIdleLocalStamp { it })
        var currentAssociation = association
        var context = identity
        val operation = DebridCredentialOperation { action ->
            var ran = false
            gate.runIfIdleLocalStampCurrent(stamp) {
                if (context == identity) {
                    profiles.runIfCurrent(owner) {
                        if (currentAssociation == association) {
                            action()
                            ran = true
                        }
                    }
                }
            }
            ran
        }
        var commits = 0
        assertTrue(operation.runIfCurrent { commits++ })
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val delayed = async {
            operation.validateAndCommit({ entered.complete(Unit); finish.await(); true }) { commits++ }
        }
        entered.await()
        assertTrue(profiles.finishSelection(profiles.beginSelection(2) {}))
        assertTrue(profiles.finishSelection(profiles.beginSelection(1) {}))
        finish.complete(Unit)
        assertEquals(DebridCredentialCommit.Stale, delayed.await())
        assertEquals(1, commits)
        assertFalse(operation.runIfCurrent { commits++ })
    }
}
