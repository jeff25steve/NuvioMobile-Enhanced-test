package com.nuvio.app.features.details.components

import android.content.Context
import android.graphics.Matrix
import android.view.TextureView
import android.widget.FrameLayout
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import com.nuvio.app.features.player.PlatformPlaybackDataSourceFactory
import com.nuvio.app.features.trailer.LetterboxDetector
import com.nuvio.app.features.trailer.LetterboxSampler
import com.nuvio.app.features.trailer.LetterboxTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
actual fun HeroTrailerPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    playWhenReady: Boolean,
    muted: Boolean,
    modifier: Modifier,
    startPositionMs: Long,
    onReady: () -> Unit,
    onEnded: () -> Unit,
    onError: () -> Unit,
    onPositionUpdate: (Long) -> Unit,
    onOutputReadyChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dataSourceFactory = remember(context) {
        PlatformPlaybackDataSourceFactory.create(
            context = context,
            defaultRequestHeaders = emptyMap(),
            defaultResponseHeaders = emptyMap(),
            useYoutubeChunkedPlayback = true,
        )
    }
    val exoPlayer = remember(sourceUrl, sourceAudioUrl, dataSourceFactory, lifecycleOwner) {
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                if (!sourceAudioUrl.isNullOrBlank()) {
                    setMediaSource(
                        MergingMediaSource(
                            mediaSourceFactory.createMediaSource(MediaItem.fromUri(sourceUrl)),
                            mediaSourceFactory.createMediaSource(MediaItem.fromUri(sourceAudioUrl)),
                        ),
                        startPositionMs.coerceAtLeast(0L),
                    )
                } else {
                    setMediaItem(MediaItem.fromUri(sourceUrl), startPositionMs.coerceAtLeast(0L))
                }
                repeatMode = Player.REPEAT_MODE_OFF
                volume = if (muted) 0f else 1f
                prepare()
            }
    }
    // Keep callbacks local to the exact player/source lease. The outgoing player
    // must not write through callbacks installed for its replacement.
    val latestPlayWhenReady = key(exoPlayer) { rememberUpdatedState(playWhenReady) }
    val latestOnReady = key(exoPlayer) { rememberUpdatedState(onReady) }
    val latestOnEnded = key(exoPlayer) { rememberUpdatedState(onEnded) }
    val latestOnError = key(exoPlayer) { rememberUpdatedState(onError) }
    val latestOnPositionUpdate = key(exoPlayer) { rememberUpdatedState(onPositionUpdate) }
    val latestOnOutputReadyChanged = key(exoPlayer) { rememberUpdatedState(onOutputReadyChanged) }
    val positionSession = remember(exoPlayer) { HeroTrailerPositionSession() }
    // Disposal of an old player must never clear the replacement's container state.
    var playerContainer by remember(exoPlayer) { mutableStateOf<HeroTrailerTextureContainer?>(null) }
    var hasRenderedFirstFrame by remember(exoPlayer) { mutableStateOf(false) }
    var outputSampleEpoch by remember(exoPlayer) { mutableIntStateOf(0) }
    var letterboxZoom by remember(exoPlayer) { mutableFloatStateOf(1f) }
    val letterboxZoomState = animateFloatAsState(
        targetValue = letterboxZoom,
        animationSpec = tween(durationMillis = 400),
        label = "heroTrailerLetterboxZoom",
    )

    fun isPlayerTerminal(): Boolean =
        exoPlayer.playbackState == Player.STATE_ENDED || exoPlayer.playerError != null

    fun retireOutputSampling() {
        hasRenderedFirstFrame = false
        // Explicit generation also cancels a stale sampler if loss and the
        // next first-frame callback arrive before the next recomposition.
        outputSampleEpoch++
        // Verified same-source letterbox zoom belongs to the player, not the
        // disposable output; retain it across surface loss/reattachment.
    }

    fun notifyOutputHidden() {
        if (positionSession.markOutputHidden()) latestOnOutputReadyChanged.value(false)
    }

    fun bindVideoSurface(container: HeroTrailerTextureContainer) {
        if (!positionSession.beginOutputBinding(
                alreadyAttached = container.isAttachedTo(exoPlayer),
                lifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
                playerTerminal = isPlayerTerminal(),
            )
        ) return
        // New output may have the same size as its predecessor. Invalidate and
        // cover the prior frame before Media3 can synchronously publish callbacks.
        retireOutputSampling()
        container.alpha = 0f
        notifyOutputHidden()
        container.attachPlayer(exoPlayer)
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {

        fun revealRenderedFrame() {
            val container = playerContainer ?: return
            val outputAttached = container.isAttachedTo(exoPlayer)
            val outputAvailable = container.textureView.isAvailable
            val lifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val playerTerminal = isPlayerTerminal()
            if (!positionSession.canRevealFrame(outputAttached, outputAvailable, lifecycleStarted, playerTerminal)) return
            // The retained poster is still underneath the video. Keep the texture
            // transparent until the currently attached player has drawn a frame.
            container.alpha = 1f
            if (positionSession.markOutputVisible(outputAttached, outputAvailable, lifecycleStarted, playerTerminal)) {
                latestOnOutputReadyChanged.value(true)
            }
            if (positionSession.markReadyReported(outputAttached, outputAvailable, lifecycleStarted, playerTerminal)) {
                latestOnReady.value()
            }
        }

        fun detachVideoSurface() {
            positionSession.onOutputDetached()
            retireOutputSampling()
            val container = playerContainer?.takeIf { it.isAttachedTo(exoPlayer) }
            container?.alpha = 0f
            notifyOutputHidden()
            container?.detachPlayer(exoPlayer)
        }

        val listener = object : Player.Listener {

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_ENDED -> {
                        if (positionSession.markTerminal()) {
                            notifyOutputHidden()
                            latestOnEnded.value()
                        }
                    }
                    else -> Unit
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (positionSession.active && !isPlayerTerminal()) {
                    playerContainer?.takeIf { it.isAttachedTo(exoPlayer) }?.setVideoSize(videoSize)
                }
            }

            override fun onSurfaceSizeChanged(width: Int, height: Int) {
                val container = playerContainer?.takeIf { it.isAttachedTo(exoPlayer) } ?: return
                // Media3 owns the TextureView listener. A destroyed SurfaceTexture
                // reports 0x0 even when the view is still attached to this player.
                // Keep the poster visible until the replacement output's frame.
                if (positionSession.onOutputSizeChanged(width, height)) {
                    retireOutputSampling()
                    container.alpha = 0f
                    notifyOutputHidden()
                }
            }

            override fun onRenderedFirstFrame() {
                val container = playerContainer ?: return
                // Media3 1.11.1 ExoPlayerImpl filters Player.Listener callbacks
                // by referential identity of its current video output. Its
                // TextureView binding creates a new owned Surface per attach.
                // Keep that output authority instead of intercepting the view's listener.
                if (!positionSession.onRenderedFrame(
                        outputAttached = container.isAttachedTo(exoPlayer),
                        outputAvailable = container.textureView.isAvailable,
                        playerTerminal = isPlayerTerminal(),
                    )
                ) return
                hasRenderedFirstFrame = true
                revealRenderedFrame()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (positionSession.markTerminal()) {
                    detachVideoSurface()
                    latestOnError.value()
                }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (latestPlayWhenReady.value && positionSession.active && !isPlayerTerminal()) {
                        playerContainer?.let(::bindVideoSurface)
                        if (positionSession.active && !isPlayerTerminal()) {
                            revealRenderedFrame()
                            exoPlayer.play()
                        }
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    exoPlayer.pause()
                    detachVideoSurface()
                }
                else -> Unit
            }
        }
        exoPlayer.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.removeListener(listener)
            positionSession.dispose(
                exoPlayer.currentPosition,
                playerTerminal = exoPlayer.playbackState == Player.STATE_ENDED || exoPlayer.playerError != null,
                callback = latestOnPositionUpdate.value,
            )
            detachVideoSurface()
            exoPlayer.stop()
            exoPlayer.release()
            playerContainer = null
        }
    }

    LaunchedEffect(exoPlayer, playWhenReady) {
        if (!positionSession.active || exoPlayer.playbackState == Player.STATE_ENDED || exoPlayer.playerError != null) {
            return@LaunchedEffect
        }
        val foregroundPlayback = playWhenReady &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        exoPlayer.playWhenReady = foregroundPlayback
        if (foregroundPlayback) {
            playerContainer?.let(::bindVideoSurface)
            if (positionSession.active && !isPlayerTerminal()) exoPlayer.play()
        } else {
            exoPlayer.pause()
        }
    }

    LaunchedEffect(exoPlayer, muted) {
        exoPlayer.volume = if (muted) 0f else 1f
    }

    LaunchedEffect(exoPlayer) {
        while (isActive && positionSession.active) {
            positionSession.reportPosition(exoPlayer.currentPosition, latestOnPositionUpdate.value)
            delay(500L)
        }
    }

    val samplingEpoch = outputSampleEpoch
    LaunchedEffect(exoPlayer, samplingEpoch, hasRenderedFirstFrame) {
        // The tracker only returns a non-null zoom for a positive stable bar.
        if (!hasRenderedFirstFrame || letterboxZoom > 1f) return@LaunchedEffect
        val tracker = LetterboxTracker()
        val sampler = LetterboxSampler()
        try {
            while (isActive && positionSession.active) {
                delay(LetterboxDetector.SAMPLE_INTERVAL_MS)
                if (outputSampleEpoch != samplingEpoch || !hasRenderedFirstFrame || !positionSession.active) break
                if (LetterboxDetector.isSampleWindowOver(exoPlayer.currentPosition, exoPlayer.duration)) break
                if (!exoPlayer.isPlaying) continue
                val textureView = playerContainer?.takeIf { it.isAttachedTo(exoPlayer) }
                    ?.textureView?.takeIf { it.isAvailable } ?: continue
                val bar = sampler.sample(textureView) ?: continue
                val zoom = tracker.onSample(bar) ?: continue
                if (outputSampleEpoch != samplingEpoch || !hasRenderedFirstFrame || !positionSession.active) break
                letterboxZoom = zoom
                break
            }
        } finally {
            sampler.release()
        }
    }

    AndroidView(
        modifier = modifier
            .clipToBounds()
            .graphicsLayer {
                scaleX = letterboxZoomState.value
                scaleY = letterboxZoomState.value
            },
        factory = { viewContext ->
            HeroTrailerTextureContainer(viewContext).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                alpha = 0f
                playerContainer = this
                bindVideoSurface(this)
            }
        },
        update = { container ->
            playerContainer = container
            if (playWhenReady) bindVideoSurface(container)
        },
    )
}

