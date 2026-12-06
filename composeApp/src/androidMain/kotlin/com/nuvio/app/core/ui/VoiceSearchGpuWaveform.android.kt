package com.nuvio.app.core.ui

import android.graphics.Color as AndroidColor
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported

/**
 * One-pass Android voice surface. The RuntimeShader is remembered once and receives only the
 * current measured geometry, real microphone envelope, existing phase clock and Nuvio accent.
 * If AGSL is unavailable, the caller's detailed cached-path Canvas renderer remains live.
 */
@Composable
internal actual fun rememberVoiceSearchGpuWaveformModifier(
    level: State<Float>,
    phase: State<Float>,
    visualScale: Float,
    tint: Color,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isLiquidRefractionSupported()) {
        return Modifier
    }

    val shader = remember {
        runCatching { RuntimeShader(VOICE_SEARCH_AGSL_SHADER) }.getOrNull()
    } ?: return Modifier
    val shaderBrush = remember(shader) { ShaderBrush(shader) }

    return Modifier.drawWithCache {
        // Size and density only change with layout/display configuration; cache those uniforms.
        shader.setFloatUniform(
            "resolution",
            size.width.coerceAtLeast(1f),
            size.height.coerceAtLeast(1f),
        )
        shader.setFloatUniform("displayScale", density)

        onDrawWithContent {
            // These are snapshot states read only in the draw phase. Audio callbacks do not
            // trigger composition; they invalidate this drawing layer through the state reads.
            shader.setFloatUniform("phase", phase.value)
            shader.setFloatUniform("audioLevel", level.value.coerceIn(0f, 1f))
            shader.setFloatUniform("visualScale", visualScale.coerceIn(1f / 3f, 1f))
            shader.setColorUniform(
                "tint",
                AndroidColor.valueOf(tint.red, tint.green, tint.blue, tint.alpha),
            )

            // Use one GPU surface on supported devices; the caller retains the full Canvas
            // renderer as its fallback when the API gate or shader compilation is unavailable.
            drawRect(shaderBrush)
        }
    }
}

/**
 * AGSL implementation of the established four-ribbon / three-packet design. It computes a
 * compact 2.5D light surface directly at the output pixel; no intermediate content sampling,
 * off-screen RenderEffect pass, synthetic frequency bands or microphone-derived history.
 */
