package com.nuvio.app.features.details.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb

private const val MinimumRatingTextContrast = 4.5f
private const val ContrastBlendSteps = 32

/** A supplied Home contrast context; Details and other rating rows retain their existing colors. */
internal class RatingValueContrast(
    private val background: Color,
    private val wash: State<Color>?,
    private val onBackground: Color,
) {
    @Composable
    fun resolve(preferred: Color): Color {
        // Read animated artwork wash only at the numeric text leaf. Discrete
        // blend steps and structural equality avoid invalidating the metadata
        // composition as long as its actual chosen text color is unchanged.
        return remember(this, preferred) {
            derivedStateOf(structuralEqualityPolicy()) {
                ratingValueColorForContrast(preferred, background, wash?.value ?: background, onBackground)
            }
        }.value
    }
}

internal fun ratingTextContrastRatio(foreground: Color, background: Color): Float {
    val opaqueBackground = background.copy(alpha = 1f)
    val opaqueForeground = foreground.compositeOver(opaqueBackground)
    val fg = opaqueForeground.luminance()
    val bg = opaqueBackground.luminance()
    return (maxOf(fg, bg) + 0.05f) / (minOf(fg, bg) + 0.05f)
}

/**
 * Preserve an already-readable provider color exactly. Otherwise choose the
 * first bounded blend toward the existing semantic text color that meets
 * the small-text contrast target against both known local background colors.
 * This is not a pixel-level guarantee for every animated photo or gradient.
 */
internal fun ratingValueColorForContrast(
    preferred: Color,
    background: Color,
    wash: Color,
    onBackground: Color,
): Color {
    if (preferred == Color.Unspecified || background == Color.Unspecified ||
        wash == Color.Unspecified || onBackground == Color.Unspecified
    ) return preferred

    // Provider colors and captured Android reference pixels are sRGB.
    // Quantize the comparison to rendered 8-bit colors so rounding cannot
    // turn a just-passing chosen text color into a failing actual pixel.
    val base = Color(background.copy(alpha = 1f).toArgb())
    val opaqueWash = Color(wash.compositeOver(base).toArgb())
    fun score(color: Color): Float {
        val rendered = Color(color.toArgb())
        return minOf(
            ratingTextContrastRatio(rendered, base),
            ratingTextContrastRatio(rendered, opaqueWash),
        )
    }

    var best = preferred
    var bestScore = score(preferred)
    if (bestScore >= MinimumRatingTextContrast) return preferred

    for (step in 1..ContrastBlendSteps) {
        val candidate = lerp(preferred, onBackground, step.toFloat() / ContrastBlendSteps)
        val candidateScore = score(candidate)
        if (candidateScore >= MinimumRatingTextContrast) return candidate
        if (candidateScore > bestScore) {
            best = candidate
            bestScore = candidateScore
        }
    }
    // A conflicting wash may make the requested ratio unattainable by this
    // semantic blend. Never manufacture a passing result or make it worse.
    return best
}
