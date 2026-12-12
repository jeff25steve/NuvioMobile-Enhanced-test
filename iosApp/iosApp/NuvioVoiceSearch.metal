#include <metal_stdlib>
using namespace metal;

constexpr float kNuvioPi = 3.14159265358979323846;

struct NuvioVoiceSearchVertexOut {
    float4 position [[position]];
    float2 uv;
};

struct NuvioVoiceSearchWaveUniforms {
    float2 resolution;
    float time;
    float audioLevel;
    float displayScale;
    float visualScale;
    float4 tint;
};

vertex NuvioVoiceSearchVertexOut nuvioVoiceSearchVertex(uint vertexID [[vertex_id]]) {
    constexpr float2 positions[3] = {
        float2(-1.0, -1.0),
        float2( 3.0, -1.0),
        float2(-1.0,  3.0)
    };
    // Match the oversized full-screen triangle to normalized [0, 1] UVs.
    constexpr float2 coordinates[3] = {
        float2(0.0, 0.0),
        float2(2.0, 0.0),
        float2(0.0, 2.0)
    };
    NuvioVoiceSearchVertexOut output;
    output.position = float4(positions[vertexID], 0.0, 1.0);
    output.uv = coordinates[vertexID];
    return output;
}

float nuvioVoiceSearchHash(float2 point) {
    return fract(sin(dot(point, float2(127.1, 311.7))) * 43758.5453);
}

float3 nuvioVoiceSearchLayerColor(int layer, float3 accentTint) {
    const float3 palette[4] = {
        float3(0.28, 0.62, 1.00),
        float3(0.30, 0.88, 1.00),
        float3(0.59, 0.50, 1.00),
        float3(0.94, 0.53, 0.86)
    };
    float accentWeight = layer == 0 ? 0.42 : 0.08;
    return mix(palette[layer], accentTint, accentWeight);
}

