package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertTrue

class VoiceSearchAgslSourceTest {

    @Test
    fun shaderStartsItsThreePacketsInABalancedCentredLayout() {
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "phase / (2.0 * kVoicePi) + 1.0 / 6.0",
            ),
        )
    }

    @Test
    fun shaderKeepsTheWaveVisibleAgainstTheLiquidGlassSurface() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("totalDensity * 0.72"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("filament * 0.42"))
    }


    @Test
    fun shaderUsesLoopSafeIndependentRibbonMotion() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("phase * (index + 1.0)"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("phase * (particleLayer + 1.0)"))
    }

    @Test
    fun shaderDeclaresTheUniformsUsedByTheFrameClockRenderer() {
        val uniforms = listOf(
            "uniform float2 resolution;",
            "uniform float phase;",
            "uniform float audioLevel;",
            "uniform float displayScale;",
            "uniform float visualScale;",
            "layout(color) uniform half4 tint;",
        )

        uniforms.forEach { declaration ->
            assertTrue(
                VOICE_SEARCH_AGSL_SHADER.contains(declaration),
                "Missing AGSL uniform: $declaration",
            )
        }
    }

    @Test
    fun shaderUsesFourRibbonsAndThreeTravellingPackets() {
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("layer < 4"))
        assertTrue(VOICE_SEARCH_AGSL_SHADER.contains("packet < 3"))
    }

    @Test
    fun shaderReturnsPremultipliedTransparentPixels() {
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "half3 premultipliedColor = half3(finalColor * outputAlpha);",
            ),
        )
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "return half4(premultipliedColor, half(outputAlpha));",
            ),
        )
    }

    @Test
    fun directShaderDoesNotSampleASecondContentLayer() {
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("uniform shader content;"))
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("content.eval("))
    }
}