/**
 * Player-listener, position polling and disposal all execute on the UI thread.
 * Retire before calling a terminal callback that clears the saved position;
 * neither queued polling nor disposal may then restore it. A non-terminal
 * disposal still saves exactly one final position for an intentional pause.
 */
internal class HeroTrailerPositionSession {
    var active: Boolean = true
        private set
    private var frameOnAttachedOutput = false
    private var readyReported = false
    private var outputVisible = false

    /** Invalidate before any genuinely new binding, even if Media3 reports unchanged dimensions. */
    fun beginOutputBinding(alreadyAttached: Boolean, lifecycleStarted: Boolean, playerTerminal: Boolean): Boolean {
        if (!active || alreadyAttached || !lifecycleStarted || playerTerminal) return false
        onOutputDetached()
        return true
    }

    /** READY is not visual readiness; Media3's exact current-output frame and a real surface are required. */
    fun onRenderedFrame(outputAttached: Boolean, outputAvailable: Boolean, playerTerminal: Boolean): Boolean {
        if (!active || !outputAttached || !outputAvailable || playerTerminal) return false
        frameOnAttachedOutput = true
        return true
    }

    fun canRevealFrame(
        outputAttached: Boolean,
        outputAvailable: Boolean,
        lifecycleStarted: Boolean,
        playerTerminal: Boolean,
    ): Boolean = active && frameOnAttachedOutput && outputAttached && outputAvailable && lifecycleStarted && !playerTerminal

