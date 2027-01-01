package com.nuvio.app.features.livetv

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class LiveTvGuideScrollAnchor(
    val windowStartMillis: Long,
    val pixelsPerMinute: Float,
    val followedOffsetPx: Int?,
)

internal data class LiveTvGuideScrollPlan(
    val offsetPx: Int,
    val anchor: LiveTvGuideScrollAnchor,
)

private fun validGuideScale(scale: Float): Boolean = scale.isFinite() && scale > 0f

private fun guideMinutesBetween(later: Long, earlier: Long): Double =
    (later.toDouble() - earlier.toDouble()) / 60_000.0

private fun boundedGuideOffset(minutes: Double, scale: Float, max: Int): Int =
    if (!validGuideScale(scale) || max <= 0) 0
    else (minutes * scale).coerceIn(0.0, max.toDouble()).roundToInt()

internal fun liveTvGuideNowOffsetPx(now: Long, windowStart: Long, pixelsPerMinute: Float, max: Int): Int =
    boundedGuideOffset(guideMinutesBetween(now, windowStart) - 15.0, pixelsPerMinute, max)

internal fun liveTvGuideScrollPlan(
    previous: LiveTvGuideScrollAnchor?,
    currentOffsetPx: Int,
    now: Long,
    windowStart: Long,
    pixelsPerMinute: Float,
    max: Int,
    forceNow: Boolean = false,
    movementAfterMeasurePx: Int = 0,
): LiveTvGuideScrollPlan {
    val validPrevious = previous?.takeIf { validGuideScale(it.pixelsPerMinute) }
    val following = movementAfterMeasurePx == 0 && validPrevious?.followedOffsetPx?.let {
        abs(currentOffsetPx.toLong() - it) <= 1L
    } == true
    val sameGeometry = validPrevious?.windowStartMillis == windowStart &&
        validPrevious.pixelsPerMinute == pixelsPerMinute
    val followNow = forceNow || validPrevious == null || (following && !sameGeometry)
    val baseTarget = when {
        followNow -> liveTvGuideNowOffsetPx(now, windowStart, pixelsPerMinute, max)
        sameGeometry -> currentOffsetPx.coerceIn(0, max.coerceAtLeast(0))
        else -> boundedGuideOffset(
            currentOffsetPx.toDouble() / validPrevious.pixelsPerMinute +
                guideMinutesBetween(validPrevious.windowStartMillis, windowStart),
            pixelsPerMinute,
            max,
        )
    }
    // The old pixels establish the absolute time, while actual user movement
    // consumed after the new measure belongs to the new pixel coordinate system.
    val target = if (!forceNow && validPrevious != null && movementAfterMeasurePx != 0) {
        (baseTarget.toLong() + movementAfterMeasurePx).coerceIn(0L, max.coerceAtLeast(0).toLong()).toInt()
    } else baseTarget
    return LiveTvGuideScrollPlan(
        offsetPx = target,
        anchor = LiveTvGuideScrollAnchor(windowStart, pixelsPerMinute, target.takeIf { followNow || following }),
    )
}

internal fun liveTvGuideNowIsOutsideViewport(
    scrollPx: Int,
    viewportWidthPx: Int,
    now: Long,
    windowStart: Long,
    pixelsPerMinute: Float,
): Boolean {
    if (viewportWidthPx <= 0 || !validGuideScale(pixelsPerMinute)) return false
    val minutes = guideMinutesBetween(now, windowStart)
    if (minutes !in 0.0..720.0) return false
    val markerPx = minutes * pixelsPerMinute
    return markerPx < scrollPx.toDouble() || markerPx >= scrollPx.toDouble() + viewportWidthPx
}
