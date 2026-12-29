package com.nuvio.app.features.details.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroTrailerFirstFrameTest {
    @Test
    fun playerReadyAloneCannotRevealUntilActualFrameOnAttachedOutput() {
        val session = HeroTrailerPositionSession()
        // Player.STATE_READY has no rendered pixels; the initial session remains covered.
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.onRenderedFrame(outputAttached = false, outputAvailable = false, playerTerminal = false))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun backgroundAndSurfaceDetachmentRequireValidFrameBeforeReveal() {
        val session = HeroTrailerPositionSession()
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = false, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = false, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        session.onOutputDetached()
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.onRenderedFrame(outputAttached = false, outputAvailable = false, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        // Reattached texture may be shown, but outer poster-ready notification is once per player.
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun terminalAndReplacementSessionsCannotReportStaleReadiness() {
        val old = HeroTrailerPositionSession()
        val replacement = HeroTrailerPositionSession()
        assertTrue(old.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(old.markTerminal())
        assertFalse(old.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(old.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(old.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertFalse(replacement.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(replacement.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = true))
        assertFalse(replacement.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(replacement.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertFalse(replacement.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = true))
        assertFalse(replacement.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = true))
        assertTrue(replacement.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(replacement.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun disposedOldSessionCannotRevealReplacementTexture() {
        val old = HeroTrailerPositionSession()
        old.dispose(123L, playerTerminal = false) {}
        val replacement = HeroTrailerPositionSession()
        assertFalse(old.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertFalse(old.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(replacement.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(replacement.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(replacement.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
    }
    @Test
    fun implicitTextureLossHidesVideoUntilTheSamePlayerRendersAgain() {
        val session = HeroTrailerPositionSession()
        // Media3 reports 0x0 when attaching a TextureView without a surface.
        // Initial absence must not prevent a subsequent actual first frame.
        assertTrue(session.onOutputSizeChanged(0, 0))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.onOutputSizeChanged(1920, 1080))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))

        // Unknown dimensions are not an implicit detach. A normal resize
        // does not invalidate pixels or require another first-frame event.
        assertFalse(session.onOutputSizeChanged(-1, -1))
        assertFalse(session.onOutputSizeChanged(1280, 720))
        assertTrue(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))

        // The TextureView remains attached to this player, but its actual
        // SurfaceTexture was destroyed. The poster must cover the unavailable
        // output until Media3 reports the replacement output's first frame.
        assertTrue(session.onOutputSizeChanged(0, 0))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.onOutputSizeChanged(1280, 720))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        // Recreated output may show, but outer ready notification remains once per exact player.
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun boundButUnavailableTextureCannotAcceptOrRevealFrame() {
        val session = HeroTrailerPositionSession()
        assertFalse(session.onRenderedFrame(outputAttached = true, outputAvailable = false, playerTerminal = false))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = false, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = false, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun genuinelyNewBindingInvalidatesPriorFrameWithoutResettingReadyNotification() {
        val session = HeroTrailerPositionSession()
        assertTrue(session.beginOutputBinding(alreadyAttached = false, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        // Recomposition / repeat attachment must neither rebind nor hide an existing valid output.
        assertFalse(session.beginOutputBinding(alreadyAttached = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        // Replacement may have identical dimensions, so do not depend on a 0x0 notification.
        assertTrue(session.beginOutputBinding(alreadyAttached = false, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.beginOutputBinding(alreadyAttached = false, lifecycleStarted = false, playerTerminal = false))
        assertFalse(session.beginOutputBinding(alreadyAttached = false, lifecycleStarted = true, playerTerminal = true))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(session.canRevealFrame(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markTerminal())
        assertFalse(session.beginOutputBinding(alreadyAttached = false, lifecycleStarted = true, playerTerminal = false))
    }

    @Test
    fun outputVisibilityReportsEachRealRevealAndLossButLegacyReadyOnlyOnce() {
        val session = HeroTrailerPositionSession()
        assertFalse(session.markOutputHidden())
        assertFalse(session.markOutputVisible(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertFalse(session.markOutputVisible(outputAttached = true, outputAvailable = false, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markOutputVisible(outputAttached = true, outputAvailable = true, lifecycleStarted = false, playerTerminal = false))
        assertTrue(session.markOutputVisible(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markOutputVisible(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))

        session.onOutputDetached()
        assertTrue(session.markOutputHidden())
        assertFalse(session.markOutputHidden())
        assertFalse(session.markOutputVisible(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.onRenderedFrame(outputAttached = true, outputAvailable = true, playerTerminal = false))
        assertTrue(session.markOutputVisible(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertFalse(session.markReadyReported(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
        assertTrue(session.markTerminal())
        assertTrue(session.markOutputHidden())
        assertFalse(session.markOutputHidden())
        assertFalse(session.markOutputVisible(outputAttached = true, outputAvailable = true, lifecycleStarted = true, playerTerminal = false))
    }

}
