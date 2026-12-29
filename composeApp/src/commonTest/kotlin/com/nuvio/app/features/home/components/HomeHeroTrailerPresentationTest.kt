package com.nuvio.app.features.home.components

import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeHeroTrailerPresentationTest {
    @Test
    fun retiringSameUrlPresentationCannotChangeReplacementReadiness() {
        val source = TrailerPlaybackSource("https://example.invalid/video", "https://example.invalid/audio")
        val previous = HomeHeroTrailerPresentation(source)
        val replacement = HomeHeroTrailerPresentation(source.copy())
        val oldMount = HomeHeroTrailerMount()
        val newMount = HomeHeroTrailerMount()
        previous.attach(oldMount)
        replacement.attach(newMount)
        assertTrue(previous.publishReady(previous, oldMount, true))
        assertTrue(previous.outputReady)
        assertFalse(replacement.outputReady)
        assertFalse(previous.publishReady(replacement, oldMount, false))
        assertFalse(previous.publishReady(replacement, oldMount, true))
        assertFalse(replacement.outputReady)
        assertTrue(replacement.publishReady(replacement, newMount, true))
        assertTrue(replacement.outputReady)
        assertFalse(previous.publishReady(replacement, oldMount, false))
        assertTrue(replacement.outputReady)
        assertTrue(replacement.publishReady(replacement, newMount, false))
        assertFalse(replacement.outputReady)
        assertTrue(replacement.publishReady(replacement, newMount, true))
        assertTrue(replacement.outputReady)
        assertFalse(replacement.publishReady(null, newMount, false))
    }

    @Test
    fun remountOfSameSourceStartsCoveredAndRejectsLateOldLayoutEvents() {
        val presentation = HomeHeroTrailerPresentation(TrailerPlaybackSource("https://example.invalid/video"))
        val normal = HomeHeroTrailerMount()
        val adaptive = HomeHeroTrailerMount()
        assertFalse(presentation.publishReady(presentation, normal, true))
        presentation.attach(normal)
        assertTrue(presentation.publishReady(presentation, normal, true))
        assertTrue(presentation.outputReady)
        presentation.attach(normal)
        assertTrue(presentation.outputReady)

        presentation.attach(adaptive)
        assertFalse(normal.outputReady)
        assertFalse(presentation.outputReady)
        assertFalse(presentation.isCurrentMount(presentation, normal))
        assertFalse(presentation.publishReady(presentation, normal, true))
        presentation.detach(normal)
        assertFalse(presentation.outputReady)
        assertTrue(presentation.publishReady(presentation, adaptive, true))
        assertTrue(presentation.outputReady)
        assertFalse(presentation.publishReady(presentation, normal, false))
        presentation.detach(normal)
        assertTrue(presentation.outputReady)
        assertTrue(presentation.isCurrentMount(presentation, adaptive))

        presentation.detach(adaptive)
        assertFalse(presentation.outputReady)
        assertNull(presentation.currentMount)
        assertFalse(presentation.publishReady(presentation, adaptive, true))
        val nextNormal = HomeHeroTrailerMount()
        presentation.attach(nextNormal)
        assertFalse(presentation.outputReady)
        assertFalse(presentation.publishReady(presentation, adaptive, false))
        assertTrue(presentation.publishReady(presentation, nextNormal, true))
        assertTrue(presentation.outputReady)
    }
}
