package com.nuvio.app.features.details

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetadataOwnerSlotTest {
    private var generation = 1L
    private var ready = true
    private fun owner(revision: Long = generation) =
        MetadataAccessOwner(revision) { action ->
            if (!ready || revision != generation) false else {
                action()
                true
            }
        }

    @Test
    fun expectedEpochCaptureNeverSubstitutesReplacementOwnerBeforeExecution() {
        val slot = MetadataOwnerSlot()
        var epoch = 10L
        val a = owner()
        assertTrue(slot.admit(a) {})
        val captured = assertNotNull(slot.currentIfValidWhen { epoch == 10L })
        assertEquals(a, captured)

        // The trailer coroutine may pause here before actual fetch execution.
        ready = false
        generation++
        assertNull(slot.currentIfValidWhen { epoch == 10L })
        ready = true
        epoch = 11L
        val b = owner()
        assertTrue(slot.admit(b) {})
        assertNull(slot.read(captured) { error("Old captured owner must not execute under B") })
        assertNull(slot.currentIfValidWhen { epoch == 10L })
        assertEquals(b, slot.currentIfValidWhen { epoch == 11L })
    }

    @Test
    fun bindingRepositoryPeekDoesNotStartAndroidMainObserver() {
        // The default server matcher binds this reference in plain host code,
        // before any Android UI or authenticated profile has been initialized.
        val lookup: (String, String) -> MetaDetails? = MetaDetailsRepository::peek
        assertNotNull(lookup)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun ownerObservationIsLazyAndReactsToReadyAndRevokedOwnersOnce() = runTest {
        val slot = MetadataOwnerSlot()
        val transitions = mutableListOf<Boolean>()
        val changes = MutableStateFlow(0)
        var subscriptions = 0
        val observation = MetadataOwnerObservation(backgroundScope, {
            subscriptions++
            changes.map { Unit }
        }) {
            val current = owner().takeIf { it.isCurrent() }
            if (current == null) slot.revokeIfStale { transitions += false }
            else slot.admit(current) { transitions += true }
        }
        runCurrent()
        assertEquals(0, subscriptions)
        assertEquals(emptyList(), transitions)

        observation.start()
        observation.start()
        runCurrent()
        assertEquals(1, subscriptions)
        assertEquals(listOf(true), transitions)
        val first = assertNotNull(slot.currentIfValid())

        ready = false
        generation++
        changes.value++
        runCurrent()
        assertEquals(listOf(true, false), transitions)
        assertNull(slot.currentIfValid())
        assertNull(slot.read(first) { "old owner" })

        ready = true
        generation++
        changes.value++
        runCurrent()
        assertEquals(listOf(true, false, true), transitions)
        assertNotNull(slot.currentIfValid())
        assertNull(slot.read(first) { "old owner" })
        assertEquals(1, subscriptions)
    }

    @Test
    fun directSnapshotAndFlowRejectRevokedOwnerEvenBeforeCleanup() = runTest {
        val slot = MetadataOwnerSlot()
        val state = MutableStateFlow("empty")
        fun snapshot() = slot.readCurrent { state.value } ?: "empty"
        val guarded = guardedMetadataFlow(state, ::snapshot)
        val a = owner()
        assertTrue(slot.admit(a) {})
        assertEquals(a, slot.currentIfValid())
        slot.read(a) { state.value = "private A stream" }
        assertEquals("private A stream", snapshot())
        val retainedLifecycleValue = guarded.first()
        assertEquals("private A stream", retainedLifecycleValue)

        ready = false
        generation++
        assertNull(slot.currentIfValid())
        // Lifecycle collection can still hold A; composition must call the
        // guarded current snapshot instead of rendering that retained value.
        assertEquals("private A stream", retainedLifecycleValue)
        assertEquals("empty", snapshot())
        assertEquals("empty", guarded.first())
        assertNull(slot.read(a) { state.value })
        assertFalse(slot.admit(owner()) {})
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun unconfinedObserverDoesNotReadGateInlineWithPublisher() = runTest {
        val state = MutableStateFlow("A")
        var publishing = false
        var mapped = 0
        val values = mutableListOf<String>()
        val guarded = guardedMetadataFlow(state, {
            assertFalse(publishing, "Must not enter an ownership gate on the publisher stack")
            mapped++
            state.value
        }, StandardTestDispatcher(testScheduler))
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            guarded.collect { values.add(it) }
        }
        runCurrent()
        assertEquals(listOf("A"), values)
        publishing = true
        state.value = "B"
        assertEquals(1, mapped)
        publishing = false
        runCurrent()
        assertEquals(listOf("A", "B"), values)
        job.cancel()
    }

    @Test
    fun sameReadyOwnerKeepsUsefulDataAndAbaCannotReuseOldMetadata() {
        val slot = MetadataOwnerSlot()
        var cache = "none"
        var invalidations = 0
        fun admit(owner: MetadataAccessOwner) = slot.admit(owner) {
            if (it) invalidations++
            cache = "none"
        }
        val a = owner()
        assertTrue(admit(a))
        slot.read(a) { cache = "A" }
        assertTrue(admit(owner()))
        assertEquals("A", slot.readCurrent { cache })
        assertEquals("A", slot.readLease(a, { true }) { cache })
        assertNull(slot.readLease(a, { false }) { "wrong active job" })
        assertEquals(0, invalidations)

        generation++
        val b = owner()
        assertTrue(admit(b))
        slot.read(b) { cache = "B" }
        assertNull(slot.read(a) { cache = "late A" })
        assertNull(slot.readLease(a, { true }) { cache = "late local write" })
        assertEquals("B", slot.readCurrent { cache })

        generation++
        val aAgain = owner()
        assertTrue(admit(aAgain))
        assertEquals("none", slot.readCurrent { cache })
        assertNull(slot.read(a) { cache = "late A" })
        assertNull(slot.read(b) { cache = "late B" })
        assertEquals(2, invalidations)
    }

    @Test
    fun delayedRevocationCannotClearReplacementSlot() {
        val slot = MetadataOwnerSlot()
        val a = owner()
        slot.admit(a) {}
        generation++
        val b = owner()
        slot.admit(b) {}
        var cleared = false
        assertFalse(slot.revokeIfStale { cleared = true })
        assertFalse(cleared)
        assertEquals("B", slot.read(b) { "B" })
        ready = false
        assertTrue(slot.revokeIfStale { cleared = true })
        assertTrue(cleared)
        assertNull(slot.readCurrent { "B" })
    }
}
