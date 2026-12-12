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
 * If AGSL is unavailable or fails to compile, the caller's existing Canvas renderer remains live.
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

            // This modifier is the Android 13+ renderer, not a bloom over the Canvas renderer.
            // Intentionally skip drawContent() so only one waveform is rasterized.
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

    float voicePacketEnvelope(float x) {
        float packetPeak = 0.0;
        float phaseCycle = phase / (2.0 * kVoicePi) + 1.0 / 6.0;
        for (int packet = 0; packet < 3; ++packet) {
            float center = fract(phaseCycle + float(packet) / 3.0);
            float packetDistance = (x - center) / 0.15;
            packetPeak = max(
                packetPeak,
                exp(-packetDistance * packetDistance)
            );
        }
        float edgeTaper = max(0.0, sin(kVoicePi * x));
        return (0.18 + packetPeak * 0.82) * edgeTaper;
    }

    float voiceShapeEnvelope(float envelope) {
        return envelope * (2.0 - envelope);
    }

    float voiceLayerDepth(float x, float layer) {
        return sin(x * kVoicePi * 2.4 + phase * (layer + 1.0) + layer * 2.1);
    }

    float voiceLayerPerspective(float depth) {
        return 0.88 + (depth + 1.0) * 0.06;
    }

    float3 voiceLayerColor(int layer, float3 accentTint) {
        if (layer == 0) {
            return mix(float3(0.28, 0.62, 1.00), accentTint, 0.42);
        }
        if (layer == 1) {
            return float3(0.30, 0.88, 1.00);
        }
        if (layer == 2) {
            return float3(0.59, 0.50, 1.00);
        }
        return float3(0.94, 0.53, 0.86);
    }

    float voiceParticleCenter(
        float particleX,
        float particleLayer,
        float activity,
        float envelope
    ) {
        float temporalPhase = phase * (particleLayer + 1.0);
        float carrier = sin(
            particleX * kVoicePi * (2.45 + particleLayer * 0.18) +
                temporalPhase + particleLayer * 1.12
        );
        float detail = sin(
            particleX * kVoicePi * (4.8 + particleLayer * 0.32) +
                temporalPhase * 2.0 + particleLayer * 0.93
        ) * 0.22;
        float fold = 0.62 + 0.38 * sin(
            particleX * kVoicePi * (2.2 + particleLayer * 0.12) +
                temporalPhase + particleLayer * 0.72
        );
        float amplitude = 0.058 + activity * 0.245;
        float laneOffset = (particleLayer - 1.5) * 0.045 *
            (0.28 + activity * 0.72);
        float shapeEnvelope = voiceShapeEnvelope(envelope);
        return 0.5 + (carrier + detail) * amplitude * shapeEnvelope * fold +
            laneOffset * shapeEnvelope;
    }

    half4 main(float2 position) {
        float2 safeResolution = max(resolution, float2(1.0, 1.0));
        float x = clamp(position.x / safeResolution.x, 0.0, 1.0);
        float y = position.y / safeResolution.y - 0.5;
        float microphone = clamp(audioLevel, 0.0, 1.0);
        float activity = 0.16 + pow(microphone, 0.58) * 0.84;
        float envelope = voicePacketEnvelope(x);
        float shapeEnvelope = voiceShapeEnvelope(envelope);

        float3 accumulatedColor = float3(0.0);
        float totalDensity = 0.0;
        float3 accentTint = float3(tint.rgb);

        // Independent harmonics share the true speech envelope but retain their own phase,
        // colour and depth so crossings read as separate translucent silk ribbons.
        for (int layer = 0; layer < 4; ++layer) {
            float index = float(layer);
            float temporalPhase = phase * (index + 1.0);
            float carrier = sin(
                x * kVoicePi * (2.45 + index * 0.18) +
                    temporalPhase + index * 1.12
            );
            float detail = sin(
                x * kVoicePi * (4.8 + index * 0.32) +
                    temporalPhase * 2.0 + index * 0.93
            ) * 0.22;
            float fold = 0.62 + 0.38 * sin(
                x * kVoicePi * (2.2 + index * 0.12) +
                    temporalPhase + index * 0.72
            );
            float amplitude = 0.058 + activity * 0.245;
            float layerOffset = (index - 1.5) * 0.045 *
                (0.28 + activity * 0.72);
            float center = 0.5 + (carrier + detail) * amplitude *
                shapeEnvelope * fold + layerOffset * shapeEnvelope;

            float depth = voiceLayerDepth(x, index);
            float perspective = voiceLayerPerspective(depth);
            float thicknessPulse = 0.68 + 0.32 *
                (0.5 + 0.5 * sin(phase * (index + 2.0) + index * 1.7));
            float layerThickness = 0.82 + 0.18 * mod(index, 2.0);
            float width = (0.032 + activity * 0.120) * envelope *
                thicknessPulse * layerThickness * perspective;
            width = max(width, 0.0005);

            float normalizedDistance = (y - center) / width;
            float squaredDistance = normalizedDistance * normalizedDistance;
            float surfaceCore = exp(-squaredDistance * 1.25);
            float softBloom = exp(-squaredDistance * 0.16);
            float upperRim = exp(-pow((normalizedDistance + 0.42) / 0.30, 2.0));
            float underside = exp(-pow((normalizedDistance - 0.54) / 1.10, 2.0));

            float facing = 0.48 + 0.52 * max(depth, 0.0);
            float specular = pow(surfaceCore, 2.4) *
                (0.48 + 0.52 * perspective) * facing;
            float density = softBloom * (0.10 + activity * 0.13) +
                surfaceCore * (0.30 + activity * 0.42) +
                underside * 0.035 * (1.0 - depth * 0.25);

            float3 layerColor = voiceLayerColor(layer, accentTint);
            accumulatedColor += layerColor *
                (softBloom * 0.13 + surfaceCore * 0.48 + specular * 0.36);
            accumulatedColor += float3(0.48, 0.76, 1.0) *
                upperRim * (0.018 + activity * 0.055);
            accumulatedColor += float3(0.025, 0.055, 0.12) *
                underside * 0.035;
            totalDensity += density;
        }

        // A small local packet halo and a narrow anchor line give the surface a clear silhouette
        // without the broad white centre ignition used by some web recreations.
        float packetVerticalGlow = exp(
            -pow(y / (0.075 + activity * 0.045), 2.0)
        );
        float packetBloom = envelope * packetVerticalGlow *
            (0.025 + activity * 0.12);
        float filament = exp(-pow(y / 0.009, 2.0));
        float filamentGlow = exp(-pow(y / 0.028, 2.0));

        float3 finalColor = accumulatedColor / max(totalDensity, 0.0001);
        finalColor += float3(0.16, 0.58, 1.0) * packetBloom;
        finalColor += float3(0.10, 0.38, 0.78) *
            filamentGlow * (0.08 + activity * 0.10);
        finalColor += float3(0.20, 0.68, 1.0) *
            filament * (0.22 + activity * 0.24);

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
        float particleEnvelope = voicePacketEnvelope(particleX);
        float particleEdgeTaper = max(0.0, sin(kVoicePi * particleX));
        float particleBeamEnvelope =
            exp(-pow((particleX - 0.5) / 0.37, 2.0)) * particleEdgeTaper;
        float particleCenter = voiceParticleCenter(
            particleX,
            particleLayer,
            activity,
            particleEnvelope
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
            totalDensity * 0.72 + packetBloom * 0.65 +
                filament * 0.42 + particle * 0.65,
            0.0,
            0.96
        );
        finalColor = clamp(finalColor, 0.0, 1.0);

        // Android's AGSL output contract is premultiplied alpha: RGB must be colour * alpha.
        half3 premultipliedColor = half3(finalColor * outputAlpha);
        return half4(premultipliedColor, half(outputAlpha));
    }
"""
