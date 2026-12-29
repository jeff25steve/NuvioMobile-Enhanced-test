package com.nuvio.app.features.home.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.scale

/**
 * The small tonal wash beneath Home's glass indicator. Use the same physical
 * strip in Studio; the caller owns its bounded backdrop capture and placement.
 * Feather on both axes so no rectangular edge appears over bright artwork.
 */
internal fun Modifier.heroIndicatorTonalStrip(
    baseColor: () -> Color,
    onBackground: Color,
): Modifier = drawWithCache {
    val base = baseColor().copy(alpha = 1f)
    val mildHighlight = lerp(base, onBackground, 0.025f)
    val radius = size.width / 2f
    if (radius <= 0f || size.height <= 0f) {
        onDrawBehind {}
    } else {
        val center = Offset(radius, size.height / 2f)
        val tonalStrip = Brush.radialGradient(
            0f to mildHighlight,
            0.75f to base,
            0.84f to base,
            1f to base.copy(alpha = 0f),
            center = center,
            radius = radius,
        )
        onDrawBehind {
            scale(1f, size.height / size.width, center) {
                drawRect(tonalStrip, Offset(0f, center.y - radius), Size(size.width, size.width))
            }
        }
    }
}
