package com.nuvio.app.features.livetv

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

private class PendingGuideScaleTransition {
    var originalOffsetPx: Int? = null
}

@Composable
internal fun rememberLiveTvGuideReturnToNow(
    scrollState: ScrollState,
    isGuide: Boolean,
    hasChannels: Boolean,
    screenActive: Boolean,
    windowStart: Long,
    nowMillis: Long,
    pixelsPerMinute: Float,
): () -> Unit {
    // Only the timeline geometry is retained, never channels or provider data.
    var anchorWindow by rememberSaveable { mutableStateOf(Long.MIN_VALUE) }
    var anchorScale by rememberSaveable { mutableStateOf(0f) }
    var followedOffset by rememberSaveable { mutableStateOf(-1) }
    // A return request belongs to one visible, populated Guide lifetime only.
    var returnRequest by remember(isGuide, hasChannels, screenActive) { mutableIntStateOf(0) }
    var handledRequest by remember(isGuide, hasChannels, screenActive) { mutableIntStateOf(0) }
    val currentNow by rememberUpdatedState(nowMillis)
    val canReturn by rememberUpdatedState(isGuide && hasChannels && screenActive)
    // Read old pixels before measure and retain the first successful transition's
    // value until the anchor commits, even across several suspended scale changes.
    val pendingScale = remember(anchorScale) { PendingGuideScaleTransition() }
    val offsetBeforeScaleMeasure = remember(pixelsPerMinute, anchorScale) { scrollState.value }
    SideEffect {
        if (anchorScale > 0f && anchorScale != pixelsPerMinute && pendingScale.originalOffsetPx == null) {
            pendingScale.originalOffsetPx = offsetBeforeScaleMeasure
        }
    }

    LaunchedEffect(isGuide, hasChannels, screenActive, windowStart, pixelsPerMinute, returnRequest) {
        if (!isGuide) {
            anchorWindow = Long.MIN_VALUE
            anchorScale = 0f
            pendingScale.originalOffsetPx = null
            followedOffset = -1
            handledRequest = returnRequest
            return@LaunchedEffect
        }
        if (!hasChannels || !screenActive || !pixelsPerMinute.isFinite() || pixelsPerMinute <= 0f) {
            return@LaunchedEffect
        }

        // ScrollState's public viewport and maximum are written during measure. A
        // previous density's maximum is not evidence that the new geometry is ready.
        val expectedTimelineWidth = (720.0 * pixelsPerMinute).roundToInt()
        withTimeoutOrNull(3_000L) {
            snapshotFlow {
                val viewport = scrollState.viewportSize
                val maximum = scrollState.maxValue
                viewport > 0 && maximum in 0 until Int.MAX_VALUE &&
                    abs(maximum.toLong() - (expectedTimelineWidth.toLong() - viewport).coerceAtLeast(0)) <= 1L
            }.first { it }
        } ?: return@LaunchedEffect

        val requested = returnRequest
        val forceNow = requested != handledRequest
        // A provider window or density can change during a drag; don't interrupt
        // it, and distinguish measure's clamp from later consumed user movement.
        val measuredOffset = scrollState.value
        val wasScrollingAtMeasure = scrollState.isScrollInProgress
        if (!forceNow) snapshotFlow { scrollState.isScrollInProgress }.first { !it }
        if (!canReturn) return@LaunchedEffect
        val previous = if (anchorWindow == Long.MIN_VALUE) null else LiveTvGuideScrollAnchor(
            anchorWindow, anchorScale, followedOffset.takeIf { it >= 0 },
        )
        val retainedOffset = previous?.let { anchor ->
            pendingScale.originalOffsetPx
                ?: offsetBeforeScaleMeasure.takeIf { anchor.pixelsPerMinute != pixelsPerMinute }
        }
        val currentOffset = retainedOffset ?: scrollState.value
        val userMovement = if (!forceNow && retainedOffset != null && wasScrollingAtMeasure) {
            (scrollState.value.toLong() - measuredOffset).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        } else 0
        val plan = liveTvGuideScrollPlan(
            previous, currentOffset, currentNow, windowStart, pixelsPerMinute, scrollState.maxValue,
            forceNow, movementAfterMeasurePx = userMovement,
        )
        if (scrollState.value != plan.offsetPx) scrollState.scrollTo(plan.offsetPx)
        anchorWindow = plan.anchor.windowStartMillis
        anchorScale = plan.anchor.pixelsPerMinute
        followedOffset = if (plan.anchor.followedOffsetPx != null) scrollState.value else -1
        pendingScale.originalOffsetPx = null
        handledRequest = requested
    }

    return remember(isGuide, hasChannels, screenActive) {
        { if (canReturn) returnRequest++ }
    }
}
