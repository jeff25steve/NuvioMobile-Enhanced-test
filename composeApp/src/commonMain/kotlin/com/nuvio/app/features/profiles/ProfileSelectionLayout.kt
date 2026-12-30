package com.nuvio.app.features.profiles

internal data class ProfileSelectionGrid(
    val columns: Int,
    val cardWidthDp: Float,
    val gapDp: Float,
)

/** Use real available width instead of coercing the second fixed-width card. */
internal fun profileSelectionGrid(windowWidthDp: Float, fontScale: Float, tablet: Boolean): ProfileSelectionGrid {
    val available = windowWidthDp.takeIf { it.isFinite() && it > 0f }
        ?.let { (it - 48f).coerceAtLeast(0f) } ?: 0f
    val scale = fontScale.takeIf { it.isFinite() && it > 0f } ?: 1f
    val gap = 20f
    val largeText = scale >= 1.3f
    val desired = if (largeText) 220f else 150f
    // At default text the existing 110dp avatar plus 8dp padding on each side must fit.
    // Large text needs a little more label space before a second column is worthwhile.
    val minimum = if (largeText) 150f else 126f
    if (tablet) return ProfileSelectionGrid(1, minOf(desired, available), gap)
    val columns = if (available >= 2 * minimum + gap) 2 else 1
    val equalWidth = ((available - (columns - 1) * gap) / columns).coerceAtLeast(0f)
    return ProfileSelectionGrid(columns, minOf(desired, equalWidth), gap)
}
