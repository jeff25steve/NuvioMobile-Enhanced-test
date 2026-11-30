package com.nuvio.app.core.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported

private const val VOICE_SEARCH_BLOOM_SHADER = """
    uniform shader content;
    uniform float2 resolution;

    half4 main(float2 position) {
        float2 texel = 1.0 / max(resolution, float2(1.0, 1.0));
        half4 base = content.eval(position);

        half4 north = content.eval(position + float2(0.0, -2.0) * texel);
        half4 south = content.eval(position + float2(0.0, 2.0) * texel);
        half4 east = content.eval(position + float2(2.0, 0.0) * texel);
        half4 west = content.eval(position + float2(-2.0, 0.0) * texel);
        half4 northEast = content.eval(position + float2(1.5, -1.5) * texel);
        half4 northWest = content.eval(position + float2(-1.5, -1.5) * texel);
        half4 southEast = content.eval(position + float2(1.5, 1.5) * texel);
        half4 southWest = content.eval(position + float2(-1.5, 1.5) * texel);

        half3 bloom = (north.rgb + south.rgb + east.rgb + west.rgb) * 0.12;
        bloom += (northEast.rgb + northWest.rgb + southEast.rgb + southWest.rgb) * 0.075;

        float luminance = dot(float3(base.rgb), float3(0.2126, 0.7152, 0.0722));
        float hotCore = smoothstep(0.46, 0.94, luminance);
        half3 fused = base.rgb * 1.04 + bloom * (0.32 + hotCore * 0.22);
        fused += half3(hotCore * 0.12);

        float haloAlpha = max(max(bloom.r, bloom.g), bloom.b) * 0.52;
        return half4(min(fused, half3(1.0)), max(base.a, haloAlpha));
    }
"""

@Composable
internal actual fun rememberVoiceSearchGpuBloomModifier(): Modifier {
    // AGSL RuntimeShader and RuntimeShader RenderEffect are API 33+. The established
    // Compose Canvas renderer remains the compatibility path on Android 12 and lower.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isLiquidRefractionSupported()) return Modifier

    val shader = remember { RuntimeShader(VOICE_SEARCH_BLOOM_SHADER) }
    val effect = remember(shader) {
        RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
    return Modifier
        .onSizeChanged { size ->
            shader.setFloatUniform(
                "resolution",
                size.width.toFloat().coerceAtLeast(1f),
                size.height.toFloat().coerceAtLeast(1f),
            )
        }
        .graphicsLayer {
            renderEffect = effect
        }
}
