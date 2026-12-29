package com.nuvio.app.features.home.components

import kotlin.math.abs

private const val DOT_WIDTH = 8f
private const val ACTIVE_EXTRA_WIDTH = 24f
private const val DOT_GAP = 8f

internal fun heroIndicatorSpan(itemCount: Int): Float =
    if (itemCount <= 1) 0f else itemCount * DOT_WIDTH + (itemCount - 1) * DOT_GAP + ACTIVE_EXTRA_WIDTH

/**
 * One shared physical geometry for drawing and hit testing. In RTL the logical
 * items are mirrored. The active pill grows without changing the total span.
 */
internal fun forEachHeroIndicatorDot(
    itemCount: Int,
    page: Int,
    offset: Float,
    availableWidth: Float,
    unitPx: Float,
    isRtl: Boolean,
    visit: (index: Int, left: Float, right: Float, visibility: Float) -> Unit,
) {
    if (itemCount <= 1 || !availableWidth.isFinite() || availableWidth <= 0f ||
        !unitPx.isFinite() || unitPx <= 0f
    ) return
    val nominalWidth = heroIndicatorSpan(itemCount) * unitPx
    if (!nominalWidth.isFinite() || nominalWidth <= 0f) return
    val factor = minOf(1f, availableWidth / nominalWidth)
    val unit = unitPx * factor
    val active = ((page % itemCount) + itemCount.toLong()).rem(itemCount).toInt()
    val boundedOffset = if (offset.isFinite()) offset.coerceIn(-1f, 1f) else 0f
    val progress = abs(boundedOffset)
    val neighbour = if (boundedOffset > 0) {
        if (active == itemCount - 1) 0 else active + 1
    } else {
        if (active == 0) itemCount - 1 else active - 1
    }
    var cursor = (availableWidth - nominalWidth * factor) / 2f
    for (index in 0 until itemCount) {
        val visibility = when (index) {
            active -> 1f - progress
            neighbour -> progress
            else -> 0f
        }
        val left = cursor
        val right = cursor + (DOT_WIDTH + ACTIVE_EXTRA_WIDTH * visibility) * unit
        if (isRtl) visit(index, availableWidth - right, availableWidth - left, visibility)
        else visit(index, left, right, visibility)
        cursor = right + DOT_GAP * unit
    }
}

/** Every painted pill is wholly tappable; the gap is split at its midpoint. */
internal fun heroIndicatorDotAt(
    x: Float,
    itemCount: Int,
    page: Int,
    offset: Float,
    availableWidth: Float,
    unitPx: Float,
    isRtl: Boolean,
): Int? {
    if (!x.isFinite() || x < 0f || x > availableWidth) return null
    var best: Int? = null
    var closest = Float.POSITIVE_INFINITY
    forEachHeroIndicatorDot(itemCount, page, offset, availableWidth, unitPx, isRtl) { index, left, right, _ ->
        val distance = when {
            x < left -> left - x
            x > right -> x - right
            else -> 0f
        }
        if (distance < closest) {
            closest = distance
            best = index
        }
    }
    return best
}

/** One selected capsule, sampled at the same fractional page progress as the artwork. */
internal data class HeroIndicatorLens(val left: Float, val right: Float, val alpha: Float)

internal fun heroIndicatorLensGeometry(
    itemCount: Int,
    page: Int,
    offset: Float,
    availableWidth: Float,
    unitPx: Float,
    isRtl: Boolean,
): HeroIndicatorLens? {
    if (itemCount <= 1 || !availableWidth.isFinite() || availableWidth <= 0f ||
        !unitPx.isFinite() || unitPx <= 0f
    ) return null
    val span = heroIndicatorSpan(itemCount) * unitPx
    if (!span.isFinite() || span <= 0f) return null
    val unit = unitPx * minOf(1f, availableWidth / span)
    val active = ((page % itemCount) + itemCount.toLong()).rem(itemCount).toInt()
    val boundedOffset = if (offset.isFinite()) offset.coerceIn(-1f, 1f) else 0f
    val progress = abs(boundedOffset)
    val neighbour = if (boundedOffset > 0) {
        if (active == itemCount - 1) 0 else active + 1
    } else {
        if (active == 0) itemCount - 1 else active - 1
    }
    var activeCenter = 0f
    var neighbourCenter = 0f
    forEachHeroIndicatorDot(itemCount, page, boundedOffset, availableWidth, unitPx, isRtl) { index, left, right, _ ->
        if (index == active) activeCenter = (left + right) / 2f
        if (index == neighbour) neighbourCenter = (left + right) / 2f
    }

    // A circular carousel crossing the first/last visual seam must not sweep
    // through all intermediate titles. Collapse/fade the one capsule at its
    // departing edge, then expand it from the other edge. At the seam it is
    // invisible; ordinary adjacent transitions remain continuously visible.
    val crossingSeam = progress > 0f && when {
        active == 0 && boundedOffset < 0f -> true
        active == itemCount - 1 && boundedOffset > 0f -> true
        else -> false
    }
    val center: Float
    val width: Float
    val alpha: Float
    if (crossingSeam) {
        val departure = progress < 0.5f
        val collapse = if (departure) progress * 2f else (1f - progress) * 2f
        center = if (departure) activeCenter else neighbourCenter
        width = (DOT_WIDTH + ACTIVE_EXTRA_WIDTH * (1f - collapse)) * unit
        alpha = (1f - collapse).coerceIn(0f, 1f)
    } else {
        center = activeCenter + (neighbourCenter - activeCenter) * progress
        // A gentle symmetric stretch uses the pager's clock, not a second spring.
        width = (DOT_WIDTH + ACTIVE_EXTRA_WIDTH + 8f * progress * (1f - progress)) * unit
        alpha = 1f
    }
    val safeWidth = width.coerceIn(0f, availableWidth)
    val left = (center - safeWidth / 2f).coerceIn(0f, availableWidth - safeWidth)
    return HeroIndicatorLens(left, left + safeWidth, alpha)
}

/** Fade dots only where the single selected lens actually covers their shape. */
internal fun heroIndicatorNeutralDotAlpha(left: Float, right: Float, lens: HeroIndicatorLens?): Float {
    if (lens == null || !left.isFinite() || !right.isFinite() || right <= left) return 1f
    val overlap = (minOf(right, lens.right) - maxOf(left, lens.left)).coerceAtLeast(0f)
    return (1f - overlap / (right - left) * lens.alpha).coerceIn(0f, 1f)
}
