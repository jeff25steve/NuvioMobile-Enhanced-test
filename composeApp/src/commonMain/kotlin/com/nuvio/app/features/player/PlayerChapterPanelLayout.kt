package com.nuvio.app.features.player

internal data class PlayerChapterPanelLayout(
    val widthDp: Float,
    val heightDp: Float,
    val stackRows: Boolean,
    val inlineReturnAction: Boolean,
)

/** Preserve the roomy panel proportions, but give compact/large-text controls usable space. */
internal fun playerChapterPanelLayout(
    availableWidthDp: Float,
    availableHeightDp: Float,
    fontScale: Float,
): PlayerChapterPanelLayout {
    val width = availableWidthDp.takeIf { it.isFinite() && it > 0f } ?: 0f
    val height = availableHeightDp.takeIf { it.isFinite() && it > 0f } ?: 0f
    val largeText = fontScale.isFinite() && fontScale >= 1.3f
    val widthLimit = (width - minOf(16f, width * 0.05f)).coerceAtLeast(0f)
    val heightLimit = (height - minOf(16f, height * 0.05f)).coerceAtLeast(0f)
    val panelWidth = maxOf(width * 0.38f, if (largeText) 360f else 300f).coerceAtMost(widthLimit)
    val panelHeight = maxOf(height * 0.68f, if (largeText) 300f else 240f).coerceAtMost(heightLimit)
    // A second header row must not consume the last visible chapter in a short
    // viewport (which would oscillate the contextual action's visibility).
    val inlineReturn = panelHeight < 280f || (fontScale.isFinite() && fontScale >= 2.5f)
    return PlayerChapterPanelLayout(panelWidth, panelHeight, largeText || panelWidth < 340f, inlineReturn)
}

/** A partially visible current chapter is still visible; initial/empty layout is not evidence. */
internal fun chapterRowIntersectsViewport(offset: Int, size: Int, viewportStart: Int, viewportEnd: Int): Boolean =
    size > 0 && viewportEnd > viewportStart &&
        offset.toLong() + size > viewportStart.toLong() && offset < viewportEnd
