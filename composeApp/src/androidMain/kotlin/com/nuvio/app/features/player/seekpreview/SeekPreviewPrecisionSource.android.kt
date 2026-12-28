package com.nuvio.app.features.player.seekpreview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.PassthroughShaderProgram
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import com.nuvio.app.core.network.SharedOkHttpClient
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val PrecisionFrameTimeoutSeconds = 4L
private const val PrecisionNetworkTimeoutMs = 10_000
private const val PrecisionMinBufferMs = 1_000
private const val PrecisionMaxBufferMs = 2_000

private val seekPreviewPrecisionHttpClient by lazy {
    SharedOkHttpClient.base.newBuilder()
        .connectTimeout(PrecisionNetworkTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(PrecisionNetworkTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

internal actual fun openSeekPreviewPrecisionSource(
    url: String,
    headers: Map<String, String>,
): SeekPreviewPrecisionSource? {
    val uri = Uri.parse(url)
    val scheme = uri.scheme?.lowercase()
    if (scheme !in setOf("http", "https", "file", null)) return null
    if (uri.path.orEmpty().endsWith(".m3u8", ignoreCase = true)) return null
    val context = SeekPreviewAndroid.appContext ?: return null
    return ExoSeekPreviewPrecisionSource(context.applicationContext, url, headers)
}

private class ExoSeekPreviewPrecisionSource(
    private val context: Context,
    private val url: String,
    private val headers: Map<String, String>,
) : SeekPreviewPrecisionSource {
    @Volatile
    private var grabber: ExoSeekPreviewPrecisionGrabber? = null

    @Volatile
    private var scrubbingModeEnabled = false

    @Volatile
    private var closed = false

    override fun setScrubbingModeEnabled(enabled: Boolean) {
        if (closed) return
        scrubbingModeEnabled = enabled
        grabber?.setScrubbingModeEnabled(enabled)
    }

    override fun frameAt(
        positionMs: Long,
        maxWidthPx: Int,
        requestGeneration: Long,
    ): SeekPreviewPrecisionFrame {
        check(!closed) { "seek precision source is closed" }
        require(positionMs >= 0L) { "seek position must be non-negative" }
        val active = grabber ?: precisionOnMainThread {
            check(!closed) { "seek precision source is closed" }
            grabber ?: ExoSeekPreviewPrecisionGrabber(
                context = context,
                url = url,
                headers = headers,
                targetShortSidePx = seekPreviewTargetShortSidePx(maxWidthPx),
                initialScrubbingModeEnabled = scrubbingModeEnabled,
            ).also { grabber = it }
        }
        return active.frameAt(positionMs, requestGeneration)
    }

    override fun cancel() {
        grabber?.cancelPendingFrame()
    }

    override fun close() {
        if (closed) return
        closed = true
        val active = grabber
        grabber = null
        if (active != null) {
            runCatching { precisionOnMainThread { active.release() } }
        }
    }
}

private class PrecisionCaptureRequest(
    val generation: Long,
    val targetPositionMs: Long,
) {
    val future = CompletableFuture<SeekPreviewPrecisionFrame>()
    val captureClaimed = AtomicBoolean(false)

    @Volatile
    var toleranceUs: Long = seekPreviewPrecisionToleranceUs(null)
}

private data class PrecisionFormatState(
    val eligible: Boolean,
    val toleranceUs: Long,
    val rejectionReason: String?,
)

private class PrecisionOutputTicket(
    val request: PrecisionCaptureRequest,
    val bufferPresentationTimeUs: Long,
    val adjustedPresentationTimeUs: Long,
) {
    @Volatile
    var rendererReleasedFrame = false
}

@OptIn(UnstableApi::class)
private class ExoSeekPreviewPrecisionGrabber(
    context: Context,
    private val url: String,
    headers: Map<String, String>,
    targetShortSidePx: Int,
    initialScrubbingModeEnabled: Boolean,
) {
    private val released = AtomicBoolean(false)
    private val mediaItemSet = AtomicBoolean(false)
    private val activeRequest = AtomicReference<PrecisionCaptureRequest?>(null)
    private val outputTicket = AtomicReference<PrecisionOutputTicket?>(null)
    private val capturedGeneration = AtomicLong(Long.MIN_VALUE)
    private val videoRenderer = AtomicReference<PrecisionVideoRenderer?>(null)
    private val hardwareDecoderUnavailable = AtomicBoolean(false)
    private val player: ExoPlayer

    init {
        val userAgent = headers.entries.firstOrNull {
            it.key.equals("User-Agent", ignoreCase = true)
        }?.value
        val httpFactory = OkHttpDataSource.Factory(seekPreviewPrecisionHttpClient)
            .setDefaultRequestProperties(
                headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) },
            )
            .apply {
                if (userAgent != null) setUserAgent(userAgent)
            }
        val mediaSourceFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context, httpFactory),
            DefaultExtractorsFactory(),
        )
        val hardwareOnlySelector = MediaCodecSelector { mimeType, secure, tunneling ->
            if (secure) {
                // Precision refinement never opens a protected/DRM decoder path.
                hardwareDecoderUnavailable.set(true)
                emptyList()
            } else {
                MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
                    .filter {
                        isSeekPreviewPrecisionDecoderEligible(
                            hardwareAccelerated = it.hardwareAccelerated,
                            softwareOnly = it.softwareOnly,
                            secure = secure,
                        )
                    }
                    .also { hardwareDecoderUnavailable.set(it.isEmpty()) }
            }
        }
        val renderersFactory = RenderersFactory { _, videoListener, _, _, _ ->
            arrayOf<Renderer>(
                PrecisionVideoRenderer(
                    context = context,
                    eventListener = videoListener,
                    mediaCodecSelector = hardwareOnlySelector,
                    activeRequest = activeRequest,
                    outputTicket = outputTicket,
                    capturedGeneration = capturedGeneration,
                    onIneligibleFormat = ::failActiveRequest,
                ).also(videoRenderer::set),
            )
        }
        player = ExoPlayer.Builder(context, renderersFactory, mediaSourceFactory)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        PrecisionMinBufferMs,
                        PrecisionMaxBufferMs,
                        0,
                        0,
                    )
                    .build(),
            )
            .setSeekParameters(SeekParameters.EXACT)
            .build()
        player.setScrubbingModeParameters(ScrubbingModeParameters.DEFAULT)
        player.addAnalyticsListener(PlayerListener())
        player.setVideoEffects(
            listOf(
                Presentation.createForShortSide(targetShortSidePx),
                MatrixTransformation { Matrix().apply { setScale(1f, -1f) } },
                PrecisionFrameReader(),
            ),
        )
        player.playWhenReady = false
        if (initialScrubbingModeEnabled) {
            player.setScrubbingModeEnabled(true)
        }
    }

    fun setScrubbingModeEnabled(enabled: Boolean) {
        precisionOnMainThread {
            if (!released.get()) player.setScrubbingModeEnabled(enabled)
        }
    }

    fun frameAt(positionMs: Long, generation: Long): SeekPreviewPrecisionFrame {
        check(!released.get()) { "seek precision grabber is released" }
        require(positionMs >= 0L) { "seek position must be non-negative" }
        val request = PrecisionCaptureRequest(generation, positionMs)
        val previousRequest = activeRequest.getAndSet(request)
        if (previousRequest != null) {
            previousRequest.future.cancel(true)
            clearOutputTicket(previousRequest)
        }
        try {
            precisionOnMainThread {
                check(!released.get()) { "seek precision grabber is released" }
                // The main-thread handoff may outlive its caller. Never resurrect a request
                // that timed out, was cancelled, or was superseded while waiting in the queue.
                if (activeRequest.get() !== request || request.future.isDone) return@precisionOnMainThread
                outputTicket.get()?.takeIf { it.request !== request }?.let { staleTicket ->
                    outputTicket.compareAndSet(staleTicket, null)
                    videoRenderer.get()?.clearPendingTicket(staleTicket.request)
                }
                capturedGeneration.set(Long.MIN_VALUE)
                val playerError = player.playerError
                if (playerError != null) {
                    request.future.completeExceptionally(playerError)
                } else {
                    videoRenderer.get()?.applyCurrentFormatState(request)
                }
                if (!request.future.isDone && mediaItemSet.compareAndSet(false, true)) {
                    player.setMediaItem(MediaItem.Builder().setUri(url).build(), positionMs)
                    player.prepare()
                } else if (!request.future.isDone) {
                    player.seekTo(positionMs)
                }
            }
            return request.future.get(PrecisionFrameTimeoutSeconds, TimeUnit.SECONDS)
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        } catch (error: TimeoutException) {
            cancelRequest(request)
            if (hardwareDecoderUnavailable.get()) {
                throw SeekPreviewPrecisionUnsupportedException(
                    "no compatible hardware video decoder is available for precision refinement",
                )
            }
            throw IllegalStateException(
                "no timestamp-validated precision frame within ${PrecisionFrameTimeoutSeconds}s",
                error,
            )
        } finally {
            if (!request.future.isDone) request.future.cancel(true)
            activeRequest.compareAndSet(request, null)
            clearOutputTicket(request)
        }
    }
    fun cancelPendingFrame() {
        val request = activeRequest.getAndSet(null) ?: return
        request.future.cancel(true)
        clearOutputTicket(request)
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        precisionOnMainThread {
            activeRequest.getAndSet(null)?.future?.cancel(true)
            outputTicket.set(null)
            player.release()
            videoRenderer.set(null)
        }
    }

    private fun cancelRequest(request: PrecisionCaptureRequest) {
        activeRequest.compareAndSet(request, null)
        request.future.cancel(true)
        clearOutputTicket(request)
    }

    private fun failActiveRequest(error: Throwable) {
        val request = activeRequest.get() ?: return
        if (!activeRequest.compareAndSet(request, null)) return
        capturedGeneration.set(request.generation)
        clearOutputTicket(request)
        request.future.completeExceptionally(error)
    }

    private fun clearOutputTicket(request: PrecisionCaptureRequest) {
        val ticket = outputTicket.get() ?: return
        if (ticket.request === request) outputTicket.compareAndSet(ticket, null)
        videoRenderer.get()?.clearPendingTicket(request)
    }

    private inner class PlayerListener : AnalyticsListener {
        override fun onPlayerError(
            eventTime: AnalyticsListener.EventTime,
            error: PlaybackException,
        ) {
            if (
                hardwareDecoderUnavailable.get() ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED
            ) {
                failActiveRequest(
                    SeekPreviewPrecisionUnsupportedException(
                        "no compatible hardware video decoder is available for precision refinement",
                    ),
                )
            } else {
                failActiveRequest(
                    SeekPreviewPrecisionSourceFailureException(
                        "Media3 precision player failed",
                        error,
                    ),
                )
            }
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
            if (state == Player.STATE_ENDED) {
                failActiveRequest(
                    SeekPreviewPrecisionSourceFailureException(
                        "stream ended before a precise preview frame arrived",
                        IllegalStateException("decoder reached end of stream"),
                    ),
                )
            }
        }
    }

    private inner class PrecisionFrameReader : GlEffect {
        override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
            SeekPreviewFrameShaderProgram(
                captureFrame = ::capturePrecisionFrame,
                onCaptureFailure = { error ->
                    failActiveRequest(
                        SeekPreviewPrecisionSourceFailureException(
                            "Media3 GL precision frame readback failed",
                            error,
                        ),
                    )
                },
            )
    }

    private fun capturePrecisionFrame(
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long,
        buffer: ByteBuffer,
    ) {
        val request = activeRequest.get() ?: return
        val ticket = outputTicket.get() ?: return
        if (
            ticket.request !== request ||
            !ticket.rendererReleasedFrame ||
            request.future.isDone ||
            capturedGeneration.get() == request.generation ||
            (presentationTimeUs != ticket.bufferPresentationTimeUs &&
                presentationTimeUs != ticket.adjustedPresentationTimeUs)
        ) {
            return
        }

        GlUtil.focusFramebufferUsingCurrentContext(
            inputTexture.fboId,
            inputTexture.width,
            inputTexture.height,
        )
        GlUtil.checkGlError()
        GLES20.glReadPixels(
            0,
            0,
            inputTexture.width,
            inputTexture.height,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            buffer,
        )
        GlUtil.checkGlError()

        val bitmap = Bitmap.createBitmap(
            inputTexture.width,
            inputTexture.height,
            Bitmap.Config.ARGB_8888,
        )
        var ownershipTransferred = false
        try {
            buffer.rewind()
            bitmap.copyPixelsFromBuffer(buffer)
            if (activeRequest.get() === request && request.captureClaimed.compareAndSet(false, true)) {
                val ticketReleased = outputTicket.compareAndSet(ticket, null)
                if (ticketReleased && activeRequest.get() === request && !request.future.isDone) {
                    capturedGeneration.set(request.generation)
                    val published = request.future.complete(
                        SeekPreviewPrecisionFrame(
                            presentationTimeUs = ticket.adjustedPresentationTimeUs,
                            bitmap = bitmap.asImageBitmap(),
                        ),
                    )
                    if (published) ownershipTransferred = true
                } else if (activeRequest.get() === request && !request.future.isDone) {
                    // The output changed while readback was in progress; allow a later
                    // valid frame to claim this request instead of leaving it stuck.
                    request.captureClaimed.set(false)
                }
            }
        } finally {
            if (!ownershipTransferred) bitmap.recycle()
        }
    }
}

