package com.nuvio.app.features.player.seekpreview

import androidx.compose.ui.graphics.ImageBitmap

internal fun seekPreviewTargetShortSidePx(maxWidthPx: Int): Int =
    (maxWidthPx * 9 / 16).coerceAtLeast(16)

internal fun seekPreviewDisplayAspectRatio(width: Int, height: Int): Float =
    if (width > 0 && height > 0) {
        (width.toFloat() / height.toFloat()).coerceIn(1f, 2.4f)
    } else {
        16f / 9f
    }

/** Only call on the decoder worker, before publishing or caching the image. */
internal fun ImageBitmap.hasPreviewContent(): Boolean =
    hasSeekPreviewContent(width, height) { pixels, start, count ->
        readPixels(pixels, startY = start, width = width, height = count)
    }

internal interface SeekPreviewFrameSource {
    fun frameAt(positionMs: Long, maxWidthPx: Int): ImageBitmap?

    /** The frame as JPEG bytes (for saving), or null where the platform can't. Throws on errors. */
    fun frameJpeg(positionMs: Long, maxWidthPx: Int): ByteArray? = null

    /** What the video is (size, codec, HDR) for the debug log. */
    fun describe(): String? = null

    /** Timings of the last picture, for the debug log (null where not measured). */
    fun lastTimings(): String? = null

    fun cancel() = Unit

    fun close()
}

internal expect fun openSeekPreviewFrameSource(
    url: String,
    headers: Map<String, String>,
): SeekPreviewFrameSource?

internal interface SeekPreviewFeed {
    fun want(positionMs: Long, showingMs: Long?)

    fun prepare()

    fun close()
}

internal expect fun openSeekPreviewFeed(
    url: String,
    headers: Map<String, String>,
    onThumbnail: (positionMs: Long, bitmap: ImageBitmap?, error: String?) -> Unit,
): SeekPreviewFeed?


internal data class SeekPreviewPrecisionFrame(
    val presentationTimeUs: Long,
    val bitmap: ImageBitmap,
)

internal interface SeekPreviewPrecisionSource {
    /** Must be called on the ExoPlayer application thread. */
    fun setScrubbingModeEnabled(enabled: Boolean)

    /** Blocks the caller until a timestamp-validated frame is available or the request fails. */
    fun frameAt(positionMs: Long, maxWidthPx: Int, requestGeneration: Long): SeekPreviewPrecisionFrame

    fun cancel()

    fun close()
}

internal expect fun openSeekPreviewPrecisionSource(
    url: String,
    headers: Map<String, String>,
): SeekPreviewPrecisionSource?