    fun markReadyReported(
        outputAttached: Boolean,
        outputAvailable: Boolean,
        lifecycleStarted: Boolean,
        playerTerminal: Boolean,
    ): Boolean {
        if (readyReported || !canRevealFrame(outputAttached, outputAvailable, lifecycleStarted, playerTerminal)) return false
        readyReported = true
        return true
    }

    /** Current live-output readiness is separate from the legacy once-per-player notification. */
    fun markOutputVisible(
        outputAttached: Boolean,
        outputAvailable: Boolean,
        lifecycleStarted: Boolean,
        playerTerminal: Boolean,
    ): Boolean {
        if (outputVisible || !canRevealFrame(outputAttached, outputAvailable, lifecycleStarted, playerTerminal)) return false
        outputVisible = true
        return true
    }

    fun markOutputHidden(): Boolean {
        if (!outputVisible) return false
        outputVisible = false
        return true
    }

    fun onOutputDetached() {
        frameOnAttachedOutput = false
    }

    /** Media3 uses 0x0 for no surface; LENGTH_UNSET (-1) means unknown, not detached. */
    fun onOutputSizeChanged(width: Int, height: Int): Boolean {
        if (width != 0 || height != 0) return false
        onOutputDetached()
        return true
    }

    fun markTerminal(): Boolean {
        if (!active) return false
        active = false
        return true
    }

