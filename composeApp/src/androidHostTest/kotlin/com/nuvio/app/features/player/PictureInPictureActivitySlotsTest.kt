package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PictureInPictureActivitySlotsTest {
    @Test
    fun distinctActivitiesKeepIndependentLiveSessionsAndCallbacks() {
        val slots = PictureInPictureActivitySlots<Any, Any>()
        val first = Any()
        val second = Any()
        val firstSession = Any()
        val secondSession = Any()
        assertNull(slots.replace(first, firstSession))
        assertNull(slots.replace(second, secondSession))
        assertSame(firstSession, slots.current(first))
        assertSame(secondSession, slots.current(second))
        assertTrue(slots.remove(first, firstSession))
        assertNull(slots.current(first))
        assertSame(secondSession, slots.current(second))
    }

    @Test
    fun oldEngineDisposalAndOldSessionTokenCannotRemoveSameActivityReplacement() {
        val slots = PictureInPictureActivitySlots<Any, Any>()
        val activity = Any()
        val old = Any()
        val replacement = Any()
        slots.replace(activity, old)
        assertSame(old, slots.replace(activity, replacement))
        assertFalse(slots.remove(activity, old))
        assertSame(replacement, slots.current(activity))
        assertTrue(slots.remove(activity, replacement))
        assertNull(slots.current(activity))
    }

    @Test
    fun activityOwnershipUsesIdentityEvenWhenOwnersCompareEqual() {
        class Owner {
            override fun equals(other: Any?) = other is Owner
            override fun hashCode() = 0
        }
        val slots = PictureInPictureActivitySlots<Owner, Any>()
        val first = Owner()
        val second = Owner()
        val firstValue = Any()
        val secondValue = Any()
        slots.replace(first, firstValue)
        slots.replace(second, secondValue)
        assertSame(firstValue, slots.current(first))
        assertSame(secondValue, slots.current(second))
    }
}
