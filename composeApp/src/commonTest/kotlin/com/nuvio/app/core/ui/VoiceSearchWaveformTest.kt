package com.nuvio.app.core.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceSearchWaveformTest {

    @Test
    fun initialPacketsAreBalancedAroundThePillCentre() {
        val centres = (0..2).map { voiceSearchPacketCenter(it, phase = 0f) }.sorted()

        assertEquals(1f / 6f, centres[0], 0.0001f)
        assertEquals(0.5f, centres[1], 0.0001f)
        assertEquals(5f / 6f, centres[2], 0.0001f)
        assertEquals(0.5f, centres.average().toFloat(), 0.0001f)
    }

    @Test
    fun waveformDrawingHeightIsCentredAndCappedAtThirtyDp() {
        assertEquals(30f, voiceSearchWaveformCanvasHeight(64f), 0.0001f)
        val compactHeight = voiceSearchWaveformCanvasHeight(56f)
        val smallestHeight = voiceSearchWaveformCanvasHeight(48f)

        assertTrue(compactHeight in 22f..30f)
        assertTrue(smallestHeight in 22f..compactHeight)
        assertTrue(compactHeight < 30f)
    }


    @Test
    fun ribbonLayerOffsetsAreBalancedAcrossFourStrands() {
        assertEquals(4, VOICE_SEARCH_WAVEFORM_RIBBON_COUNT)
        val offsets = (0 until VOICE_SEARCH_WAVEFORM_RIBBON_COUNT).map(::voiceSearchRibbonLayerOffset)
        assertEquals(
            listOf(-0.0675f, -0.0225f, 0.0225f, 0.0675f),
            offsets,
        )
        assertEquals(0f, offsets.sum(), 0.0001f)
    }

    @Test
    fun particleRadiusIsVisibleWithoutBecomingAConfettiField() {
        val expected = listOf(0.58f, 0.74f, 0.90f, 1.06f)
        val actual = (0 until 8).map(::voiceSearchParticleRadiusDp)
        assertEquals(expected + expected, actual)
    }

    @Test
    fun eachRibbonUsesItsOwnLoopSafeTemporalHarmonic() {
        val harmonics = (0 until VOICE_SEARCH_WAVEFORM_RIBBON_COUNT)
            .map(::voiceSearchRibbonTemporalHarmonic)

        assertEquals(listOf(1f, 2f, 3f, 4f), harmonics)
        assertEquals(VOICE_SEARCH_WAVEFORM_RIBBON_COUNT, harmonics.toSet().size)
    }

    @Test
    fun ribbonThicknessRemainsLegibleAcrossIndependentTemporalHarmonics() {
        val widths = (0 until VOICE_SEARCH_WAVEFORM_RIBBON_COUNT).map { strand ->
            voiceSearchRibbonPoint(
                inputLevel = 1f,
                progress = 0.5f,
                strand = strand,
                phase = 0.4f,
            ).halfWidth
        }

        assertTrue(widths.all { it in 0.07f..0.17f })
        assertTrue(widths.maxOrNull()!! - widths.minOrNull()!! < 0.08f)
    }

    @Test
    fun travellingPacketsRiseAboveTheContinuousFilament() {
        val phase = 0f
        val packetPeak = voiceSearchRibbonEnvelope(
            progress = voiceSearchPacketCenter(1, phase),
            phase = phase,
        )
        val packetGap = voiceSearchRibbonEnvelope(progress = 1f / 3f, phase = phase)
        assertTrue(packetPeak > packetGap)
        assertTrue(packetGap > 0f)
        assertTrue(packetGap < packetPeak * 0.5f)
    }

    @Test
    fun ribbonMotionEnvelopeKeepsTheWaveVisibleBetweenEnergyPackets() {
        val phase = 0f
        val gapEnvelope = voiceSearchRibbonEnvelope(progress = 1f / 3f, phase = phase)
        val gapMotionEnvelope = voiceSearchRibbonShapeEnvelope(gapEnvelope)

        assertTrue(gapMotionEnvelope > gapEnvelope * 1.5f)
        assertTrue(gapMotionEnvelope in 0.55f..1f)
        assertEquals(0f, voiceSearchRibbonShapeEnvelope(0f), 0.0001f)
        assertEquals(1f, voiceSearchRibbonShapeEnvelope(1f), 0.0001f)
        assertEquals(0f, voiceSearchRibbonShapeEnvelope(Float.NaN), 0.0001f)
    }

    @Test
    fun shaderParticlePermutationMatchesTheComposeSparseSubsetAtEveryScale() {
        for (activeCount in 36..137) {
            val expected = (0 until activeCount)
                .map { particle -> floor(particle * 137f / activeCount).toInt() }
                .toSet()
            val actual = (0 until 137).mapNotNull { slot ->
                val sourceParticle = (slot * 129) % 137
                val shaderIndex = floor(
                    (sourceParticle * activeCount + 136f) / 137f,
                ).toInt()
                val shaderSource = floor(shaderIndex * 137f / activeCount).toInt()
                sourceParticle.takeIf { shaderSource == sourceParticle }
            }.toSet()

            assertEquals(expected, actual, "Particle subset mismatch at $activeCount active points")
        }
    }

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
    fun ambientLightNeverCollapsesAndSpeechProgressivelyIntensifiesIt() {
        val silent = voiceSearchAmbientStrength(0f)
        val quiet = voiceSearchAmbientStrength(0.08f)
        val speaking = voiceSearchAmbientStrength(0.72f)
        assertEquals(0.16f, silent, 0.0001f)
        assertTrue(quiet > silent)
        assertTrue(speaking > quiet)
        assertEquals(0.16f, voiceSearchAmbientStrength(Float.NaN), 0.0001f)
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
    fun ambientFieldContinuesMovingWhenTheMicrophoneIsSilent() {
        val silentStrength = voiceSearchAmbientStrength(0f)
        val firstPacket = voiceSearchPacketCenter(0, 0f)
        val laterPacket = voiceSearchPacketCenter(0, kotlin.math.PI.toFloat())
        val firstCenter = voiceSearchRibbonPoint(0f, 0.3f, 2, 0f).centerY
        val laterCenter = voiceSearchRibbonPoint(0f, 0.3f, 2, kotlin.math.PI.toFloat()).centerY

        assertTrue(silentStrength > 0f)
        assertTrue(abs(laterPacket - firstPacket) > 0.45f)
        assertTrue(abs(laterCenter - firstCenter) > 0.01f)
    }

    @Test
    fun allFourLightSheetsHaveDistinctFiniteGeometry() {
        val points = (0..3).map { strand ->
            voiceSearchRibbonPoint(0.42f, 0.37f, strand, 0.8f)
        }

        assertTrue(points.map { it.centerY }.distinct().size > 3)
        assertTrue(points.all { it.centerY.isFinite() && it.halfWidth.isFinite() && it.depth.isFinite() })
    }

    @Test
    fun ribbonSurfaceHasRealThicknessThatRespondsToSpeech() {
        val quiet = voiceSearchRibbonPoint(0.02f, 0.5f, 0, 0.4f)
        val loud = voiceSearchRibbonPoint(0.9f, 0.5f, 0, 0.4f)

        assertTrue(quiet.halfWidth > 0f)
        assertTrue(loud.halfWidth > quiet.halfWidth)
    }

    @Test
    fun expandedRibbonUsesAVisiblePortionOfTheAvailableBarHeight() {
        val point = voiceSearchRibbonPoint(
            inputLevel = 0.9f,
            progress = 0.5f,
            strand = 1,
            phase = 0f,
        )

        assertTrue(point.halfWidth >= 0.05f)
        assertTrue(kotlin.math.abs(point.centerY - 0.5f) >= 0.05f)
    }

    @Test
    fun ribbonEnvelopeKeepsTheWaveContinuousBetweenEnergyPackets() {
        val middle = voiceSearchRibbonEnvelope(progress = 0.5f, phase = 0f)
        val quarter = voiceSearchRibbonEnvelope(progress = 1f / 3f, phase = 0f)

        assertTrue(middle >= 0.35f)
        assertTrue(quarter >= 0.35f)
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
    fun ribbonLightingRespondsToSurfaceOrientationAndDepth() {
        val frontFacing = voiceSearchRibbonSpecular(0f, 1f, 0)
        val grazing = voiceSearchRibbonSpecular(2.4f, -1f, 0)
        val rearFacing = voiceSearchRibbonSpecular(0f, -1f, 0)

        assertTrue(frontFacing > rearFacing)
        assertTrue(frontFacing > grazing)
        assertTrue(frontFacing in 0f..1f)
        assertTrue(rearFacing in 0f..1f)
    }

    @Test
    fun ribbonLightingRemainsFiniteForInvalidAndExtremeGeometry() {
        val invalid = voiceSearchRibbonSpecular(Float.NaN, Float.POSITIVE_INFINITY, 9)
        val extreme = voiceSearchRibbonSpecular(Float.MAX_VALUE, -Float.MAX_VALUE, -4)
        val invalidPerspective = voiceSearchRibbonPerspective(Float.NaN)

        assertTrue(invalid.isFinite() && invalid in 0f..1f)
        assertTrue(extreme.isFinite() && extreme in 0f..1f)
        assertTrue(invalidPerspective.isFinite() && invalidPerspective in 0.7f..1.3f)
    }

    @Test
    fun ribbonPerspectiveSeparatesNearAndFarSurfaceSegments() {
        val near = voiceSearchRibbonPerspective(1f)
        val far = voiceSearchRibbonPerspective(-1f)

        assertTrue(near > far)
        assertTrue(near in 0.7f..1.3f)
        assertTrue(far in 0.7f..1.3f)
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
    fun threeTravelingPacketsRemainEvenlySpacedAcrossTheEntireCycle() {
        for (step in 0..360) {
            val phase = (2.0 * kotlin.math.PI * step / 360.0).toFloat()
            val centers = (0..2).map { voiceSearchPacketCenter(it, phase) }
            for (first in centers.indices) {
                for (second in first + 1 until centers.size) {
                    val linearDistance = abs(centers[first] - centers[second])
                    val circularDistance = minOf(linearDistance, 1f - linearDistance)
                    assertEquals(1f / 3f, circularDistance, 0.001f)
                }
            }
        }
    }

    @Test
    fun travelingPacketsMoveAndFadeAtTheHorizontalWrap() {
        val start = voiceSearchPacketCenter(1, 0f)
        val halfway = voiceSearchPacketCenter(1, kotlin.math.PI.toFloat())
        assertTrue(abs(halfway - start) > 0.45f)
        assertEquals(0f, voiceSearchRibbonEnvelope(0f, 0.7f), 0.0001f)
        assertEquals(0f, voiceSearchRibbonEnvelope(1f, 0.7f), 0.0001f)
    }

    @Test
    fun ribbonDepthChangesLocallyAlongTheBeamAndOverTime() {
        val left = voiceSearchRibbonDepth(0.12f, strand = 0, phase = 0.4f)
        val right = voiceSearchRibbonDepth(0.72f, strand = 0, phase = 0.4f)
        val inverted = voiceSearchRibbonDepth(0.12f, strand = 0, phase = 0.4f + kotlin.math.PI.toFloat())
        assertTrue(abs(left - right) > 0.1f)
        assertEquals(-left, inverted, 0.0001f)
    }

    @Test
    fun particleEnvelopeCoversMostOfTheBaselineAndTapersAtItsEnds() {
        assertTrue(voiceSearchParticleEnvelope(0.5f) > voiceSearchParticleEnvelope(0.18f))
        assertTrue(voiceSearchParticleEnvelope(0.18f) > 0f)
        assertEquals(0f, voiceSearchParticleEnvelope(0f), 0.0001f)
        assertEquals(0f, voiceSearchParticleEnvelope(1f), 0.0001f)
    }


    @Test
    fun audioSmoothingUsesResponsiveAttackAndPauseResistantReleaseTimeConstants() {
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
    fun pcmRmsUsesTheSharedDbfsWindowAndClampsSilenceAndClipping() {
        assertEquals(0f, normalizeVoiceSearchPcmRms(0f), 0.0001f)
        assertTrue(normalizeVoiceSearchPcmRms(0.1f) > normalizeVoiceSearchPcmRms(0.01f))
        assertEquals(1f, normalizeVoiceSearchPcmRms(1f), 0.0001f)
    }

    @Test
    fun shortHighRefreshFrameDeltasPreserveElapsedTimeResponse() {
        val regularFrameDelta = 1f / 60f
        val highRefreshFrameDelta = 1f / 240f
        val regularFrameResponse = smoothVoiceSearchAudioLevel(
            currentLevel = 0f,
            targetLevel = 1f,
            deltaSeconds = regularFrameDelta,
        )
        var highRefreshResponse = 0f
        repeat(4) {
            highRefreshResponse = smoothVoiceSearchAudioLevel(
                currentLevel = highRefreshResponse,
                targetLevel = 1f,
                deltaSeconds = highRefreshFrameDelta,
            )
        }

        assertEquals(regularFrameResponse, highRefreshResponse, 0.0001f)
    }


    @Test
    fun reducedMotionUsesEventDrivenWaveformUpdatesInsteadOfAContinuousFrameClock() {
        assertTrue(voiceSearchWaveformUsesContinuousFrameClock(reduceMotion = false))
        assertTrue(!voiceSearchWaveformUsesContinuousFrameClock(reduceMotion = true))
    }

    @Test
    fun reducedMotionFreezesWaveformPhaseWhileAudioLevelRemainsAvailable() {
        assertEquals(0f, voiceSearchWaveformAnimationPhase(2.4f, reduceMotion = true))
        assertEquals(2.4f, voiceSearchWaveformAnimationPhase(2.4f, reduceMotion = false))
        val frozenPhase = voiceSearchWaveformAnimationPhase(2.4f, reduceMotion = true)
        val quiet = abs(voiceSearchWaveformDisplacement(0.05f, 0.2f, 0f, frozenPhase))
        val loud = abs(voiceSearchWaveformDisplacement(0.9f, 0.2f, 0f, frozenPhase))
        assertTrue(loud > quiet)
    }

    @Test
    fun compactAndExpandedBarsKeepWaveformInsideTheThirtyDpViewport() {
        assertEquals(24f, voiceSearchWaveformCanvasHeight(48f), 0.0001f)
        assertEquals(30f, voiceSearchWaveformCanvasHeight(64f), 0.0001f)
        assertEquals(22f, voiceSearchWaveformCanvasHeight(36f), 0.0001f)
    }

    @Test
    fun compactNavigationUsesProportionallySmallerWaveformAndThirtyHertzTarget() {
        val compact = voiceSearchWaveformPresentation(0.75f)

        assertEquals(0.75f, compact.scale, 0.0001f)
        assertEquals(72, compact.sampleCount)
        assertEquals(103, compact.particleCount)
        assertEquals(4, compact.depthBucketCount)
        assertEquals(33_333_333L, compact.frameIntervalNanos)
    }

    @Test
    fun expandedNavigationUsesFullGeometryAndSixtyHertzTarget() {
        val expanded = voiceSearchWaveformPresentation(1f)

        assertEquals(1f, expanded.scale, 0.0001f)
        assertEquals(96, expanded.sampleCount)
        assertEquals(137, expanded.particleCount)
        assertEquals(8, expanded.depthBucketCount)
        assertEquals(16_666_667L, expanded.frameIntervalNanos)
    }

    @Test
    fun compactInlineNavigationStillUsesCompactFrameCadence() {
        val compactInline = voiceSearchWaveformPresentation(
            scale = 48f / 52f,
            isExpanded = false,
        )

        assertEquals(89, compactInline.sampleCount)
        assertEquals(126, compactInline.particleCount)
        assertEquals(4, compactInline.depthBucketCount)
        assertEquals(33_333_333L, compactInline.frameIntervalNanos)
    }

    @Test
    fun narrowWaveformNeverRequestsFewerThanThirtyTwoSegments() {
        val narrow = voiceSearchWaveformPresentation(0.1f)

        assertEquals(1f / 3f, narrow.scale, 0.0001f)
        assertEquals(32, narrow.sampleCount)
        assertEquals(46, narrow.particleCount)
        assertEquals(4, narrow.depthBucketCount)
        assertEquals(33_333_333L, narrow.frameIntervalNanos)
    }

    @Test
    fun adaptiveSamplingLeavesUnusedBufferTailUntouched() {
        val phase = 0.83f
        val unusedSentinel = -1f
        val envelopes = FloatArray(97) { unusedSentinel }
        val centers = FloatArray(97) { unusedSentinel }
        val widths = FloatArray(97) { unusedSentinel }
        fillVoiceSearchRibbonEnvelopeSamples(phase, envelopes, sampleCount = 32)
        fillVoiceSearchRibbonSamples(
            inputStrength = voiceSearchRibbonStrength(0.73f),
            strand = 2,
            phase = phase,
            envelopeSamples = envelopes,
            centerSamples = centers,
            halfWidthSamples = widths,
            sampleCount = 32,
        )

        for (sample in listOf(10, 32)) {
            val point = voiceSearchRibbonPoint(
                inputLevel = 0.73f,
                progress = sample.toFloat() / 32,
                strand = 2,
                phase = phase,
            )
            assertEquals(point.centerY, centers[sample], 0.0001f)
            assertEquals(point.halfWidth, widths[sample], 0.0001f)
        }

        for (sample in 33 until envelopes.size) {
            assertEquals(unusedSentinel, envelopes[sample], 0.0001f)
            assertEquals(unusedSentinel, centers[sample], 0.0001f)
            assertEquals(unusedSentinel, widths[sample], 0.0001f)
        }
    }

    @Test
    fun cachedRibbonDepthSamplesMatchGridAndMidpointGeometry() {
        val phase = 0.83f
        val strand = 2
        val unusedSentinel = -9f
        val sampleDepths = FloatArray(97) { unusedSentinel }
        val midpointDepths = FloatArray(96) { unusedSentinel }

        fillVoiceSearchRibbonDepthSamples(
            strand = strand,
            phase = phase,
            sampleDepths = sampleDepths,
            midpointDepths = midpointDepths,
            sampleCount = 32,
        )

        for (sample in 0..32) {
            assertEquals(
                voiceSearchRibbonDepth(sample.toFloat() / 32f, strand, phase),
                sampleDepths[sample],
                0.0001f,
            )
        }
        for (sample in 0 until 32) {
            assertEquals(
                voiceSearchRibbonDepth((sample + 0.5f) / 32f, strand, phase),
                midpointDepths[sample],
                0.0001f,
            )
        }
        for (sample in 33 until sampleDepths.size) {
            assertEquals(unusedSentinel, sampleDepths[sample], 0.0001f)
        }
        for (sample in 32 until midpointDepths.size) {
            assertEquals(unusedSentinel, midpointDepths[sample], 0.0001f)
        }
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
