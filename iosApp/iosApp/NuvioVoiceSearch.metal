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
    const float3 palette[6] = {
        float3(0.28, 0.62, 1.00),
        float3(0.30, 0.88, 1.00),
        float3(0.59, 0.50, 1.00),
        float3(0.94, 0.53, 0.86),
        float3(1.00, 0.70, 0.36),
        float3(0.35, 0.93, 0.76)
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
    float taper = pow(max(0.0, sin(kNuvioPi * x)), 0.72);

    float3 accumulatedColor = float3(0.0);
    float totalDensity = 0.0;
    float hotCoreDensity = 0.0;
    float dominantCenter = 0.0;

    for (int layer = 0; layer < 6; ++layer) {
        float index = float(layer);
        float phase = time * (0.82 + index * 0.105) + index * 1.17;
        float carrier = sin(x * M_PI_F * (2.65 + index * 0.16) + phase);
        float detail = sin(x * M_PI_F * (5.1 + index * 0.19) + phase * 1.91 + index * 0.93) * 0.22;
        float fold = 0.62 + 0.38 * sin(x * M_PI_F * 2.4 + phase * 0.72);
        float verticalAmplitude = 0.052 + activity * 0.245;
        float layerOffset = (index - 2.5) * 0.026 * activity;
        float center = (carrier + detail) * verticalAmplitude * taper * fold + layerOffset * taper;
        float depth = sin(x * M_PI_F * 2.4 + phase + index * 2.1);
        float perspective = 0.78 + (depth + 1.0) * 0.22;
        float width = (0.020 + activity * 0.052) * taper *
            (0.80 + 0.20 * sin(time * 1.7 + index * 1.6)) * perspective;
        width = max(width, 0.0015);

        float distanceFromSurface = abs(y - center);
        float normalizedDistance = distanceFromSurface / width;
        float surfaceCore = exp(-normalizedDistance * normalizedDistance * 1.25);
        float softBloom = exp(-normalizedDistance * normalizedDistance * 0.105);
        float underside = exp(-pow((y - center + width * 0.42) / (width * 2.5), 2.0));

        float3 layerColor = nuvioVoiceSearchLayerColor(layer, uniforms.tint.rgb);
        float specular = pow(surfaceCore, 2.4) * (0.48 + 0.52 * perspective);
        float density = softBloom * (0.22 + activity * 0.20) + surfaceCore * (0.34 + activity * 0.52);
        density += underside * 0.035 * (1.0 - depth * 0.25);
        accumulatedColor += layerColor * (softBloom * 0.20 + surfaceCore * 0.48 + specular * 0.40);
        accumulatedColor += float3(0.40, 0.68, 1.0) * underside * 0.035;
        totalDensity += density;
        hotCoreDensity += surfaceCore * (0.70 + 0.30 * perspective);
        dominantCenter += center;
    }
    dominantCenter /= 6.0;

    // Travelling energy packets move continuously even when the microphone is silent.
    float travelingPulse = 0.0;
    for (int packet = 0; packet < 3; ++packet) {
        float packetPosition = fract(time / 4.8 + float(packet) / 3.0);
        float packetDistance = (x - packetPosition) / 0.060;
        travelingPulse += exp(-packetDistance * packetDistance);
    }

    float coreDistance = abs(y - dominantCenter);
    float fusedCore = exp(-pow(coreDistance / (0.036 + activity * 0.026), 2.0));
    float ignition = smoothstep(0.85, 2.3, hotCoreDensity) * fusedCore;
    float brightCore = smoothstep(0.35, 1.65, totalDensity) * fusedCore;
    float outerBloom = exp(-pow(coreDistance / (0.19 + activity * 0.035), 2.0)) *
        (0.025 + activity * 0.070);

    float3 warmWhite = float3(1.0, 0.96, 0.88);
    float3 color = accumulatedColor * (0.72 + activity * 0.36);
    color += float3(0.16, 0.58, 1.0) * outerBloom;
    color += warmWhite * (brightCore * (0.24 + activity * 0.20) + ignition * 0.95);
    color += float3(0.22, 0.82, 1.0) * travelingPulse * taper * (0.055 + activity * 0.10);

    // Low-density suspended flecks add scale without drawing the thin horizontal streaks
    // that made the earlier path-only visual look like a conventional audio equalizer.
    float2 particleCell = floor(float2(x * 92.0, (y + 0.5) * 18.0));
    float particleSeed = nuvioVoiceSearchHash(particleCell);
    float particleMask = smoothstep(0.972, 0.999, particleSeed);
    float particleWave = sin(time * 1.4 + particleSeed * 31.0);
    float particle = particleMask * max(0.0, particleWave) * taper * (0.08 + activity * 0.16);
    color += mix(float3(0.40, 0.76, 1.0), warmWhite, particleSeed) * particle;

    float alpha = clamp(totalDensity * 0.25 + outerBloom * 0.30 +
        travelingPulse * taper * 0.045 + particle * 0.40, 0.0, 0.96);
    color = clamp(color, 0.0, 1.0);
    return half4(half3(color * alpha), half(alpha));
}
