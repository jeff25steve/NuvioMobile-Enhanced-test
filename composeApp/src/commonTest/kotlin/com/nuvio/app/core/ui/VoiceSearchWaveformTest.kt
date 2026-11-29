package com.nuvio.app.core.ui

import kotlin.math.abs
import kotlin.math.exp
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
    @Test
    fun threeBraidedEnergyPacketsOccupyDifferentPartsOfTheBaseline() {
        val inputLevel = 0.9f
        val left = voiceSearchRibbonPoint(inputLevel, 0.136f, 0, 0f)
        val middle = voiceSearchRibbonPoint(inputLevel, 0.5f, 0, 0f)
        val right = voiceSearchRibbonPoint(inputLevel, 0.864f, 0, 0f)

        assertTrue(left.halfWidth > 0.004f)
        assertTrue(middle.halfWidth > 0.01f)
        assertTrue(right.halfWidth > 0.004f)
    }

    @Test
    fun energyPacketsTravelAlongTheBaselineInsteadOfStayingInTheCentre() {
        val startLeft = voiceSearchRibbonPoint(0.9f, 0.136f, 0, 0f).halfWidth
        val movedLeft = voiceSearchRibbonPoint(0.9f, 0.136f, 0, (kotlin.math.PI / 2).toFloat()).halfWidth
        assertTrue(startLeft > movedLeft)
    }

    @Test
    fun particleEnvelopeCoversMostOfTheBaselineAndTapersAtItsEnds() {
        assertTrue(voiceSearchParticleEnvelope(0.5f) > voiceSearchParticleEnvelope(0.18f))
        assertTrue(voiceSearchParticleEnvelope(0.18f) > 0f)
        assertEquals(0f, voiceSearchParticleEnvelope(0f), 0.0001f)
        assertEquals(0f, voiceSearchParticleEnvelope(1f), 0.0001f)
    }


    @Test
    fun audioSmoothingUsesMatchingExponentialAttackAndReleaseTimeConstants() {
        val frameDeltaSeconds = 1f / 30f
        val expectedAttack = (1f - exp(-frameDeltaSeconds / 0.050f))
        val expectedRelease = exp(-frameDeltaSeconds / 0.185f)

        assertEquals(
            expectedAttack,
            smoothVoiceSearchAudioLevel(0f, 1f, frameDeltaSeconds),
            0.0001f,
        )
        assertEquals(
            expectedRelease,
            smoothVoiceSearchAudioLevel(1f, 0f, frameDeltaSeconds),
            0.0001f,
        )
    }

    @Test
    fun ribbonEnvelopeSamplesMatchTheSinglePositionEnvelope() {
        val phase = 1.17f
        val samples = FloatArray(53)
        fillVoiceSearchRibbonEnvelopeSamples(phase, samples)

        for (sample in samples.indices) {
            val progress = sample.toFloat() / (samples.size - 1)
            assertEquals(
                voiceSearchRibbonEnvelope(progress, phase),
                samples[sample],
                0.0001f,
            )
        }
    }

    @Test
    fun preallocatedRibbonBuffersMatchSinglePointGeometry() {
        val centers = FloatArray(53)
        val widths = FloatArray(53)
        val phase = 0.83f
        val envelopes = FloatArray(53)
        fillVoiceSearchRibbonEnvelopeSamples(phase, envelopes)
        val depth = fillVoiceSearchRibbonSamples(
            inputStrength = voiceSearchRibbonStrength(0.73f),
            strand = 2,
            phase = phase,
            envelopeSamples = envelopes,
            centerSamples = centers,
            halfWidthSamples = widths,
        )

        for (sample in centers.indices) {
            val point = voiceSearchRibbonPoint(
                inputLevel = 0.73f,
                progress = sample.toFloat() / (centers.size - 1),
                strand = 2,
                phase = 0.83f,
            )
            assertEquals(point.centerY, centers[sample], 0.0001f)
            assertEquals(point.halfWidth, widths[sample], 0.0001f)
        }
        assertEquals(
            voiceSearchRibbonPoint(0.73f, 0.5f, 2, 0.83f).depth,
            depth,
            0.0001f,
        )
    }

}
