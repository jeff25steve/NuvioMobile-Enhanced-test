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
    val positionSession = remember(exoPlayer) { HeroTrailerPositionSession() }
    // Disposal of an old player must never clear the replacement's container state.
    var playerContainer by remember(exoPlayer) { mutableStateOf<HeroTrailerTextureContainer?>(null) }
    var hasRenderedFirstFrame by remember(exoPlayer) { mutableStateOf(false) }
    var letterboxZoom by remember(exoPlayer) { mutableFloatStateOf(1f) }
    val letterboxZoomState = animateFloatAsState(
        targetValue = letterboxZoom,
        animationSpec = tween(durationMillis = 400),
        label = "heroTrailerLetterboxZoom",
    )

    DisposableEffect(exoPlayer, lifecycleOwner) {
        fun isPlayerTerminal(): Boolean =
            exoPlayer.playbackState == Player.STATE_ENDED || exoPlayer.playerError != null

        fun revealRenderedFrame() {
            val container = playerContainer ?: return
            val outputAttached = container.isAttachedTo(exoPlayer)
            val lifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val playerTerminal = isPlayerTerminal()
            if (!positionSession.canRevealFrame(outputAttached, lifecycleStarted, playerTerminal)) return
            // The retained poster is still underneath the video. Keep the texture
            // transparent until the currently attached player has drawn a frame.
            container.alpha = 1f
            if (positionSession.markReadyReported(outputAttached, lifecycleStarted, playerTerminal)) {
                latestOnReady.value()
            }
        }

        fun detachVideoSurface() {
            positionSession.onOutputDetached()
            playerContainer?.let { container ->
                if (container.isAttachedTo(exoPlayer)) {
                    container.alpha = 0f
                    container.detachPlayer(exoPlayer)
                }
            }
        }

        val listener = object : Player.Listener {

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_ENDED -> {
                        if (positionSession.markTerminal()) {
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

            override fun onRenderedFirstFrame() {
                if (!positionSession.onRenderedFrame(
                        outputAttached = playerContainer?.isAttachedTo(exoPlayer) == true,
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
                        playerContainer?.attachPlayer(exoPlayer)
                        revealRenderedFrame()
                        exoPlayer.play()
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
            playerContainer?.attachPlayer(exoPlayer)
            exoPlayer.play()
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

    LaunchedEffect(exoPlayer, hasRenderedFirstFrame) {
        letterboxZoom = 1f
        if (!hasRenderedFirstFrame) return@LaunchedEffect
        val tracker = LetterboxTracker()
        val sampler = LetterboxSampler()
        try {
            while (true) {
                delay(LetterboxDetector.SAMPLE_INTERVAL_MS)
                if (LetterboxDetector.isSampleWindowOver(exoPlayer.currentPosition, exoPlayer.duration)) break
                if (!exoPlayer.isPlaying) continue
                val textureView = playerContainer?.textureView ?: continue
                val bar = sampler.sample(textureView) ?: continue
                letterboxZoom = tracker.onSample(bar) ?: continue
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
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    attachPlayer(exoPlayer)
                }
            }
        },
        update = { container ->
            playerContainer = container
            if (playWhenReady && positionSession.active &&
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            ) {
                container.attachPlayer(exoPlayer)
            }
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

    /** READY is not visual readiness. Only the exact rendered-frame event records pixels. */
    fun onRenderedFrame(outputAttached: Boolean, playerTerminal: Boolean): Boolean {
        if (!active || !outputAttached || playerTerminal) return false
        frameOnAttachedOutput = true
        return true
    }

    fun canRevealFrame(outputAttached: Boolean, lifecycleStarted: Boolean, playerTerminal: Boolean): Boolean =
        active && frameOnAttachedOutput && outputAttached && lifecycleStarted && !playerTerminal

    fun markReadyReported(outputAttached: Boolean, lifecycleStarted: Boolean, playerTerminal: Boolean): Boolean {
        if (readyReported || !canRevealFrame(outputAttached, lifecycleStarted, playerTerminal)) return false
        readyReported = true
        return true
    }

    fun onOutputDetached() {
        frameOnAttachedOutput = false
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
        attachedPlayer?.clearVideoTextureView(textureView)
        attachedPlayer = player
        setVideoSize(player.videoSize)
        player.setVideoTextureView(textureView)
    }

    fun detachPlayer(player: ExoPlayer) {
        if (attachedPlayer === player) {
            player.clearVideoTextureView(textureView)
            attachedPlayer = null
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