// A capture effect must remain a valid pass-through effect: downstream owns the output
// texture and returns it through releaseOutputFrame(). That release is what returns the
// input texture and re-arms this program for another frame.
internal class SeekPreviewFrameShaderProgram(
    private val captureFrame: (GlTextureInfo, Long, ByteBuffer) -> Unit,
    private val onCaptureFailure: (Exception) -> Unit,
    private val shouldCapture: () -> Boolean = { true },
) : PassthroughShaderProgram() {
    private var buffer: ByteBuffer = ByteBuffer.allocateDirect(0)

    override fun queueInputFrame(
        glObjectsProvider: GlObjectsProvider,
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long,
    ) {
        try {
            if (shouldCapture()) {
                val width = inputTexture.width
                val height = inputTexture.height
                val byteCount = width.toLong() * height.toLong() * 4L
                if (width <= 0 || height <= 0 || byteCount <= 0L || byteCount > Int.MAX_VALUE) {
                    throw IllegalStateException("invalid seek preview frame dimensions: ${width}x${height}")
                }
                if (buffer.capacity() != byteCount.toInt()) {
                    buffer = ByteBuffer.allocateDirect(byteCount.toInt())
                }
                buffer.clear()
                captureFrame(inputTexture, presentationTimeUs, buffer)
            }
        } catch (error: Exception) {
            onCaptureFailure(error)
            if (error is GlUtil.GlException) onError(error)
        }

        // Do not call InputListener callbacks here. PassthroughShaderProgram forwards
        // the frame, and releaseOutputFrame() returns the input only after downstream
        // has finished consuming it.
        super.queueInputFrame(glObjectsProvider, inputTexture, presentationTimeUs)
    }
}

