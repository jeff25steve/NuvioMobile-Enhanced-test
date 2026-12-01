package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceSearchMotionTest {
    @Test
    fun standardMotionUsesBriefFadesAndSpringPlacement() {
        val profile = voiceSearchMotionProfile(reduceMotion = false)

        assertEquals(170, profile.itemFadeInMillis)
        assertEquals(130, profile.itemFadeOutMillis)
        assertEquals(190, profile.contentFadeMillis)
        assertTrue(profile.itemPlacementEnabled)
        assertTrue(profile.animateFilterScroll)
    }

    @Test
    fun reducedMotionKeepsBriefFeedbackWithoutSpatialMovement() {
        val profile = voiceSearchMotionProfile(reduceMotion = true)

        assertEquals(110, profile.itemFadeInMillis)
        assertEquals(90, profile.itemFadeOutMillis)
        assertEquals(120, profile.contentFadeMillis)
        assertFalse(profile.itemPlacementEnabled)
        assertFalse(profile.animateFilterScroll)
    }
}
