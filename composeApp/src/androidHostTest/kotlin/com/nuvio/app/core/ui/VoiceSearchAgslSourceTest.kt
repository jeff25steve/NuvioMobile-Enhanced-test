package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertTrue

class VoiceSearchAgslSourceTest {

    @Test
    fun shaderDeclaresTheUniformsUsedByTheFrameClockRenderer() {
        val declarations = listOf(
            "uniform float2 resolution;",
            "uniform float phase;",
            "uniform float audioLevel;",
            "uniform float displayScale;",
            "uniform float visualScale;",
            "layout(color) uniform half4 tint;",
        )
        declarations.forEach { declaration ->
            assertTrue(VOICE_SEARCH_AGSL_SHADER.contains(declaration), "Missing AGSL uniform: $declaration")
        }
    }

    @Test
    fun shaderKeepsFourRibbonsAndThreeTravellingPackets() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("layer < 4"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("packet < 3"))
    }

    @Test
    fun rendererRetainsTheApiGateAndCanvasFallback() {
        assertTrue(VOICE_SEARCH_GPU_RENDERER_SOURCE.contains("Build.VERSION_CODES.TIRAMISU"))
        assertTrue(VOICE_SEARCH_GPU_RENDERER_SOURCE.contains("isLiquidRefractionSupported()"))
        assertTrue(VOICE_SEARCH_GPU_RENDERER_SOURCE.contains("runCatching { RuntimeShader(VOICE_SEARCH_AGSL_SHADER) }"))
        assertTrue(VOICE_SEARCH_GPU_RENDERER_SOURCE.contains("drawRect(shaderBrush)"))
    }

    @Test
    fun shaderUsesSharedRibbonAmplitudeLaneSpacingAndThicknessPulse() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("0.058 + activity * 0.245"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("0.045 * (0.28 + activity * 0.72)"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("0.025 + activity * 0.094"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("0.68 + 0.32 *"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("voiceShapeEnvelope(envelope)"))
    }

    @Test
    fun shaderKeepsUpperHighlightLowerContourAndAdditiveLight() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("float upperRim ="))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("float lowerContour ="))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("accumulatedColor * (0.78 + activity * 0.30)"))
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("accumulatedColor / max(totalDensity"))
    }

    @Test
    fun shaderUsesCenteredCoordinatesAndPremultipliedOutput() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("float y = position.y / safeResolution.y - 0.5;"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("float center = (carrier + detail) * amplitude * shapeEnvelope * fold +"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("half3 premultipliedColor = half3(finalColor * outputAlpha);"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("return half4(premultipliedColor, half(outputAlpha));"))
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("float center = 0.5 +"))
    }

    @Test
    fun shaderKeepsTheDeterministicParticleVeil() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("137.0"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("float particleRow = mod(sourceParticleIndex, 7.0) - 3.0;"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("float particleRibbonEnvelope ="))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("warmGlint"))
    }
}
