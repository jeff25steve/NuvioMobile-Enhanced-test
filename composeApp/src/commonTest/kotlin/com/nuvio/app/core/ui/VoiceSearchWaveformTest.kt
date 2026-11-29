package com.nuvio.app.core.ui

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceSearchWaveformTest {
    @Test
    fun waveformRetainsAQuietVisibleCore() {
        val quiet = voiceSearchWaveformDisplacement(
            inputLevel = 0.01f,
            progress = 0.2f,
            strand = 0f,
            phase = 0f,
        )
        assertTrue(abs(quiet) > 0.001f)
    }

    @Test
    fun waveformEnergyGrowsWithMicrophoneLevel() {
        val quiet = abs(voiceSearchWaveformDisplacement(0.05f, 0.2f, 0f, 0f))
        val loud = abs(voiceSearchWaveformDisplacement(0.9f, 0.2f, 0f, 0f))
        assertTrue(loud > quiet)
    }

    @Test
    fun waveformEnvelopeSettlesAtBothEnds() {
        assertEquals(0f, voiceSearchWaveformDisplacement(0.8f, 0f, 0f, 0.4f), 0.0001f)
        assertEquals(0f, voiceSearchWaveformDisplacement(0.8f, 1f, 0f, 0.4f), 0.0001f)
    }

    @Test
    fun microphoneLevelsAreClampedToTheirSupportedRange() {
        assertEquals(
            voiceSearchWaveformDisplacement(0f, 0.2f, 0f, 0f),
            voiceSearchWaveformDisplacement(-1f, 0.2f, 0f, 0f),
        )
        assertEquals(
            voiceSearchWaveformDisplacement(1f, 0.2f, 0f, 0f),
            voiceSearchWaveformDisplacement(2f, 0.2f, 0f, 0f),
        )
    }

    @Test
    fun waveformPhaseWrapsWithoutAVisibleJump() {
        val fullCycle = (2.0 * kotlin.math.PI).toFloat()
        for (strand in 0..3) {
            val start = voiceSearchWaveformDisplacement(0.65f, 0.37f, strand.toFloat(), 0f)
            val end = voiceSearchWaveformDisplacement(0.65f, 0.37f, strand.toFloat(), fullCycle)
            assertEquals(start, end, 0.0001f)
        }
    }

    @Test
    fun ribbonSurfaceHasRealThicknessThatRespondsToSpeech() {
        val quiet = voiceSearchRibbonPoint(0.02f, 0.5f, 0, 0.4f)
        val loud = voiceSearchRibbonPoint(0.9f, 0.5f, 0, 0.4f)

        assertTrue(quiet.halfWidth > 0f)
        assertTrue(loud.halfWidth > quiet.halfWidth)
    }

    @Test
    fun ribbonSurfaceTapersToTheEnergyFilamentAtBothEnds() {
        for (progress in listOf(0f, 1f)) {
            val edge = voiceSearchRibbonPoint(0.9f, progress, 2, 1.1f)
            assertEquals(0f, edge.halfWidth, 0.0001f)
            assertEquals(0.5f, edge.centerY, 0.0001f)
        }
    }

    @Test
    fun ribbonsOccupyDistinctDepthLayers() {
        val positions = (0..3).map { strand ->
            voiceSearchRibbonPoint(0.8f, 0.43f, strand, 0.7f).centerY
        }
        assertTrue(positions.distinct().size > 1)
    }

    @Test
    fun ribbonSurfaceGeometryWrapsSeamlessly() {
        val fullCycle = (2.0 * kotlin.math.PI).toFloat()
        for (strand in 0..3) {
            val start = voiceSearchRibbonPoint(0.72f, 0.39f, strand, 0f)
            val end = voiceSearchRibbonPoint(0.72f, 0.39f, strand, fullCycle)
            assertEquals(start.centerY, end.centerY, 0.0001f)
            assertEquals(start.halfWidth, end.halfWidth, 0.0001f)
            assertEquals(start.depth, end.depth, 0.0001f)
        }
    }

    @Test
    fun ribbonSurfaceGeometryClampsMicrophoneInput() {
        assertEquals(
            voiceSearchRibbonPoint(0f, 0.37f, 1, 0.2f),
            voiceSearchRibbonPoint(-1f, 0.37f, 1, 0.2f),
        )
        assertEquals(
            voiceSearchRibbonPoint(1f, 0.37f, 1, 0.2f),
            voiceSearchRibbonPoint(2f, 0.37f, 1, 0.2f),
        )
    }
}
