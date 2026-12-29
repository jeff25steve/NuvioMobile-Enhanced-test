package com.nuvio.app.features.home.components

import kotlin.math.abs

/**
 * Motion is driven solely by pager/scroll state. No autonomous animation clock is needed.
 * Use these scalar functions inside graphicsLayer lambdas so frame updates stay in drawing.
 */
internal enum class HomeHeroMotionProfile(
    private val artworkParallax: Float,
    private val contentParallax: Float,
    private val scrollParallax: Float,
    private val scrollZoom: Float,
) {
    FULL(0.04f, 0.09f, 0.30f, 0.08f),
    CARD(0f, 0.09f, 0f, 0f),
    REDUCED(0f, 0f, 0f, 0f);

    fun artworkSwipeOffsetFraction(pageOffset: Float): Float =
        -boundedPageOffset(pageOffset) * artworkParallax

    // A centred image must extend by |translation| on either side to cover the viewport.
    // Use the *same* bounded translation fraction to avoid an uncovered edge.
    fun artworkSwipeScale(pageOffset: Float): Float =
        1f + 2f * abs(artworkSwipeOffsetFraction(pageOffset))

    fun contentSwipeOffsetFraction(pageOffset: Float): Float =
        -boundedPageOffset(pageOffset) * contentParallax

    // The title has exactly one selected owner. Settle its translation at zero
    // on either side of the nearest-page handoff so the visible label cannot jump.
    fun activeTitleSwipeOffsetFraction(pageOffset: Float): Float {
        val offset = boundedPageOffset(pageOffset)
        return contentSwipeOffsetFraction(offset) * (1f - 2f * abs(offset)).coerceAtLeast(0f)
    }

    fun scrollTranslationY(scrollOffsetPx: Float, heightPx: Float): Float =
        boundedScrollOffset(scrollOffsetPx, heightPx) * scrollParallax

    fun scrollScale(scrollOffsetPx: Float, heightPx: Float): Float =
        if (heightPx.isFinite() && heightPx > 0f) {
            1f + scrollZoom * (boundedScrollOffset(scrollOffsetPx, heightPx) / heightPx)
        } else 1f

    private fun boundedPageOffset(value: Float): Float =
        if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f

    private fun boundedScrollOffset(value: Float, height: Float): Float =
        if (value.isFinite() && height.isFinite() && height > 0f) value.coerceIn(0f, height) else 0f
}

/** Only the same selected owner as the title action is visibly rendered. */
internal fun heroTitleOpacity(active: Boolean): Float = if (active) 1f else 0f

internal fun homeHeroMotionProfile(reducedMotion: Boolean, cardStyle: Boolean): HomeHeroMotionProfile =
    when {
        reducedMotion -> HomeHeroMotionProfile.REDUCED
        cardStyle -> HomeHeroMotionProfile.CARD
        else -> HomeHeroMotionProfile.FULL
    }
