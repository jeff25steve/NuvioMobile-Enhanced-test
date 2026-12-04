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

        // The ribbons already draw their own soft contours. Keep this final bloom pass to
        // four cardinal taps instead of eight neighbours, halving neighbour texture reads.
        half3 bloom = (north.rgb + south.rgb + east.rgb + west.rgb) * 0.14;

        float luminance = dot(float3(base.rgb), float3(0.2126, 0.7152, 0.0722));
        float hotCore = smoothstep(0.58, 0.98, luminance);
        // Keep the bloom local and hue-preserving so bright crossings don't become a white seam.
        half3 fused = base.rgb * 1.02 + bloom * (0.20 + hotCore * 0.08);

        float haloAlpha = max(max(bloom.r, bloom.g), bloom.b) * 0.32;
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
