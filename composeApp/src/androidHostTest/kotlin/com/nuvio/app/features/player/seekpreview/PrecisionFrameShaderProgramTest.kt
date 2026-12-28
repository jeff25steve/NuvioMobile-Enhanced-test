package com.nuvio.app.features.player.seekpreview

import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.effect.GlShaderProgram
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrecisionFrameShaderProgramTest {
    @Test
    fun forwardsCapturedFrameAndRetainsInputUntilDownstreamReleasesOutput() {
        val events = mutableListOf<String>()
        val texture = GlTextureInfo(7, 8, 9, 2, 2)
        val shader = SeekPreviewFrameShaderProgram(
            captureFrame = { _, _, _ -> events += "capture" },
            onCaptureFailure = { throw AssertionError(it) },
        )
        shader.setInputListener(object : GlShaderProgram.InputListener {
            override fun onReadyToAcceptInputFrame() {
                events += "ready"
            }

            override fun onInputFrameProcessed(inputTexture: GlTextureInfo) {
                assertTrue(inputTexture === texture)
                events += "input-released"
            }
        })
        shader.setOutputListener(object : GlShaderProgram.OutputListener {
            override fun onOutputFrameAvailable(outputTexture: GlTextureInfo, presentationTimeUs: Long) {
                assertTrue(outputTexture === texture)
                assertEquals(42L, presentationTimeUs)
                events += "output"
            }
        })
        events.clear()

        shader.queueInputFrame(testGlObjectsProvider(), texture, 42L)

        assertEquals(listOf("capture", "output"), events)
        shader.releaseOutputFrame(texture)
        assertEquals(listOf("capture", "output", "input-released", "ready"), events)
    }

    @Test
    fun stillForwardsFrameWhenPrecisionCaptureFails() {
        val events = mutableListOf<String>()
        val texture = GlTextureInfo(7, 8, 9, 2, 2)
        val shader = SeekPreviewFrameShaderProgram(
            captureFrame = { _, _, _ -> throw IllegalStateException("readback failed") },
            onCaptureFailure = { events += "capture-failed" },
        )
        shader.setInputListener(object : GlShaderProgram.InputListener {
            override fun onReadyToAcceptInputFrame() {
                events += "ready"
            }

            override fun onInputFrameProcessed(inputTexture: GlTextureInfo) {
                events += "input-released"
            }
        })
        shader.setOutputListener(object : GlShaderProgram.OutputListener {
            override fun onOutputFrameAvailable(outputTexture: GlTextureInfo, presentationTimeUs: Long) {
                events += "output"
            }
        })
        events.clear()

        shader.queueInputFrame(testGlObjectsProvider(), texture, 42L)

        assertEquals(listOf("capture-failed", "output"), events)
        shader.releaseOutputFrame(texture)
        assertEquals(listOf("capture-failed", "output", "input-released", "ready"), events)
    }

    @Test
    fun skippedCaptureStillForwardsAndRearmsForFollowingFrames() {
        val events = mutableListOf<String>()
        val texture = GlTextureInfo(7, 8, 9, 2, 2)
        var captureEnabled = false
        val shader = SeekPreviewFrameShaderProgram(
            captureFrame = { _, _, _ -> events += "capture" },
            onCaptureFailure = { throw AssertionError(it) },
            shouldCapture = { captureEnabled },
        )
        shader.setInputListener(object : GlShaderProgram.InputListener {
            override fun onReadyToAcceptInputFrame() { events += "ready" }
            override fun onInputFrameProcessed(inputTexture: GlTextureInfo) { events += "released" }
        })
        shader.setOutputListener(object : GlShaderProgram.OutputListener {
            override fun onOutputFrameAvailable(outputTexture: GlTextureInfo, presentationTimeUs: Long) {
                events += "output"
            }
        })
        events.clear()
        shader.queueInputFrame(testGlObjectsProvider(), texture, 1L)
        shader.releaseOutputFrame(texture)
        captureEnabled = true
        shader.queueInputFrame(testGlObjectsProvider(), texture, 2L)
        shader.releaseOutputFrame(texture)
        assertEquals(listOf("output", "released", "ready", "capture", "output", "released", "ready"), events)
    }

    private fun testGlObjectsProvider(): GlObjectsProvider =
        Proxy.newProxyInstance(
            GlObjectsProvider::class.java.classLoader,
            arrayOf(GlObjectsProvider::class.java),
        ) { _, _, _ -> null } as GlObjectsProvider
}
