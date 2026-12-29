package com.nuvio.app.features.details.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroTrailerFirstFrameTest {
    @Test
    fun playerReadyAloneCannotRevealUntilActualFrameOnAttachedOutput() {
        val session = HeroTrailerPositionSession()
        // Player.STATE_READY has no rendered pixels; the initial session remains covered.
        assertFalse(session.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.onRenderedFrame(outputAttached = false, playerTerminal = false))
        assertFalse(session.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun backgroundAndSurfaceDetachmentRequireValidFrameBeforeReveal() {
        val session = HeroTrailerPositionSession()
        assertTrue(session.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertFalse(session.canRevealFrame(outputAttached = true, lifecycleStarted = false, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, lifecycleStarted = false, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        session.onOutputDetached()
        assertFalse(session.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.onRenderedFrame(outputAttached = false, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        // Reattached texture may be shown, but outer poster-ready notification is once per player.
        assertFalse(session.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun terminalAndReplacementSessionsCannotReportStaleReadiness() {
        val old = HeroTrailerPositionSession()
        val replacement = HeroTrailerPositionSession()
        assertTrue(old.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertTrue(old.markTerminal())
        assertFalse(old.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(old.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(old.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertFalse(replacement.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(replacement.onRenderedFrame(outputAttached = true, playerTerminal = true))
        assertFalse(replacement.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(replacement.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertFalse(replacement.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = true))
        assertFalse(replacement.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = true))
        assertTrue(replacement.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(replacement.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun disposedOldSessionCannotRevealReplacementTexture() {
        val old = HeroTrailerPositionSession()
        old.dispose(123L, playerTerminal = false) {}
        val replacement = HeroTrailerPositionSession()
        assertFalse(old.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertFalse(old.canRevealFrame(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(replacement.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(replacement.onRenderedFrame(outputAttached = true, playerTerminal = false))
        assertTrue(replacement.markReadyReported(outputAttached = true, lifecycleStarted = true, playerTerminal = false))
    }
}
