package com.nuvio.app.features.home.components

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HomeHeroTouchDwellTest {
    @Test
    fun touchingBlocksAdvanceAndReleaseInvalidatesThePreviousTimeout() {
        val idle = HomeHeroTouchDwell()
        assertTrue(idle.canAdvance(idle.generation))
        val held = idle.withTouch(true)
        assertFalse(held.canAdvance(idle.generation))
        assertFalse(held.canAdvance(held.generation))
        val released = held.withTouch(false)
        assertFalse(released.canAdvance(idle.generation))
        assertFalse(released.canAdvance(held.generation))
        assertTrue(released.canAdvance(released.generation))
    }

    @Test
    fun repeatedPointerStateDoesNotRestartTheDwellButQuickTapDoes() {
        val idle = HomeHeroTouchDwell()
        assertSame(idle, idle.withTouch(false))
        val pressed = idle.withTouch(true)
        assertSame(pressed, pressed.withTouch(true))
        val tapped = pressed.withTouch(false)
        assertFalse(tapped.canAdvance(idle.generation))
        assertTrue(tapped.canAdvance(tapped.generation))
    }
}