    fun reportPosition(positionMs: Long, callback: (Long) -> Unit) {
        if (active) callback(positionMs)
    }

    fun dispose(positionMs: Long, playerTerminal: Boolean, callback: (Long) -> Unit) {
        val wasActive = markTerminal()
        if (wasActive && !playerTerminal) callback(positionMs)
    }
}

private class HeroTrailerTextureContainer(
    context: Context,
) : FrameLayout(context) {
    val textureView = TextureView(context)
    private val textureTransform = Matrix()
    private var videoAspectRatio = 16f / 9f
    private var attachedPlayer: ExoPlayer? = null

    init {
        clipChildren = true
        clipToPadding = true
        isFocusable = false
        addView(
            textureView,
            LayoutParams(MATCH_PARENT, MATCH_PARENT),
        )
        textureView.isFocusable = false
        textureView.isClickable = false
    }

    fun isAttachedTo(player: ExoPlayer): Boolean = attachedPlayer === player

    fun attachPlayer(player: ExoPlayer) {
        if (attachedPlayer === player) return
        alpha = 0f
        attachedPlayer?.let(::detachPlayer)
        attachedPlayer = player
        setVideoSize(player.videoSize)
        player.setVideoTextureView(textureView)
    }

    fun detachPlayer(player: ExoPlayer) {
        if (attachedPlayer === player) {
            // Retire our reference before Media3 may synchronously dispatch
            // an error from a surface detach timeout.
            attachedPlayer = null
            player.clearVideoTextureView(textureView)
        }
    }

    fun setVideoSize(videoSize: VideoSize) {
        if (videoSize.width <= 0 || videoSize.height <= 0) return
        videoAspectRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        updateTextureTransform()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        updateTextureTransform()
    }

    private fun updateTextureTransform() {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        if (viewWidth <= 0f || viewHeight <= 0f || videoAspectRatio <= 0f) return

        val viewAspectRatio = viewWidth / viewHeight
        textureTransform.reset()
        if (viewAspectRatio > videoAspectRatio) {
            val scaleY = viewAspectRatio / videoAspectRatio
            textureTransform.setScale(1f, scaleY, viewWidth / 2f, viewHeight / 2f)
        } else {
            val scaleX = videoAspectRatio / viewAspectRatio
            textureTransform.setScale(scaleX, 1f, viewWidth / 2f, viewHeight / 2f)
        }
        textureView.setTransform(textureTransform)
    }
}