fragment half4 nuvioVoiceSearchFragment(
    NuvioVoiceSearchVertexOut input [[stage_in]],
    constant NuvioVoiceSearchWaveUniforms& uniforms [[buffer(0)]]
) {
    float2 uv = input.uv;
    float x = clamp(uv.x, 0.0, 1.0);
    float y = uv.y - 0.5;
    float time = uniforms.time;
    float microphone = clamp(uniforms.audioLevel, 0.0, 1.0);
    float activity = 0.16 + pow(microphone, 0.58) * 0.84;
    float taper = max(0.0, sin(kNuvioPi * x));

    // The packet centres wrap at 120-degree intervals, matching the native path renderers.
    float packetPhase = time / 4.8 + 1.0 / 6.0;
    float packetEnvelope = 0.0;
    for (int packet = 0; packet < 3; ++packet) {
        float packetPosition = fract(packetPhase + float(packet) / 3.0);
        float packetDistance = (x - packetPosition) / 0.15;
        packetEnvelope = max(packetEnvelope, exp(-packetDistance * packetDistance));
    }
    float ribbonEnvelope = (0.18 + packetEnvelope * 0.82) * taper;
    float phase = time * (2.0 * M_PI_F / 4.8);

    float verticalAmplitude = 0.058 + activity * 0.245;
    float3 accumulatedColor = float3(0.0);
    float totalDensity = 0.0;

    // Four balanced ribbons preserve the shared 2.5D silhouette with one-third fewer
    // per-fragment layer evaluations than the previous six-ribbon pass.
    for (int layer = 0; layer < 4; ++layer) {
        float index = float(layer);
        float temporalPhase = phase * (index + 1.0);
        float carrier = sin(
            x * M_PI_F * (2.45 + index * 0.18) + temporalPhase + index * 1.12
        );
        float detail = sin(
            x * M_PI_F * (4.8 + index * 0.32) + temporalPhase * 2.0 + index * 0.93
        ) * 0.22;
        float fold = 0.62 + 0.38 * sin(
            x * M_PI_F * (2.2 + index * 0.12) + temporalPhase + index * 0.72
        );
        float layerOffset = (index - 1.5) * 0.045 * (0.28 + activity * 0.72);
        float center = (carrier + detail) * verticalAmplitude * ribbonEnvelope * fold +
            layerOffset * ribbonEnvelope;
        float depth = sin(x * M_PI_F * 2.4 + temporalPhase + index * 2.1);
        float perspective = 0.88 + (depth + 1.0) * 0.06;
        float width = (0.032 + activity * 0.120) * ribbonEnvelope *
            (0.80 + 0.20 * sin(phase * (index + 2.0) + index * 1.6)) * perspective;
        width = max(width, 0.0012);

        float normalizedDistance = (y - center) / width;
        float squaredDistance = normalizedDistance * normalizedDistance;
        float surfaceCore = exp(-squaredDistance * 1.25);
        float softBloom = exp(-squaredDistance * 0.16);
        float upperRim = exp(-pow((normalizedDistance + 0.42) / 0.30, 2.0));
        float underside = exp(-pow((normalizedDistance - 0.54) / 1.10, 2.0));

        float3 layerColor = nuvioVoiceSearchLayerColor(layer, uniforms.tint.rgb);
        float specular = pow(surfaceCore, 2.4) * (0.48 + 0.52 * perspective);
        float density = softBloom * (0.10 + activity * 0.13) +
            surfaceCore * (0.30 + activity * 0.42);
        density += underside * 0.035 * (1.0 - depth * 0.25);
        accumulatedColor += layerColor * (softBloom * 0.13 + surfaceCore * 0.48 + specular * 0.36);
        accumulatedColor += float3(0.48, 0.76, 1.0) *
            upperRim * (0.018 + activity * 0.055);
        accumulatedColor += float3(0.025, 0.055, 0.12) * underside * 0.035;
        totalDensity += density;
    }

    // A restrained packet-local bloom creates motion along the beam without a fixed white hotspot.
    float packetVerticalGlow = exp(-pow(y / (0.075 + activity * 0.045), 2.0));
    float packetBloom = packetEnvelope * taper * packetVerticalGlow * (0.025 + activity * 0.12);
    float filament = exp(-pow(y / 0.009, 2.0));
    float filamentGlow = exp(-pow(y / 0.028, 2.0));

    float3 color = accumulatedColor * (0.78 + activity * 0.30);
    color += float3(0.16, 0.58, 1.0) * packetBloom;
    color += float3(0.10, 0.38, 0.78) * filamentGlow * (0.08 + activity * 0.10);
    color += float3(0.20, 0.68, 1.0) * filament * (0.22 + activity * 0.24);

    // One deterministic point per x slot gives the shader the same 137-point, seven-row
    // veil as the Compose and Core Graphics renderers without a per-fragment particle loop.
    float particleCount = clamp(round(137.0 * uniforms.visualScale), 36.0, 137.0);
    float particleSlot = min(136.0, floor(x * 137.0));
    // Invert the shared source-table x permutation (17^-1 mod 137 = 129).
    // This lets the shader select the same sparse active subset as Compose/Core Graphics.
    float sourceParticleIndex = fmod(particleSlot * 129.0, 137.0);
    // ceil(source * count / 137), expressed with integer-valued float arithmetic so
    // it inverts floor(slot * 137 / count) for every supported compact particle count.
    float particleIndex = floor((sourceParticleIndex * particleCount + 136.0) / 137.0);
    float selectedSourceIndex = floor(particleIndex * 137.0 / particleCount);
    float particleIsActive = 1.0 - step(0.5, abs(selectedSourceIndex - sourceParticleIndex));
    float particleX = (particleSlot + 0.5) / 137.0;
    float particleStrand = fmod(sourceParticleIndex, 4.0);
    float particleRow = fmod(sourceParticleIndex, 7.0) - 3.0;

    float particlePacketPeak = 0.0;
    for (int packet = 0; packet < 3; ++packet) {
        float packetPosition = fract(packetPhase + float(packet) / 3.0);
        float packetDistance = (particleX - packetPosition) / 0.15;
        particlePacketPeak = max(
            particlePacketPeak,
            exp(-packetDistance * packetDistance)
        );
    }
    float particleEdgeTaper = max(0.0, sin(kNuvioPi * particleX));
    float particleRibbonEnvelope =
        (0.18 + particlePacketPeak * 0.82) * particleEdgeTaper;
    // The points follow the ribbons, but their vertical spread uses the broader veil envelope.
    float particleBeamEnvelope = exp(-pow((particleX - 0.5) / 0.37, 2.0)) *
        particleEdgeTaper;

    float particleTemporalPhase = phase * (particleStrand + 1.0);
    float particleCarrier = sin(
        particleX * M_PI_F * (2.45 + particleStrand * 0.18) +
            particleTemporalPhase + particleStrand * 1.12
    );
    float particleDetail = sin(
        particleX * M_PI_F * (4.8 + particleStrand * 0.32) +
            particleTemporalPhase * 2.0 + particleStrand * 0.93
    ) * 0.22;
    float particleFold = 0.62 + 0.38 * sin(
        particleX * M_PI_F * (2.2 + particleStrand * 0.12) +
            particleTemporalPhase + particleStrand * 0.72
    );
    float particleCenter = 0.5 +
        (particleCarrier + particleDetail) * verticalAmplitude *
            particleRibbonEnvelope * particleFold +
        (particleStrand - 1.5) * 0.045 * (0.28 + activity * 0.72) * particleRibbonEnvelope;
    float particleRipple = sin(phase * 2.0 + particleIndex * 2.31);
    float particleY = particleCenter +
        particleRow * (0.008 + activity * 0.022) * particleBeamEnvelope +
        particleRipple * (0.003 + activity * 0.009) * particleBeamEnvelope;

    float particleRadiusDp = 0.58 + fmod(particleIndex, 4.0) * 0.16;
    float particleRadiusPx = particleRadiusDp * max(1.0, uniforms.displayScale);
    float2 particleDeltaPx = float2(
        (x - particleX) * uniforms.resolution.x,
        (y - (particleY - 0.5)) * uniforms.resolution.y
    );
    float particleDistancePx = length(particleDeltaPx);
    float particleMask = 1.0 - smoothstep(
        particleRadiusPx * 0.62,
        particleRadiusPx,
        particleDistancePx
    );
    float particleShimmer = 0.46 + 0.54 * max(0.0, particleRipple);
    float particle = particleIsActive * particleMask * particleBeamEnvelope * particleShimmer *
        (0.045 + activity * 0.42);
    int particleColorIndex = int(fmod(particleIndex, 4.0));
    float3 particleColor = nuvioVoiceSearchLayerColor(particleColorIndex, uniforms.tint.rgb);
    float warmGlint = 1.0 - step(0.5, fmod(particleIndex, 17.0));
    particleColor = mix(particleColor, float3(1.00, 0.76, 0.42), warmGlint);
    color += particleColor * particle;

    float alpha = clamp(totalDensity * 0.72 + packetBloom * 0.65 +
        filament * 0.42 + particle * 0.65, 0.0, 0.96);
    color = clamp(color, 0.0, 1.0);
    return half4(half3(color * alpha), half(alpha));
}
