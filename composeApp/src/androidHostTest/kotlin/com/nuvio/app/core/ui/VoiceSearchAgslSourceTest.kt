package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertTrue

class VoiceSearchAgslSourceTest {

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
    fun `shader preserves additive ribbon energy and the shared spindle taper`() {
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "accumulatedColor * (0.78 + activity * 0.30)",
            ),
            "Ribbon light must remain additive like the native Metal renderer.",
        )
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "pow(max(0.0, sin(kVoicePi * x)), 0.72)",
            ),
            "The packet envelope must keep the same broad spindle taper as the native renderer.",
        )
        assertTrue(
            !VOICE_SEARCH_AGSL_SHADER.contains("accumulatedColor / max(totalDensity"),
            "Averaging the layer energy makes the Android wave too dim.",
        )
    }

    @Test
    fun `ribbon centrelines use the same zero-centred coordinates as Metal`() {
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "float y = position.y / safeResolution.y - 0.5;",
            ),
        )
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "float center = (carrier + detail) * amplitude * envelope * fold +",
            ),
        )
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "layerOffset * envelope;",
            ),
        )
        assertTrue(
            !VOICE_SEARCH_AGSL_SHADER.contains("float center = 0.5 +"),
            "The extra half-height offset moves the ribbons to the pill edge.",
        )
    }

    @Test
    fun `ribbon shading uses the native underside and specular response`() {
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "-pow((y - center + width * 0.42) / (width * 2.5), 2.0)",
            ),
        )
        assertTrue(
            VOICE_SEARCH_AGSL_SHADER.contains(
                "pow(surfaceCore, 2.4) * (0.48 + 0.52 * perspective)",
            ),
        )
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("upperRim"))
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("float facing ="))
    }

    @Test
    fun directShaderDoesNotSampleASecondContentLayer() {
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("uniform shader content;"))
        assertTrue(!VOICE_SEARCH_AGSL_SHADER.contains("content.eval("))
    }
}