@UnstableApi
private class PrecisionVideoRenderer(
    context: Context,
    eventListener: VideoRendererEventListener,
    mediaCodecSelector: MediaCodecSelector,
    private val activeRequest: AtomicReference<PrecisionCaptureRequest?>,
    private val outputTicket: AtomicReference<PrecisionOutputTicket?>,
    private val capturedGeneration: AtomicLong,
    private val onIneligibleFormat: (Throwable) -> Unit,
) : MediaCodecVideoRenderer(
    MediaCodecVideoRenderer.Builder(context)
        .setMediaCodecSelector(mediaCodecSelector)
        .setAllowedJoiningTimeMs(0)
        .setEventHandler(Util.createHandlerForCurrentOrMainLooper())
        .setEventListener(eventListener)
        .setMaxDroppedFramesToNotify(0),
) {
    private var effectsFromPlayer: List<Effect> = emptyList()
    private var rotation: Effect? = null

    @Volatile
    private var precisionFormatState: PrecisionFormatState? = null

    fun clearPendingTicket(request: PrecisionCaptureRequest) {
        val ticket = outputTicket.get() ?: return
        if (ticket.request === request) outputTicket.compareAndSet(ticket, null)
    }

    fun applyCurrentFormatState(request: PrecisionCaptureRequest) {
        val state = precisionFormatState ?: return
        if (!state.eligible) {
            onIneligibleFormat(
                SeekPreviewPrecisionUnsupportedException(
                    state.rejectionReason ?: "video format is not eligible for precision refinement",
                ),
            )
        } else {
            request.toleranceUs = state.toleranceUs
        }
    }

    override fun onStreamChanged(
        formats: Array<Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
        setRotation(null)
        precisionFormatState = null
        outputTicket.set(null)
    }

    override fun setVideoEffects(effects: List<Effect>) {
        effectsFromPlayer = effects
        applyEffects()
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        val format = formatHolder.format
        if (format != null) {
            val rotationEffect = if (format.rotationDegrees != 0) {
                ScaleAndRotateTransformation.Builder()
                    .setRotationDegrees((360 - format.rotationDegrees).toFloat())
                    .build()
            } else {
                null
            }
            setRotation(rotationEffect)
            if (format.rotationDegrees != 0) {
                // Apply the container rotation in the existing GL effects pipeline exactly once.
                formatHolder.format = format.buildUpon().setRotationDegrees(0).build()
            }
        }
        val state = if (format == null) {
            PrecisionFormatState(
                eligible = false,
                toleranceUs = seekPreviewPrecisionToleranceUs(null),
                rejectionReason = "video format metadata is unavailable",
            )
        } else {
            val colorInfo = format.colorInfo
            val eligible = isSeekPreviewPrecisionFormatEligible(
                sampleMimeType = format.sampleMimeType,
                codecs = format.codecs,
                hasExplicitSdrTransfer = colorInfo?.colorTransfer == C.COLOR_TRANSFER_SDR,
                hasKnownSdrColorSpace = colorInfo?.colorSpace == C.COLOR_SPACE_BT709 ||
                    colorInfo?.colorSpace == C.COLOR_SPACE_BT601,
                hasHdrStaticInfo = colorInfo?.hdrStaticInfo != null,
                hasDrm = format.drmInitData != null,
            )
            PrecisionFormatState(
                eligible = eligible,
                toleranceUs = seekPreviewPrecisionToleranceUs(format.frameRate),
                rejectionReason = if (eligible) null else
                    "precision refinement requires explicitly signalled SDR BT.709/BT.601 video without HDR, Dolby Vision or DRM",
            )
        }
        precisionFormatState = state
        activeRequest.get()?.let(::applyCurrentFormatState)
        return super.onInputFormatChanged(formatHolder)
    }

    override fun isReady(): Boolean {
        val request = activeRequest.get() ?: return true
        return request.future.isDone || super.isReady()
    }

    override fun processOutputBuffer(
        positionUs: Long,
        elapsedRealtimeUs: Long,
        codec: MediaCodecAdapter?,
        buffer: ByteBuffer?,
        bufferIndex: Int,
        bufferFlags: Int,
        sampleCount: Int,
        bufferPresentationTimeUs: Long,
        isDecodeOnlyBuffer: Boolean,
        isLastBuffer: Boolean,
        format: Format,
    ): Boolean {
        val request = activeRequest.get()
        if (
            shouldDrainSeekPreviewPrecisionOutput(
                hasActiveRequest = request != null,
                requestCompleted = request?.future?.isDone == true,
                frameAlreadyCaptured = request != null &&
                (capturedGeneration.get() == request.generation || request.captureClaimed.get()),
            )
        ) {
            val activeCodec = codec ?: return false
            val adjustedOutputTimeUs = seekPreviewAdjustedPresentationTimeUs(
                bufferPresentationTimeUs,
                getOutputStreamOffsetUs(),
            )
            dropOutputBuffer(
                activeCodec,
                bufferIndex,
                adjustedOutputTimeUs ?: bufferPresentationTimeUs,
            )
            return true
        }
        if (request == null) return false
        if (outputTicket.get() != null) return false

        if (isDecodeOnlyBuffer && !isLastBuffer) {
            return super.processOutputBuffer(
                positionUs,
                elapsedRealtimeUs,
                codec,
                buffer,
                bufferIndex,
                bufferFlags,
                sampleCount,
                bufferPresentationTimeUs,
                isDecodeOnlyBuffer,
                isLastBuffer,
                format,
            )
        }
        val adjustedPresentationTimeUs = seekPreviewAdjustedPresentationTimeUs(
            bufferPresentationTimeUs,
            getOutputStreamOffsetUs(),
        ) ?: run {
            val activeCodec = codec ?: return false
            onIneligibleFormat(
                SeekPreviewPrecisionSourceFailureException(
                    "decoded presentation timestamp overflows the media timeline",
                    IllegalStateException("output stream offset caused timestamp overflow"),
                ),
            )
            dropOutputBuffer(activeCodec, bufferIndex, bufferPresentationTimeUs)
            return true
        }
        val targetUs = request.targetPositionMs.takeIf { it <= Long.MAX_VALUE / 1_000L }
            ?.times(1_000L)
            ?: run {
                onIneligibleFormat(IllegalArgumentException("precision target timestamp overflows microseconds"))
                return false
            }
        val latestAcceptedUs = if (request.toleranceUs > Long.MAX_VALUE - targetUs) {
            Long.MAX_VALUE
        } else {
            targetUs + request.toleranceUs
        }
        if (adjustedPresentationTimeUs > latestAcceptedUs) {
            val activeCodec = codec ?: return false
            onIneligibleFormat(
                SeekPreviewPrecisionSourceFailureException(
                    "decoder output passed the requested precision timestamp window",
                    IllegalStateException("decoded frame is later than the allowed presentation-time window"),
                ),
            )
            dropOutputBuffer(activeCodec, bufferIndex, adjustedPresentationTimeUs)
            return true
        }
        if (
            !isSeekPreviewPrecisionTimestampUsUsable(
                presentationTimeUs = adjustedPresentationTimeUs,
                requestedPositionMs = request.targetPositionMs,
                toleranceUs = request.toleranceUs,
            )
        ) {
            return super.processOutputBuffer(
                positionUs,
                elapsedRealtimeUs,
                codec,
                buffer,
                bufferIndex,
                bufferFlags,
                sampleCount,
                bufferPresentationTimeUs,
                isDecodeOnlyBuffer,
                isLastBuffer,
                format,
            )
        }

        val ticket = PrecisionOutputTicket(
            request = request,
            bufferPresentationTimeUs = bufferPresentationTimeUs,
            adjustedPresentationTimeUs = adjustedPresentationTimeUs,
        )
        if (!outputTicket.compareAndSet(null, ticket)) return false
        val processed = super.processOutputBuffer(
            positionUs,
            elapsedRealtimeUs,
            codec,
            buffer,
            bufferIndex,
            bufferFlags,
            sampleCount,
            bufferPresentationTimeUs,
            isDecodeOnlyBuffer,
            isLastBuffer,
            format,
        )
        if (!processed) outputTicket.compareAndSet(ticket, null)
        return processed
    }

    override fun renderOutputBufferV21(
        codec: MediaCodecAdapter,
        index: Int,
        presentationTimeUs: Long,
        releaseTimeNs: Long,
    ) {
        val ticket = outputTicket.get()
        val request = activeRequest.get()
        if (
            ticket != null &&
            ticket.request === request &&
            ticket.adjustedPresentationTimeUs == presentationTimeUs &&
            request?.future?.isDone == false
        ) {
            ticket.rendererReleasedFrame = true
        }
        super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs)
    }

    override fun dropOutputBuffer(codec: MediaCodecAdapter, index: Int, presentationTimeUs: Long) {
        val ticket = outputTicket.get()
        if (ticket?.adjustedPresentationTimeUs == presentationTimeUs) {
            outputTicket.compareAndSet(ticket, null)
        }
        super.dropOutputBuffer(codec, index, presentationTimeUs)
    }

    override fun skipOutputBuffer(codec: MediaCodecAdapter, index: Int, presentationTimeUs: Long) {
        // Media3 may consume a candidate without rendering it (for example, duplicate
        // release timestamps). Never let that skipped buffer pin the next capture ticket.
        val ticket = outputTicket.get()
        if (ticket?.adjustedPresentationTimeUs == presentationTimeUs) {
            outputTicket.compareAndSet(ticket, null)
        }
        super.skipOutputBuffer(codec, index, presentationTimeUs)
    }

    override fun onPositionReset(
        positionUs: Long,
        joining: Boolean,
        sampleStreamIsResetToKeyFrame: Boolean,
    ) {
        outputTicket.set(null)
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
    }

    private fun setRotation(value: Effect?) {
        rotation = value
        applyEffects()
    }

    private fun applyEffects() {
        super.setVideoEffects(listOfNotNull(rotation) + effectsFromPlayer)
    }
}

private fun <T> precisionOnMainThread(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    val result = AtomicReference<Result<T>>()
    val completed = CountDownLatch(1)
    Handler(Looper.getMainLooper()).post {
        result.set(runCatching(block))
        completed.countDown()
    }
    check(completed.await(PrecisionFrameTimeoutSeconds + 1L, TimeUnit.SECONDS)) {
        "main thread busy during seek precision request"
    }
    return result.get().getOrThrow()
}
