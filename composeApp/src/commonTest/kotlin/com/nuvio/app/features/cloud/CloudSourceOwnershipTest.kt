package com.nuvio.app.features.cloud

import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

class CloudSourceOwnershipTest {
    @Test
    fun changesOnlyInvalidateTheAffectedProviderAndPreserveUnchangedCachedRows() {
        val ownership = CloudSourceOwnership<String>()
        assertEquals(emptySet(), ownership.reconcile("profile1", mapOf("a" to "a1", "b" to "b1")))
        val a = ownership.token("a")
        val b = ownership.token("b")
        assertEquals(setOf("a", "b"), ownership.reconcile("profile1", mapOf("a" to "a1", "b" to "b1")))
        assertSame(a, ownership.token("a"))
        assertSame(b, ownership.token("b"))

        assertEquals(setOf("b"), ownership.reconcile("profile1", mapOf("a" to "a2", "b" to "b1")))
        assertNotSame(a, ownership.token("a"))
        assertSame(b, ownership.token("b"))
        assertEquals(setOf("b"), ownership.reconcile("profile1", mapOf("b" to "b1")))
        assertNull(ownership.token("a"))
    }

    @Test
    fun identicalCredentialsDoNotAuthorizeOldRowsInAnotherProfileOrAfterRevocation() {
        val ownership = CloudSourceOwnership<String>()
        ownership.reconcile("profile1", mapOf("a" to "same"))
        val a = ownership.token("a")
        assertEquals(emptySet(), ownership.reconcile("profile2", mapOf("a" to "same")))
        assertNotSame(a, ownership.token("a"))
        val current = ownership.token("a")
        ownership.revoke(setOf("a"))
        assertNull(ownership.token("a"))
        assertEquals(emptySet(), ownership.reconcile("profile2", mapOf("a" to "same")))
        assertNotSame(current, ownership.token("a"))
        ownership.clear()
        assertNull(ownership.token("a"))
    }

    @Test
    fun readyProfileReselectionRevokesEvenIdenticalProviderCredential() {
        val profiles = ProfileSettingsOwnership(1)
        val firstOwner = profiles.beginSelection(1) {}
        assertTrue(profiles.finishSelection(firstOwner))
        val ownership = CloudSourceOwnership<com.nuvio.app.features.profiles.ProfileSettingsOwner>()
        ownership.reconcile(firstOwner, mapOf("alpha" to "same"))
        val old = ownership.token("alpha")

        profiles.invalidate { ownership.clear() }
        assertNull(profiles.capture(1))
        assertNull(ownership.token("alpha"))
        val nextOwner = profiles.beginSelection(1) {}
        assertTrue(profiles.finishSelection(nextOwner))
        assertNull(profiles.runIfCurrent(firstOwner) { ownership.reconcile(firstOwner, mapOf("alpha" to "same")) })
        assertEquals(emptySet(), ownership.reconcile(nextOwner, mapOf("alpha" to "same")))
        assertNotSame(old, ownership.token("alpha"))
    }

    @Test
    fun webDavTestCommitsOnlyForStillCurrentOwner() = runBlocking {
        var current = 1
        val owner = current
        var commits = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val pending = async {
            testAndCommitOwnedConnection(
                canStart = { current == owner },
                test = { started.complete(Unit); release.await() },
                commit = { if (current == owner) { commits++; true } else false },
            )
        }
        withTimeout(5_000) { started.await() }
        current = 2
        release.complete(Unit)
        assertFalse(pending.await())
        assertEquals(0, commits)
        assertFalse(testAndCommitOwnedConnection({ current == owner }, { error("stale network test") }, { error("stale write") }))
        assertTrue(testAndCommitOwnedConnection({ true }, {}, { commits++; true }))
        assertEquals(1, commits)
    }

    @Test
    fun cancelledWebDavTestNeverCommits() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var commits = 0
        val pending = async {
            testAndCommitOwnedConnection({ true }, { started.complete(Unit); release.await() }, { commits++; true })
        }
        withTimeout(5_000) { started.await() }
        pending.cancelAndJoin()
        assertTrue(pending.isCancelled)
        assertEquals(0, commits)
    }
}
