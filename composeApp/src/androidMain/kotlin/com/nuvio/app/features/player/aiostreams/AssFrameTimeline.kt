package com.nuvio.app.features.player.aiostreams

import androidx.media3.common.C

/** One coherent worker draw: only this owner/delay revision may be published. */
internal data class AssFrameProjection(
    val scriptTimeUs: Long,
    val releaseTimeNs: Long,
    val revision: Any,
    val hasFrame: Boolean,
)

/**
 * The video callback is on the playback thread, delay changes on Main and rendering on
 * the ASS worker. Keep the unadjusted frame and its deadline together, with the exact
 * source binding that owns them. Publishing on the hot frame path does not allocate.
 */
internal class AssFrameTimeline {
    private val lock = Any()
    private var frameOwner: Any? = null
    private var revision = Any()
    private var hasFrame = false
    private var presentationTimeUs = 0L
    private var releaseTimeNs = 0L
    private var delayUs = 0L
    private var lastMetadataArrivalNs = C.TIME_UNSET

    fun beginOwner(): Any = synchronized(lock) {
        Any().also {
            frameOwner = it
            clearFrame()
        }
    }

    fun retireOwner(owner: Any): Boolean = synchronized(lock) {
        if (frameOwner !== owner) return@synchronized false
        frameOwner = null
        clearFrame()
        true
    }

    /** Source/player resets preserve the user's delay, never the previous frame. */
    fun resetSource() = synchronized(lock) {
        frameOwner = null
        clearFrame()
    }

    private fun clearFrame() {
        revision = Any()
        hasFrame = false
        presentationTimeUs = 0L
        releaseTimeNs = 0L
        lastMetadataArrivalNs = C.TIME_UNSET
    }

    fun setDelayUs(delayUs: Long): Boolean = synchronized(lock) {
        if (this.delayUs == delayUs) return@synchronized false
        this.delayUs = delayUs
        revision = Any()
        true
    }

    fun publish(
        owner: Any,
        presentationTimeUs: Long,
        releaseTimeNs: Long,
        metadataArrivalNs: Long = C.TIME_UNSET,
    ): Boolean = synchronized(lock) {
        publishLocked(owner, presentationTimeUs, releaseTimeNs, metadataArrivalNs)
    }

    fun publishFallback(
        owner: Any,
        presentationTimeUs: Long,
        releaseTimeNs: Long,
        nowNs: Long,
        timeoutNs: Long,
    ): Boolean = synchronized(lock) {
        // A metadata frame can arrive between Main checking the fallback and reading currentPosition.
        // Recheck freshness atomically, so that fallback cannot replace that newer real frame.
        needsFallbackLocked(owner, nowNs, timeoutNs) &&
            publishLocked(owner, presentationTimeUs, releaseTimeNs, C.TIME_UNSET)
    }

    private fun publishLocked(
        owner: Any,
        presentationTimeUs: Long,
        releaseTimeNs: Long,
        metadataArrivalNs: Long,
    ): Boolean {
        if (frameOwner !== owner ||
            presentationTimeUs == C.TIME_UNSET || presentationTimeUs == C.TIME_END_OF_SOURCE ||
            presentationTimeUs == Long.MAX_VALUE // Media3's internal tunneling EOS marker
        ) return false
        this.presentationTimeUs = presentationTimeUs
        // Media3 uses TIME_UNSET for an immediate (typically final) auto-rendered frame.
        this.releaseTimeNs = if (releaseTimeNs == C.TIME_UNSET || releaseTimeNs == C.TIME_END_OF_SOURCE) 0L
        else releaseTimeNs
        if (metadataArrivalNs != C.TIME_UNSET) lastMetadataArrivalNs = metadataArrivalNs
        hasFrame = true
        return true
    }

    fun needsFallback(owner: Any, nowNs: Long, timeoutNs: Long): Boolean = synchronized(lock) {
        needsFallbackLocked(owner, nowNs, timeoutNs)
    }

    private fun needsFallbackLocked(owner: Any, nowNs: Long, timeoutNs: Long): Boolean =
        frameOwner === owner &&
            (lastMetadataArrivalNs == C.TIME_UNSET || nowNs - lastMetadataArrivalNs > timeoutNs)

    fun snapshot(): AssFrameProjection = synchronized(lock) {
        AssFrameProjection(
            if (hasFrame) subtractAssDelay(presentationTimeUs, delayUs) else 0L,
            if (hasFrame) releaseTimeNs else 0L,
            revision,
            hasFrame,
        )
    }

    /**
     * The draw is admitted only at this exact owner/delay revision. New video frames
     * within it do not retire an already scheduled frame. Never hold this lock across JNI.
     */
    fun admitsPublication(revision: Any): Boolean = synchronized(lock) { this.revision === revision }

    fun scriptTimeUsOrZero(): Long = synchronized(lock) {
        if (hasFrame) subtractAssDelay(presentationTimeUs, delayUs) else 0L
    }
}

/** Positive delay shows an earlier script time; saturate instead of wrapping at Long bounds. */
private fun subtractAssDelay(timeUs: Long, delayUs: Long): Long = when {
    delayUs > 0L && timeUs < Long.MIN_VALUE + delayUs -> Long.MIN_VALUE
    delayUs < 0L && timeUs > Long.MAX_VALUE + delayUs -> Long.MAX_VALUE
    else -> timeUs - delayUs
}

/** Media3 positions used by the existing tunneling fallback must be real and representable. */
internal fun assPresentationUsFromPositionMs(positionMs: Long): Long? =
    positionMs.takeIf { it >= 0L && it <= Long.MAX_VALUE / 1000L }?.times(1000L)

private const val ASS_REFRESH_LEAD_NS = 8_000_000L
// Pinned Media3 1.11.1 default early scheduling threshold is 50ms; the app does not override it.
// This caps malformed/extreme deadlines without changing normal frame alignment or blocking teardown.
private const val MAX_ASS_FRAME_WAIT_NS = 50_000_000L

private fun hasAssFrameDeadline(releaseTimeNs: Long): Boolean =
    releaseTimeNs != 0L && releaseTimeNs != C.TIME_UNSET && releaseTimeNs != C.TIME_END_OF_SOURCE

internal fun assFrameWaitNs(releaseTimeNs: Long, nowNs: Long, previousBlendNs: Long = 0L): Long {
    if (!hasAssFrameDeadline(releaseTimeNs)) return 0L
    // nanoTime deltas are wrap-safe for plausible frame deadlines. Compare before subtracting
    // the lead so a negative extreme cannot overflow into an enormous positive worker sleep.
    val untilRelease = releaseTimeNs - nowNs
    // Wait before locking the window; budget the previous measured blend to retain the old post lead.
    val lead = ASS_REFRESH_LEAD_NS + previousBlendNs.coerceIn(0L, MAX_ASS_FRAME_WAIT_NS)
    return if (untilRelease > lead) {
        (untilRelease - lead).coerceAtMost(MAX_ASS_FRAME_WAIT_NS)
    } else 0L
}

internal fun assFrameIsLate(releaseTimeNs: Long, nowNs: Long): Boolean =
    hasAssFrameDeadline(releaseTimeNs) && releaseTimeNs - nowNs < 0L
