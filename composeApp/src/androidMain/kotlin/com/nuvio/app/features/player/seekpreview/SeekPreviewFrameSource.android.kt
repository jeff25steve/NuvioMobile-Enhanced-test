package com.nuvio.app.features.player.seekpreview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.player.aiostreams.Thumbnails
import androidx.media3.common.ColorInfo
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.app.core.network.SharedOkHttpClient
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val FrameTimeoutSeconds = 20L
private const val NetworkTimeoutMs = 10_000

private val seekPreviewHttpClient by lazy {
    SharedOkHttpClient.base.newBuilder()
        .connectTimeout(NetworkTimeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(NetworkTimeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}
private const val SeekToleranceUs = 2_000_000L
private const val GrabberMinBufferMs = 1_000
private const val GrabberMaxBufferMs = 2_000

internal inline fun <T> decodeSeekPreviewThumbnailWhileOpen(
    isClosed: () -> Boolean,
    decode: () -> T?,
): T? {
    if (isClosed()) return null
    val decoded = decode() ?: return null
    return if (isClosed()) null else decoded
}

internal fun cancelPendingSeekPreviewFrame(pending: AtomicReference<CompletableFuture<Bitmap>?>) {
    pending.getAndSet(null)?.cancel(true)
}

internal fun <T> installSeekPreviewFrameRequest(
    pending: AtomicReference<CompletableFuture<T>?>,
    request: CompletableFuture<T>,
    isReleased: () -> Boolean,
): Boolean {
    if (request.isDone || isReleased() || !pending.compareAndSet(null, request)) return false
    if (!request.isDone && !isReleased()) return true
    pending.compareAndSet(request, null)
    return false
}

internal fun <T> completeSeekPreviewFrameIfCurrent(
    pending: AtomicReference<CompletableFuture<T>?>,
    request: CompletableFuture<T>,
    value: T,
): Boolean = pending.compareAndSet(request, null) && request.complete(value)

internal fun shouldReadSeekPreviewFrame(hasActiveRequest: Boolean, isReleased: Boolean): Boolean =
    hasActiveRequest && !isReleased

internal data class SeekPreviewWant(val positionMs: Long, val showingMs: Long?)

internal class LatestSeekPreviewWant {
    private val latest = AtomicReference<SeekPreviewWant?>(null)

    fun offer(positionMs: Long, showingMs: Long?) {
        latest.set(SeekPreviewWant(positionMs, showingMs))
    }

    fun take(): SeekPreviewWant? = latest.getAndSet(null)

    fun clear() {
        latest.set(null)
    }

    fun hasPending(): Boolean = latest.get() != null
}

internal object SeekPreviewAndroid {
    @Volatile
    internal var appContext: Context? = null
        private set

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }
}

internal actual fun openSeekPreviewFrameSource(
    url: String,
    headers: Map<String, String>,
): SeekPreviewFrameSource? {
    val scheme = Uri.parse(url).scheme?.lowercase()
    if (scheme !in setOf("http", "https", "file", "content", null)) return null
    val context = SeekPreviewAndroid.appContext ?: return null
    return ExoSeekPreviewFrameSource(context, url, headers)
}

internal actual fun openSeekPreviewFeed(
    url: String,
    headers: Map<String, String>,
    onThumbnail: (positionMs: Long, bitmap: ImageBitmap?, error: String?) -> Unit,
): SeekPreviewFeed? {
    val uri = Uri.parse(url)
    if (uri.path.orEmpty().endsWith(".m3u8", ignoreCase = true)) return null
    val target = when (uri.scheme?.lowercase()) {
        "http", "https", null -> url
        "file" -> uri.path ?: return null
        else -> return null
    }
    val context = SeekPreviewAndroid.appContext ?: return null
    return NativeSeekPreviewFeed(context, target, headers, onThumbnail)
}

private class NativeSeekPreviewFeed(
    private val context: Context,
    private val url: String,
    headers: Map<String, String>,
    private val onThumbnail: (positionMs: Long, bitmap: ImageBitmap?, error: String?) -> Unit,
) : SeekPreviewFeed {
    private val main = Handler(Looper.getMainLooper())
    private val headers = headers.flatMap { (name, value) -> listOf(name, value) }.toTypedArray()
    private val thumbnailer = Executors.newSingleThreadExecutor { Thread(it, "thumbnails") }
    private val pendingWant = LatestSeekPreviewWant()
    private val wantDrainScheduled = AtomicBoolean(false)
    private var handle = 0L
    private val closed = AtomicBoolean(false)

    override fun want(positionMs: Long, showingMs: Long?) {
        if (closed.get()) return
        pendingWant.offer(positionMs, showingMs)
        scheduleWantDrain()
    }

    private fun scheduleWantDrain() {
        if (!wantDrainScheduled.compareAndSet(false, true)) return
        try {
            thumbnailer.execute {
                try {
                    while (!closed.get()) {
                        val request = pendingWant.take() ?: break
                        val activeHandle = open() ?: continue
                        Thumbnails.want(activeHandle, request.positionMs, request.showingMs ?: -1L)
                    }
                } finally {
                    wantDrainScheduled.set(false)
                    if (pendingWant.hasPending() && !closed.get()) scheduleWantDrain()
                }
            }
        } catch (_: RejectedExecutionException) {
            wantDrainScheduled.set(false)
            pendingWant.clear()
        }
    }

    override fun prepare() {
        submit { Thumbnails.prepare(it) }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        pendingWant.clear()
        runCatching {
            thumbnailer.execute {
                if (handle != 0L) Thumbnails.close(handle)
                handle = 0L
            }
        }
        thumbnailer.shutdown()
    }

    private fun submit(block: (Long) -> Unit) {
        runCatching { thumbnailer.execute { open()?.let(block) } }
    }

    private fun open(): Long? {
        if (closed.get()) return null
        if (handle != 0L) return handle
        return runCatching {
            Thumbnails.open(url, headers, Thumbnails.trustedRoots(context)) { at, jpeg, error ->
                val bitmap = decodeSeekPreviewThumbnailWhileOpen({ closed.get() }) {
                    jpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
                }
                if (jpeg == null || bitmap != null) {
                    val visible = bitmap?.takeIf { it.hasPreviewContent() }
                    main.post {
                        if (!closed.get()) onThumbnail(at, visible, error)
                    }
                }
            }
        }.onFailure { error ->
            main.post {
                if (!closed.get()) onThumbnail(-1L, null, error.toString())
            }
        }.getOrNull()?.also { handle = it }
    }
}

private class ExoSeekPreviewFrameSource(
    private val context: Context,
    private val url: String,
    private val headers: Map<String, String>,
) : SeekPreviewFrameSource {
    @Volatile
    private var grabber: ExoFrameGrabber? = null

    override fun frameAt(positionMs: Long, maxWidthPx: Int): ImageBitmap? {
        val targetMs = positionMs.coerceAtLeast(0L)
        val activeGrabber = grabber
        if (activeGrabber == null) {
            val opened = openGrabber(
                targetShortSidePx = seekPreviewTargetShortSidePx(maxWidthPx),
                startPositionMs = targetMs,
            )
            return opened.awaitFirstFrame().asImageBitmap()
        }
        return activeGrabber.frameAt(targetMs).asImageBitmap()
    }

    private fun openGrabber(targetShortSidePx: Int, startPositionMs: Long): ExoFrameGrabber = try {
        openAndAwait(targetShortSidePx, mimeType = null, startPositionMs = startPositionMs)
    } catch (error: PlaybackException) {
        if (error.errorCode != PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) throw error
        InAppLogger.info("Player/SeekPreview", "container not recognised, retrying as HLS")
        openAndAwait(targetShortSidePx, mimeType = MimeTypes.APPLICATION_M3U8, startPositionMs = startPositionMs)
    }

    private fun openAndAwait(targetShortSidePx: Int, mimeType: String?, startPositionMs: Long): ExoFrameGrabber {
        val created = onMainThread {
            ExoFrameGrabber(context, url, headers, targetShortSidePx, mimeType, startPositionMs).also {
                grabber = it
            }
        }
        try {
            created.awaitFirstFrame()
        } catch (error: Throwable) {
            if (grabber === created) grabber = null
            runCatching { onMainThread { created.release() } }
            throw error
        }
        return created
    }

    override fun cancel() {
        grabber?.cancelPendingFrame()
    }

    override fun close() {
        val activeGrabber = grabber ?: return
        grabber = null
        runCatching { onMainThread { activeGrabber.release() } }
    }
}

@OptIn(UnstableApi::class)
private class ExoFrameGrabber(
    context: Context,
    url: String,
    headers: Map<String, String>,
    targetShortSidePx: Int,
    mimeType: String?,
    startPositionMs: Long,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pending = AtomicReference<CompletableFuture<Bitmap>?>(null)
    private val queued = AtomicReference<CompletableFuture<Bitmap>?>(null)
    private val frameNeedsRendering = AtomicBoolean(false)
    private val framePublicationLock = Any()

    private var lastFrame: Bitmap? = null
    private val firstFrame = CompletableFuture<Bitmap>()
    private val released = AtomicBoolean(false)
    private val player: ExoPlayer

    init {
        val userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        val httpFactory = OkHttpDataSource.Factory(seekPreviewHttpClient)
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) })
            .apply { if (userAgent != null) setUserAgent(userAgent) }
        val mediaSourceFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context, httpFactory),
            DefaultExtractorsFactory(),
        )
        val renderersFactory = RenderersFactory { _, videoListener, _, _, _ ->
            arrayOf<Renderer>(GrabberVideoRenderer(context, videoListener))
        }
        player = ExoPlayer.Builder(context, renderersFactory, mediaSourceFactory)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(GrabberMinBufferMs, GrabberMaxBufferMs, 0, 0)
                    .build(),
            )
            .setSeekParameters(SeekParameters(SeekToleranceUs, SeekToleranceUs))
            .build()
        player.addAnalyticsListener(Listener())
        player.setVideoEffects(
            listOf(
                Presentation.createForShortSide(targetShortSidePx),
                MatrixTransformation { Matrix().apply { setScale(1f, -1f) } },
                FrameReader(),
            ),
        )
        pending.set(firstFrame)
        player.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(mimeType).build(), startPositionMs)
        player.playWhenReady = false
        player.prepare()
    }

    fun awaitFirstFrame(): Bitmap = await(firstFrame)

    fun frameAt(positionMs: Long): Bitmap {
        val request = CompletableFuture<Bitmap>()
        check(!released.get() && queued.compareAndSet(null, request)) { "frame request unavailable" }
        mainHandler.post {
            try {
                if (queued.get() !== request || request.isDone || released.get()) {
                    request.cancel(true)
                    return@post
                }
                val error = player.playerError
                when {
                    error != null -> request.completeExceptionally(error)
                    !installSeekPreviewFrameRequest(pending, request, released::get) ->
                        request.completeExceptionally(IllegalStateException("frame request unavailable"))
                    !request.isDone -> {
                        frameNeedsRendering.set(false)
                        player.seekTo(positionMs)
                    }
                }
            } finally {
                queued.compareAndSet(request, null)
            }
        }
        return try {
            await(request)
        } finally {
            // A timed-out caller must revoke its main-thread handoff before another request.
            if (!request.isDone) request.cancel(true)
            queued.compareAndSet(request, null)
            pending.compareAndSet(request, null)
        }
    }

    fun cancelPendingFrame() {
        cancelPendingSeekPreviewFrame(queued)
        cancelPendingSeekPreviewFrame(pending)
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        cancelPendingFrame()
        player.release()
    }

    private fun await(future: CompletableFuture<Bitmap>): Bitmap = try {
        future.get(FrameTimeoutSeconds, TimeUnit.SECONDS)
    } catch (error: ExecutionException) {
        throw error.cause ?: error
    }

    private inner class Listener : AnalyticsListener {
        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
            pending.getAndSet(null)?.completeExceptionally(error)
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
            if (state == Player.STATE_READY && !frameNeedsRendering.get()) {
                synchronized(framePublicationLock) {
                    val repeat = lastFrame
                    val request = pending.getAndSet(null) ?: return
                    if (repeat != null) request.complete(repeat)
                    else request.completeExceptionally(IllegalStateException("no frame rendered"))
                }
            }
        }
    }

    private inner class FrameReader : GlEffect {
        override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
            SeekPreviewFrameShaderProgram(
                shouldCapture = { shouldReadSeekPreviewFrame(pending.get()?.isDone == false, released.get()) },
                captureFrame = { texture, _, buffer -> captureFrame(texture, buffer) },
                // The capture handles failures against its exact request. Shader-level errors
                // still flow through Media3's existing player-error callback.
                onCaptureFailure = { error -> InAppLogger.warn("Player/SeekPreview", "frame capture failed: ${error::class.simpleName}") },
            )
    }

    private fun captureFrame(inputTexture: GlTextureInfo, buffer: ByteBuffer) {
        val request = pending.get() ?: return
        if (!shouldReadSeekPreviewFrame(!request.isDone, released.get())) return
        var bitmap: Bitmap? = null
        var published = false
        try {
            val width = inputTexture.width
            val height = inputTexture.height
            GlUtil.focusFramebufferUsingCurrentContext(inputTexture.fboId, width, height)
            GlUtil.checkGlError()
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
            GlUtil.checkGlError()
            val captured = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap = captured
            buffer.rewind()
            captured.copyPixelsFromBuffer(buffer)
            // A READY repeat observes the same successfully completed frame, even if the
            // waiting decode worker wakes and queues its next seek during publication.
            synchronized(framePublicationLock) {
                published = completeSeekPreviewFrameIfCurrent(pending, request, captured)
                if (published) lastFrame = captured
            }
        } catch (error: Exception) {
            if (pending.compareAndSet(request, null)) request.completeExceptionally(error)
            throw error
        } finally {
            if (!published) bitmap?.recycle()
        }
    }

    private inner class GrabberVideoRenderer(
        context: Context,
        eventListener: VideoRendererEventListener,
    ) : MediaCodecVideoRenderer(
        MediaCodecVideoRenderer.Builder(context)
            .setMediaCodecSelector(MediaCodecSelector.DEFAULT)
            .setAllowedJoiningTimeMs(0)
            .setEventHandler(Util.createHandlerForCurrentOrMainLooper())
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(0),
    ) {
        private var frameRenderedSinceReset = false
        private var effectsFromPlayer: List<Effect> = emptyList()
        private var rotation: Effect? = null

        override fun onStreamChanged(
            formats: Array<Format>,
            startPositionUs: Long,
            offsetUs: Long,
            mediaPeriodId: MediaSource.MediaPeriodId,
        ) {
            super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
            frameRenderedSinceReset = false
            setRotation(null)
        }

        override fun setVideoEffects(effects: List<Effect>) {
            effectsFromPlayer = effects
            applyEffects()
        }

        override fun maybeInitializeProcessingPipeline(format: Format): Boolean {
            val sdrFormat = if (ColorInfo.isTransferHdr(format.colorInfo)) {
                format.buildUpon().setColorInfo(ColorInfo.SDR_BT709_LIMITED).build()
            } else {
                format
            }
            return super.maybeInitializeProcessingPipeline(sdrFormat)
        }

        override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
            val format = formatHolder.format
            if (format != null && format.rotationDegrees != 0) {
                setRotation(
                    ScaleAndRotateTransformation.Builder()
                        .setRotationDegrees((360 - format.rotationDegrees).toFloat())
                        .build(),
                )
                formatHolder.format = format.buildUpon().setRotationDegrees(0).build()
            }
            return super.onInputFormatChanged(formatHolder)
        }

        override fun isReady(): Boolean = frameRenderedSinceReset

        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            if (!frameRenderedSinceReset) super.render(positionUs, elapsedRealtimeUs)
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
            if (frameRenderedSinceReset) return false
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

        override fun renderOutputBufferV21(
            codec: MediaCodecAdapter,
            index: Int,
            presentationTimeUs: Long,
            releaseTimeNs: Long,
        ) {
            if (frameRenderedSinceReset) return
            frameRenderedSinceReset = true
            super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs)
        }

        override fun onPositionReset(
            positionUs: Long,
            joining: Boolean,
            sampleStreamIsResetToKeyFrame: Boolean,
        ) {
            frameRenderedSinceReset = false
            frameNeedsRendering.set(true)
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
}

private fun <T> onMainThread(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    val result = AtomicReference<Result<T>>()
    val done = CountDownLatch(1)
    Handler(Looper.getMainLooper()).post {
        result.set(runCatching(block))
        done.countDown()
    }
    check(done.await(FrameTimeoutSeconds, TimeUnit.SECONDS)) { "main thread busy" }
    return result.get().getOrThrow()
}
