package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SidecarViewBindingTest {
    @Test
    fun replacingViewRejectsQueuedOldCueDelivery() {
        val binding = SidecarViewBinding<Any>()
        val first = Any()
        val second = Any()
        assertTrue(binding.bind(first))
        val old = assertNotNull(binding.current())
        assertTrue(binding.bind(second))
        val fresh = assertNotNull(binding.current())
        val delivered = mutableListOf<Any>()
        assertFalse(binding.runIfCurrent(old) { delivered += it })
        assertTrue(binding.runIfCurrent(fresh) { delivered += it })
        assertEquals(listOf(second), delivered)
    }

    @Test
    fun sameViewBindPreservesDedupButDetachAndReattachInvalidatesOldProjection() {
        val binding = SidecarViewBinding<Any>()
        val view = Any()
        assertTrue(binding.bind(view))
        val old = assertNotNull(binding.current())
        assertFalse(binding.bind(view))
        assertSame(old, binding.current())
        assertTrue(binding.bind(null))
        assertFalse(binding.bind(null))
        assertNull(binding.current())
        assertTrue(binding.bind(view))
        val fresh = assertNotNull(binding.current())
        assertFalse(binding.runIfCurrent(old) { error("old view projection") })
        assertTrue(binding.runIfCurrent(fresh) { assertSame(view, it) })
    }
}