internal const val VOICE_SEARCH_AGSL_SHADER = """
    uniform float2 resolution;
    uniform float phase;
    uniform float audioLevel;
    uniform float displayScale;
    uniform float visualScale;
    layout(color) uniform half4 tint;

    const float kVoicePi = 3.14159265358979323846;

    float voicePacketPeak(float x) {
        float packetPeak = 0.0;
        float phaseCycle = phase / (2.0 * kVoicePi);
        for (int packet = 0; packet < 3; ++packet) {
            float center = fract(phaseCycle + float(packet) / 3.0);
            float packetDistance = (x - center) / 0.15;
            packetPeak = max(
                packetPeak,
                exp(-packetDistance * packetDistance)
            );
        }
        return packetPeak;
    }

    // Match the native iOS spindle envelope: broad enough to keep the travelling packets
    // visually connected, while still tapering cleanly to the horizontal beam at both ends.
    float voicePacketEnvelope(float x) {
        float packetPeak = voicePacketPeak(x);
        float edgeTaper = max(0.0, sin(kVoicePi * x));
        return (0.12 + packetPeak * 0.88) * edgeTaper;
    }

    float voiceShapeEnvelope(float envelope) {
        return envelope * (2.0 - envelope);
    }

    float voiceLayerDepth(float x, float layer) {
        return sin(x * kVoicePi * 2.4 + phase + layer * 2.1);
    }

    float voiceLayerPerspective(float depth) {
        return 0.88 + (depth + 1.0) * 0.06;
    }

    float3 voiceLayerColor(int layer, float3 accentTint) {
        float3 palette;
        if (layer == 0) {
            palette = float3(0.28, 0.62, 1.00);
        } else if (layer == 1) {
            palette = float3(0.30, 0.88, 1.00);
        } else if (layer == 2) {
            palette = float3(0.59, 0.50, 1.00);
        } else {
            palette = float3(0.94, 0.53, 0.86);
        }
        float accentWeight = layer == 0 ? 0.42 : 0.08;
        return mix(palette, accentTint, accentWeight);
    }

    float voiceParticleCenter(
        float particleX,
        float particleLayer,
        float activity,
        float envelope
    ) {
        float carrier = sin(
            particleX * kVoicePi * (2.65 + particleLayer * 0.16) +
                phase + particleLayer * 1.12
        );
        float detail = sin(
            particleX * kVoicePi * 5.1 + phase * 2.0 + particleLayer * 0.93
        ) * 0.22;
        float fold = 0.62 + 0.38 * sin(
            particleX * kVoicePi * 2.4 + phase + particleLayer * 0.72
        );
        float amplitude = 0.058 + activity * 0.245;
        float laneOffset = (particleLayer - 1.5) * 0.045 * (0.28 + activity * 0.72);
        float shapeEnvelope = voiceShapeEnvelope(envelope);
        return 0.5 + (carrier + detail) * amplitude * shapeEnvelope * fold +
            laneOffset * shapeEnvelope;
    }

    half4 main(float2 position) {
        float2 safeResolution = max(resolution, float2(1.0, 1.0));
        float x = clamp(position.x / safeResolution.x, 0.0, 1.0);
        // Pixel y and ribbon centrelines both use a coordinate space centred on zero.
        // Do not add 0.5 to the ribbon centre: that moves all four layers to the pill edge.
        float y = position.y / safeResolution.y - 0.5;
        float microphone = clamp(audioLevel, 0.0, 1.0);
        float activity = 0.16 + pow(microphone, 0.58) * 0.84;
        float envelope = voicePacketEnvelope(x);
        float packetPeak = voicePacketPeak(x);
        float taper = max(0.0, sin(kVoicePi * x));

        float3 accumulatedColor = float3(0.0);
        float totalDensity = 0.0;
        float3 accentTint = float3(tint.rgb);

        // Keep the Android light field in parity with the native iOS Metal renderer:
        // four independent ribbon layers, the same folds, width pulse and underside shading.
        for (int layer = 0; layer < 4; ++layer) {
            float index = float(layer);
            float carrier = sin(
                x * kVoicePi * (2.65 + index * 0.16) + phase + index * 1.12
            );
            float detail = sin(
                x * kVoicePi * 5.1 + phase * 2.0 + index * 0.93
            ) * 0.22;
            float fold = 0.62 + 0.38 * sin(
                x * kVoicePi * 2.4 + phase + index * 0.72
            );
            float amplitude = 0.058 + activity * 0.245;
            float layerOffset = (index - 1.5) * 0.045 * (0.28 + activity * 0.72);
            float shapeEnvelope = voiceShapeEnvelope(envelope);
            // Pixel y is centred at zero; both the ribbon and its lane offset use that space.
            float center = (carrier + detail) * amplitude * shapeEnvelope * fold +
                layerOffset * shapeEnvelope;

            float depth = voiceLayerDepth(x, index);
            float perspective = voiceLayerPerspective(depth);
            float thicknessPulse = 0.68 + 0.32 *
                (0.5 + 0.5 * sin(phase * 2.0 + index * 1.7));
            float layerThickness = 0.82 + 0.18 * mod(index, 2.0);
            float width = (0.025 + activity * 0.094) * envelope *
                thicknessPulse * layerThickness * perspective;
            width = max(width, 0.0012);

            // Signed distance preserves the brighter upper specular contour and darker lower edge.
            float normalizedDistance = (y - center) / width;
            float squaredDistance = normalizedDistance * normalizedDistance;
            float surfaceCore = exp(-squaredDistance * 1.25);
            float softBloom = exp(-squaredDistance * 0.16);
            float upperRim = exp(-pow((normalizedDistance + 0.42) / 0.30, 2.0));
            float lowerContour = exp(-pow((normalizedDistance - 0.54) / 1.10, 2.0));

            float3 layerColor = voiceLayerColor(layer, accentTint);
            float specular = pow(surfaceCore, 2.4) * (0.48 + 0.52 * perspective);
            float density = softBloom * (0.10 + activity * 0.13) +
                surfaceCore * (0.30 + activity * 0.42);
            density += lowerContour * 0.035 * (1.0 - depth * 0.25);
            accumulatedColor += layerColor *
                (softBloom * 0.13 + surfaceCore * 0.48 + specular * 0.36);
            accumulatedColor += float3(0.48, 0.76, 1.0) *
                upperRim * (0.018 + activity * 0.055);
            accumulatedColor = max(
                accumulatedColor - float3(0.025, 0.055, 0.12) * lowerContour * 0.035,
                float3(0.0)
            );
            totalDensity += density;
        }

        // Keep the same restrained moving packet bloom and central anchor filament as Metal.
        float packetVerticalGlow = exp(
            -pow(y / (0.075 + activity * 0.045), 2.0)
        );
        float packetBloom = packetPeak * taper * packetVerticalGlow *
            (0.025 + activity * 0.12);
        float filament = exp(-pow(y / 0.0065, 2.0));

        // Composite ribbon light additively. Density controls alpha, not RGB normalization.
        float3 finalColor = accumulatedColor * (0.78 + activity * 0.30);
        finalColor += float3(0.16, 0.58, 1.0) * packetBloom;
        finalColor += float3(0.20, 0.68, 1.0) *
            filament * (0.18 + activity * 0.18);

        // Invert the shared source-table x permutation (17^-1 mod 137 = 129).
        // This chooses the same evenly distributed active subset at every presentation scale.
        float particleCount = clamp(floor(137.0 * visualScale + 0.5), 36.0, 137.0);
        float particleSlot = min(136.0, floor(x * 137.0));
        float sourceParticleIndex = mod(particleSlot * 129.0, 137.0);
        float particleIndex = floor(
            (sourceParticleIndex * particleCount + 136.0) / 137.0
        );
        float selectedSourceIndex = floor(particleIndex * 137.0 / particleCount);
        float particleIsActive = 1.0 -
            step(0.5, abs(selectedSourceIndex - sourceParticleIndex));
        float particleX = (particleSlot + 0.5) / 137.0;
        float particleLayer = mod(sourceParticleIndex, 4.0);
        float particleRow = mod(sourceParticleIndex, 7.0) - 3.0;
        float particlePacketPeak = voicePacketPeak(particleX);
        float particleEdgeTaper = max(0.0, sin(kVoicePi * particleX));
        // The particle veil intentionally keeps the native seven-row sine taper.
        float particleRibbonEnvelope =
            (0.12 + particlePacketPeak * 0.88) * particleEdgeTaper;
        float particleBeamEnvelope =
            exp(-pow((particleX - 0.5) / 0.37, 2.0)) * particleEdgeTaper;
        float particleCenter = voiceParticleCenter(
            particleX,
            particleLayer,
            activity,
            particleRibbonEnvelope
        );
        float particleRipple = sin(phase * 2.0 + particleIndex * 2.31);
        float particleY = particleCenter +
            particleRow * (0.008 + activity * 0.022) * particleBeamEnvelope +
            particleRipple * (0.003 + activity * 0.009) * particleBeamEnvelope;

        float particleRadiusDp = 0.58 + mod(particleIndex, 4.0) * 0.16;
        float particleRadiusPx = particleRadiusDp * max(1.0, displayScale);
        float2 particleDeltaPx = float2(
            (x - particleX) * safeResolution.x,
            (y - (particleY - 0.5)) * safeResolution.y
        );
        float particleDistancePx = length(particleDeltaPx);
        float particleMask = 1.0 - smoothstep(
            particleRadiusPx * 0.62,
            particleRadiusPx,
            particleDistancePx
        );
        float particleShimmer = 0.46 + 0.54 * max(0.0, particleRipple);
        float particle = particleIsActive * particleMask * particleBeamEnvelope *
            particleShimmer * (0.045 + activity * 0.42);
        int particleColorIndex = int(mod(particleIndex, 4.0));
        float3 particleColor = voiceLayerColor(particleColorIndex, accentTint);
        float warmGlint = 1.0 - step(0.5, mod(particleIndex, 17.0));
        particleColor = mix(particleColor, float3(1.0, 0.76, 0.42), warmGlint);
        finalColor += particleColor * particle;

        float outputAlpha = clamp(
            totalDensity * 0.25 + packetBloom * 0.42 +
                filament * 0.18 + particle * 0.40,
            0.0,
            0.92
        );
        finalColor = clamp(finalColor, 0.0, 1.0);

        // Android's AGSL output contract is premultiplied alpha: RGB must be colour * alpha.
        half3 premultipliedColor = half3(finalColor * outputAlpha);
        return half4(premultipliedColor, half(outputAlpha));
    }
"""
