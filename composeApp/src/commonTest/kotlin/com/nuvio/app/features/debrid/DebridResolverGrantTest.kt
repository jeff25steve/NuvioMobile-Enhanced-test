package com.nuvio.app.features.debrid

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DebridResolverGrantTest {
    @Test
    fun providerUsesOriginalCredentialAndRevocationCancelsItsWork() = runTest {
        val revision = MutableStateFlow(1L)
        val grant = DebridResolverGrant(Any(), "synthetic A", revision.map { Unit }) { action ->
            if (revision.value != 1L) false else { action(); true }
        }
        val started = CompletableDeferred<String>()
        val cancelled = CompletableDeferred<Unit>()
        val result = async {
            grant.runWhileCurrent { credential ->
                started.complete(credential)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
        }
        assertEquals("synthetic A", started.await())
        revision.value = 2L
        assertNull(result.await())
        cancelled.await()
    }

    @Test
    fun staleGrantNeverAdmitsProviderAndLateValueCannotEscape() = runTest {
        val revision = MutableStateFlow(1L)
        val grant = DebridResolverGrant(Any(), "synthetic A", revision.map { Unit }) { action ->
            if (revision.value != 1L) false else { action(); true }
        }
        var called = false
        revision.value = 2L
        assertNull(grant.runWhileCurrent { called = true; "unexpected" })
        assertEquals(false, called)
        assertNull(grant.readIfCurrent { "stale cache result" })
    }

    @Test
    fun callerCancellationIsNotSwallowedForValidOwner() = runTest {
        val revision = MutableStateFlow(1L)
        val grant = DebridResolverGrant(Any(), "synthetic A", revision.map { Unit }) { action ->
            if (revision.value != 1L) false else { action(); true }
        }
        val started = CompletableDeferred<Unit>()
        val result = async {
            grant.runWhileCurrent {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        result.cancelAndJoin()
        assertTrue(result.isCancelled)
        assertTrue(grant.isCurrent())
    }
}
