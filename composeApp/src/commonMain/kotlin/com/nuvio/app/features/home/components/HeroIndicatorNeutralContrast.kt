package com.nuvio.app.features.home.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * Keep secondary carousel marks readable against Home's actual local wash.
 * Match the renderer's opaque base and 2.5% tonal endpoint; do not sample art.
 * A conservative channel envelope includes source/output 8-bit quantization.
 * Preserve already-sufficient theme defaults, and don't brighten the neutral
 * dot beyond the default selected tint when a wash cannot meet this target.
 */
internal fun heroIndicatorNeutralOpacity(
    foreground: Color,
    wash: Color,
    originalOpacity: Float,
): Float {
    if (!foreground.isSpecified || !wash.isSpecified) return originalOpacity
    val ink = foreground.convert(ColorSpaces.Srgb)
    val base = wash.copy(alpha = 1f)
    val start = base.convert(ColorSpaces.Srgb)
    val peak = lerp(base, foreground, 0.025f).convert(ColorSpaces.Srgb)
    val lo = floatArrayOf(
        minOf(start.red, peak.red), minOf(start.green, peak.green), minOf(start.blue, peak.blue),
    )
    val hi = floatArrayOf(
        maxOf(start.red, peak.red), maxOf(start.green, peak.green), maxOf(start.blue, peak.blue),
    )
    val rgb = floatArrayOf(ink.red, ink.green, ink.blue)
    val lighter = (0..2).all { rgb[it] >= hi[it] }
    val darker = (0..2).all { rgb[it] <= lo[it] }
    // Mixed channel directions are outside the monotone contrast proof.
    if (!lighter && !darker) return originalOpacity

    fun linearChannel(value: Float, upper: Boolean): Double {
        val scaled = value.coerceIn(0f, 1f) * 255.0
        val encoded = (if (upper) ceil(scaled) else floor(scaled)) / 255.0
        return if (encoded <= 0.04045) encoded / 12.92 else ((encoded + 0.055) / 1.055).pow(2.4)
    }
    fun luminanceUpper(red: Float, green: Float, blue: Float): Double =
        0.2126 * linearChannel(red, true) + 0.7152 * linearChannel(green, true) + 0.0722 * linearChannel(blue, true)
    fun luminanceLower(red: Float, green: Float, blue: Float): Double =
        0.2126 * linearChannel(red, false) + 0.7152 * linearChannel(green, false) + 0.0722 * linearChannel(blue, false)

    val backgroundUpper = luminanceUpper(hi[0], hi[1], hi[2])
    val backgroundLower = luminanceLower(lo[0], lo[1], lo[2])
    fun meetsContrast(opacity: Float): Boolean {
        val alpha = ink.alpha * opacity
        val bg = if (lighter) lo else hi
        val red = rgb[0] * alpha + bg[0] * (1f - alpha)
        val green = rgb[1] * alpha + bg[1] * (1f - alpha)
        val blue = rgb[2] * alpha + bg[2] * (1f - alpha)
        return if (lighter) {
            (luminanceLower(red, green, blue) + 0.05) >= 3.0 * (backgroundUpper + 0.05)
        } else {
            (backgroundLower + 0.05) >= 3.0 * (luminanceUpper(red, green, blue) + 0.05)
        }
    }
    if (meetsContrast(originalOpacity)) return originalOpacity
    // Default selected tint is .56; preserve the subdued neutral hierarchy.
    var high = 0.56f
    if (high <= originalOpacity || !meetsContrast(high)) return originalOpacity
    var low = originalOpacity
    repeat(10) {
        val mid = (low + high) / 2f
        if (meetsContrast(mid)) high = mid else low = mid
    }
    return high
}
