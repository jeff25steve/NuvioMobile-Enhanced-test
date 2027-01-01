package com.nuvio.app.features.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.util.Log
import android.util.TypedValue
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.LocaleList
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import com.nuvio.app.features.streams.redactedForLogs
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.features.streams.isClearKeyHlsPlayback
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.NetworkTypeObserver
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.CaptionStyleCompat
import com.nuvio.app.features.autosync.AutoSyncExtractorsFactory
import com.nuvio.app.features.audiosync.AudioSyncTaps
import com.nuvio.app.features.autosync.AutoSyncPreferencesRepository
import com.nuvio.app.features.autosync.LIBMPV_AUTOSYNC_FILE_PREFIX
import com.nuvio.app.features.autosync.rememberAutoSyncCoordinator
import com.nuvio.app.features.player.aiostreams.AiostreamsAss
import com.nuvio.app.features.player.aiostreams.AiostreamsAssEngine
import com.nuvio.app.features.player.anime.AnimeShaderStatusTracker
import com.nuvio.app.features.player.anime.AnimeShaders
import com.nuvio.app.features.player.anime.AnimeShaderSelection
import com.nuvio.app.features.player.anime.selectAnimeShaders
import com.nuvio.app.features.player.bluray.BlurayPlaybackSession
import com.nuvio.app.features.player.swdecoder.SoftwareVideoRenderer
import com.nuvio.app.features.autosync.rememberLibmpvAutoSyncCoordinator
import com.nuvio.app.R
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.streams.normalizeStreamType
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPVNode
import `is`.xyz.mpv.Utils
import com.nuvio.tv.libass.media.widget.AssSubtitleSurfaceView
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.CopyOnWriteArraySet

private const val TAG = "NuvioPlayer"
private const val PLAYER_DIAGNOSTIC_TAG = "NuvioPlayerDiag"
// Diagnostic-only grace period; do not trigger decoder/engine recovery from this heuristic.
private const val NO_FIRST_VIDEO_FRAME_DIAGNOSTIC_TIMEOUT_MS = 20_000L
private const val VIDEO_FRAME_OUTPUT_GAP_DIAGNOSTIC_TIMEOUT_MS = 5_000L
private const val VIDEO_FRAME_OUTPUT_GAP_MIN_POSITION_PROGRESS_MS = 2_000L
private const val SEEK_STALL_DIAGNOSTIC_TIMEOUT_MS = 15_000L

internal fun playbackDiagnosticMediaIdentity(mediaItem: MediaItem?): String? {
    if (mediaItem == null) return null
    return mediaItem.mediaId.takeIf { it.isNotBlank() }?.let { "id:$it" }
        ?: mediaItem.localConfiguration?.uri?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let { "uri:$it" }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun playbackDiagnosticEventMediaIdentity(eventTime: AnalyticsListener.EventTime): String? {
    val timeline = eventTime.timeline
    if (timeline.windowCount == 0 || eventTime.windowIndex !in 0 until timeline.windowCount) return null
    val mediaItem = timeline.getWindow(
        eventTime.windowIndex,
        androidx.media3.common.Timeline.Window(),
    ).mediaItem
    return playbackDiagnosticMediaIdentity(mediaItem)
}

internal fun bufferedAheadDurationMs(currentPositionMs: Long, bufferedPositionMs: Long): Long =
    (bufferedPositionMs.coerceAtLeast(0L) - currentPositionMs.coerceAtLeast(0L)).coerceAtLeast(0L)

internal class PlaybackDiagnostics {
    var prepareStartedAtMs: Long = 0L
        private set
    var attempt: Int = 0
        private set

    private var expectedMediaIdentity: String? = null
    private var firstManifestLoadTaskId: Long? = null
    private var firstManifestCompleted = false
    private val firstMediaLoadTaskIds = mutableMapOf<Int, Long>()
    private val completedMediaTrackTypes = mutableSetOf<Int>()
    private var playbackHasStarted = false
    private var rebufferingAfterPlayback = false
    private val rebufferLoadTaskIds = mutableMapOf<Int, Long>()
    var droppedVideoFrameCount: Long = 0L
        private set

    fun beginAttempt(startedAtMs: Long, expectedMediaIdentity: String? = null) {
        attempt += 1
        prepareStartedAtMs = startedAtMs
        this.expectedMediaIdentity = expectedMediaIdentity
        firstManifestLoadTaskId = null
        firstManifestCompleted = false
        firstMediaLoadTaskIds.clear()
        completedMediaTrackTypes.clear()
        playbackHasStarted = false
        rebufferingAfterPlayback = false
        rebufferLoadTaskIds.clear()
    }

    fun recordDroppedVideoFrames(droppedFrames: Int): Long {
        droppedVideoFrameCount = addDroppedVideoFrameCount(droppedVideoFrameCount, droppedFrames)
        return droppedVideoFrameCount
    }

    /**
     * LoadEventInfo.elapsedRealtimeMs is the event timestamp and loadDurationMs is the
     * duration up to that event. Subtracting the duration rejects old work that completes
     * after a newer prepare attempt has already begun.
     */
    fun isLoadForCurrentAttempt(
        loadEventElapsedRealtimeMs: Long,
        loadDurationMs: Long,
        eventMediaIdentity: String? = null,
    ): Boolean {
        if (
            prepareStartedAtMs <= 0L ||
            loadEventElapsedRealtimeMs < 0L ||
            loadDurationMs < 0L ||
            loadDurationMs > loadEventElapsedRealtimeMs ||
            (expectedMediaIdentity != null && eventMediaIdentity != expectedMediaIdentity)
        ) return false
        return loadEventElapsedRealtimeMs - loadDurationMs >= prepareStartedAtMs
    }

    fun isCurrentMediaIdentity(mediaIdentity: String?): Boolean =
        expectedMediaIdentity != null && expectedMediaIdentity == mediaIdentity

    fun markPlaybackStarted() {
        playbackHasStarted = true
    }

    fun markRebufferStarted() {
        if (!playbackHasStarted || rebufferingAfterPlayback) return
        rebufferingAfterPlayback = true
        rebufferLoadTaskIds.clear()
    }

    fun markReady() {
        rebufferingAfterPlayback = false
    }

    fun claimFirstLoad(dataType: Int, trackType: Int, loadTaskId: Long): Boolean = when (dataType) {
        C.DATA_TYPE_MANIFEST -> if (firstManifestLoadTaskId != null) false else {
            firstManifestLoadTaskId = loadTaskId
            true
        }
        C.DATA_TYPE_MEDIA -> if (trackType in firstMediaLoadTaskIds) false else {
            firstMediaLoadTaskIds[trackType] = loadTaskId
            true
        }
        else -> false
    }

    fun claimFirstCompletion(dataType: Int, trackType: Int, loadTaskId: Long): Boolean = when (dataType) {
        C.DATA_TYPE_MANIFEST -> if (firstManifestLoadTaskId != loadTaskId || firstManifestCompleted) false else {
            firstManifestCompleted = true
            true
        }
        C.DATA_TYPE_MEDIA -> if (
            firstMediaLoadTaskIds[trackType] != loadTaskId ||
            !completedMediaTrackTypes.add(trackType)
        ) false else true
        else -> false
    }

    fun claimRebufferLoad(dataType: Int, trackType: Int, loadTaskId: Long): Boolean {
        if (
            !playbackHasStarted ||
            !rebufferingAfterPlayback ||
            dataType != C.DATA_TYPE_MEDIA ||
            trackType in rebufferLoadTaskIds
        ) return false
        rebufferLoadTaskIds[trackType] = loadTaskId
        return true
    }

    fun claimRebufferLoadCompletion(dataType: Int, trackType: Int, loadTaskId: Long): Boolean {
        if (dataType != C.DATA_TYPE_MEDIA || rebufferLoadTaskIds[trackType] != loadTaskId) return false
        rebufferLoadTaskIds.remove(trackType)
        return true
    }
}

/**
 * Returns a selected text format for cue MIME/codec classification.
 *
 * Tracks.Group does not expose which selected adaptive format is currently active.
 */
internal fun selectedSubtitleFormat(tracks: Tracks): Format? {
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_TEXT) continue
        for (trackIndex in 0 until group.length) {
            if (group.isTrackSelected(trackIndex)) return group.getTrackFormat(trackIndex)
        }
    }
    return null
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
actual fun PlatformPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    clearKeys: String?,
    playbackDrm: PlaybackDrm?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    streamType: String?,
    useYoutubeChunkedPlayback: Boolean,
    modifier: Modifier,
    playWhenReady: Boolean,
    audioRoutePaused: Boolean,
    initialPositionMs: Long?,
    initialPositionRequestKey: String?,
    resizeMode: PlayerResizeMode,
    playbackEngine: AndroidPlaybackEngine?,
    animeContent: Boolean,
    useNativeController: Boolean,
    discPlaybackEnabled: Boolean,
    liveStream: Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onAudioRoutePlaybackIntentChanged: (Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
) {
    val playerSettings = remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState.value
    }
    val playerSourceKey = listOf(
        sourceUrl,
        sourceAudioUrl.orEmpty(),
        sanitizePlaybackHeaders(sourceHeaders),
        sanitizePlaybackResponseHeaders(sourceResponseHeaders),
        normalizeStreamType(streamType).orEmpty(),
        useYoutubeChunkedPlayback,
        initialPositionRequestKey.orEmpty(),
        clearKeys.orEmpty(),
        playbackDrm,
    )

    // Cast providers are not given ClearKey material, so encrypted streams stay local.
    val latestAudioRoutePaused = rememberUpdatedState(audioRoutePaused)
    val castBridge = rememberPlayerCastBridge(enabled = !useYoutubeChunkedPlayback && clearKeys.isNullOrBlank() && playbackDrm == null)
    if (castBridge != null) {
        SideEffect {
            castBridge.bind(
                source = PlayerCastSource(
                    url = sourceUrl,
                    audioUrl = sourceAudioUrl,
                    responseHeaders = sanitizePlaybackResponseHeaders(sourceResponseHeaders),
                    streamType = streamType,
                    initialPositionMs = initialPositionMs,
                ),
                snapshotSink = onSnapshot,
                controllerSink = onControllerReady,
                localRoutePaused = { latestAudioRoutePaused.value },
            )
        }
    }
    val surfaceOnControllerReady: (PlayerEngineController) -> Unit =
        if (castBridge != null) castBridge::onLocalControllerReady else onControllerReady
    val surfaceOnSnapshot: (PlayerPlaybackSnapshot) -> Unit =
        if (castBridge != null) castBridge::onLocalSnapshot else onSnapshot
    val surfaceOnError: (String?) -> Unit = { message ->
        if (message == null || castBridge?.isCasting != true) onError(message)
    }

    val sourceMimeType = remember(sourceUrl, sourceResponseHeaders, streamType) {
        playbackMediaItemFromUrl(
            sourceUrl,
            sanitizePlaybackResponseHeaders(sourceResponseHeaders),
            normalizeStreamType(streamType),
        ).localConfiguration?.mimeType
    }
    val audioSourceMimeType = remember(sourceAudioUrl, sourceResponseHeaders) {
        sourceAudioUrl?.let { audioUrl ->
            playbackMediaItemFromUrl(
                audioUrl,
                sanitizePlaybackResponseHeaders(sourceResponseHeaders),
                /* streamType= */ null,
            ).localConfiguration?.mimeType
        }
    }
    // Media3 documents ClearKey CENC for DASH only. ClearKey HLS has no published
    // packaging specification and is explicitly not supported by the HLS implementation.
    val drmClearKeyMarker = clearKeys?.takeIf(String::isNotBlank)
        ?: playbackDrm?.takeIf { it.scheme == PlaybackDrmScheme.ClearKey }?.let { "launch-clear-key" }
    val clearKeyHlsUnsupported =
        isUnsupportedClearKeyHls(drmClearKeyMarker, sourceMimeType, audioSourceMimeType) ||
            isClearKeyHlsPlayback(drmClearKeyMarker, streamType, sourceUrl, sourceAudioUrl)
    val requestedEngine = playbackEngine ?: playerSettings.androidPlaybackEngine
    val activeEngine by remember(playerSourceKey, requestedEngine, playbackDrm) {
        mutableStateOf(
            if (playbackDrm != null) ResolvedAndroidPlaybackEngine.ExoPlayer
            else requestedEngine.initialAndroidEngine(),
        )
    }

    LaunchedEffect(clearKeyHlsUnsupported, sourceUrl) {
        if (clearKeyHlsUnsupported) {
            surfaceOnError(
                "ClearKey-protected HLS is not supported on Android. Use DASH with CENC encryption or an unencrypted stream.",
            )
        }
    }

    LaunchedEffect(activeEngine, playerSourceKey, requestedEngine) {
        InAppLogger.info(
            "Player/Android",
            "engine=$activeEngine configured=$requestedEngine url=${InAppLogger.redactUrl(sourceUrl)} " +
                "audio=${!sourceAudioUrl.isNullOrBlank()} subtitles=${externalSubtitles.size} " +
                "streamType=${normalizeStreamType(streamType) ?: "unknown"}",
        )
    }

    if (!clearKeyHlsUnsupported) {
        when (activeEngine) {
            ResolvedAndroidPlaybackEngine.ExoPlayer -> ExoPlayerSurface(
                sourceUrl = sourceUrl,
                sourceAudioUrl = sourceAudioUrl,
                sourceHeaders = sourceHeaders,
                sourceResponseHeaders = sourceResponseHeaders,
                clearKeys = clearKeys,
                playbackDrm = playbackDrm,
                externalSubtitles = externalSubtitles,
                streamType = streamType,
                useYoutubeChunkedPlayback = useYoutubeChunkedPlayback,
                modifier = modifier,
                playWhenReady = playWhenReady && castBridge?.isCasting != true,
                audioRoutePaused = audioRoutePaused,
                initialPositionMs = initialPositionMs,
                initialPositionRequestKey = initialPositionRequestKey,
                resizeMode = resizeMode,
                useNativeController = useNativeController,
                animeContent = animeContent,
                discPlaybackEnabled = discPlaybackEnabled,
                liveStream = liveStream,
                onInitialPositionHandled = onInitialPositionHandled,
                onAudioRoutePlaybackIntentChanged = { requestedPlayback ->
                    if (castBridge?.isCasting != true) onAudioRoutePlaybackIntentChanged(requestedPlayback)
                },
                onControllerReady = surfaceOnControllerReady,
                onSnapshot = surfaceOnSnapshot,
                onError = surfaceOnError,
            )
            ResolvedAndroidPlaybackEngine.Libmpv -> {
                LaunchedEffect(initialPositionRequestKey) {
                    initialPositionRequestKey?.let { key ->
                        onInitialPositionHandled(key, false)
                    }
                }
                LibmpvPlayerSurface(
                    sourceUrl = sourceUrl,
                    sourceAudioUrl = sourceAudioUrl,
                    sourceHeaders = sourceHeaders,
                    clearKeys = clearKeys,
                    externalSubtitles = externalSubtitles,
                    modifier = modifier,
                    playWhenReady = playWhenReady && castBridge?.isCasting != true,
                    audioRoutePaused = audioRoutePaused,
                    onAudioRoutePlaybackIntentChanged = { requestedPlayback ->
                        if (castBridge?.isCasting != true) onAudioRoutePlaybackIntentChanged(requestedPlayback)
                    },
                    resizeMode = resizeMode,
                    videoOutput = playerSettings.androidLibmpvVideoOutput,
                    renderQuality = playerSettings.androidLibmpvRenderQuality,
                    upscaler = playerSettings.androidLibmpvUpscaler,
                    downscaler = playerSettings.androidLibmpvDownscaler,
                    chromaScaler = playerSettings.androidLibmpvChromaScaler,
                    debandEnabled = playerSettings.androidLibmpvDebandEnabled,
                    hardwareDecodingEnabled = playerSettings.androidLibmpvHardwareDecodingEnabled,
                    yuv420pEnabled = playerSettings.androidLibmpvYuv420pEnabled,
                    animeSelection = playerSettings.animeShaderSelection().forContent(animeContent),
                    animeContent = animeContent,
                    preferredSubtitleLanguage = playerSettings.preferredSubtitleLanguage,
                    liveStream = liveStream,
                    onControllerReady = surfaceOnControllerReady,
                    onSnapshot = surfaceOnSnapshot,
                    onError = surfaceOnError,
                )
            }
        }
    }
    if (castBridge != null) {
        PlayerCastOverlay(bridge = castBridge, modifier = modifier)
    }
}

internal fun isUnsupportedClearKeyHls(
    clearKeys: String?,
    mimeType: String?,
    audioMimeType: String? = null,
): Boolean =
    !clearKeys.isNullOrBlank() &&
        (mimeType == MimeTypes.APPLICATION_M3U8 || audioMimeType == MimeTypes.APPLICATION_M3U8)

private enum class ResolvedAndroidPlaybackEngine {
    ExoPlayer,
    Libmpv,
}

private fun AndroidPlaybackEngine.initialAndroidEngine(): ResolvedAndroidPlaybackEngine =
    when (this) {
        AndroidPlaybackEngine.Auto,
        AndroidPlaybackEngine.ExoPlayer -> ResolvedAndroidPlaybackEngine.ExoPlayer
        AndroidPlaybackEngine.Libmpv -> ResolvedAndroidPlaybackEngine.Libmpv
    }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    clearKeys: String?,
    playbackDrm: PlaybackDrm?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    streamType: String?,
    useYoutubeChunkedPlayback: Boolean,
    modifier: Modifier,
    playWhenReady: Boolean,
    audioRoutePaused: Boolean,
    initialPositionMs: Long?,
    initialPositionRequestKey: String?,
    resizeMode: PlayerResizeMode,
    useNativeController: Boolean,
    animeContent: Boolean,
    discPlaybackEnabled: Boolean,
    liveStream: Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onAudioRoutePlaybackIntentChanged: (Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
) {
    val context = LocalContext.current
    val diskCacheOwner = LocalPlayerDiskCacheOwner.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnSnapshot = rememberUpdatedState(onSnapshot)
    val latestOnError = rememberUpdatedState(onError)
    val latestAnimeContent = rememberUpdatedState(animeContent)
    val latestOnInitialPositionHandled = rememberUpdatedState(onInitialPositionHandled)
    val latestOnAudioRoutePlaybackIntentChanged = rememberUpdatedState(onAudioRoutePlaybackIntentChanged)
    val latestAudioRoutePaused = rememberUpdatedState(audioRoutePaused)
    val latestPlayWhenReady = rememberUpdatedState(playWhenReady)
    val coroutineScope = rememberCoroutineScope()

    val playerSettings = remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState.value
    }

    val sanitizedSourceHeaders = remember(sourceHeaders) {
        sanitizePlaybackHeaders(sourceHeaders)
    }
    val sanitizedSourceResponseHeaders = remember(sourceResponseHeaders) {
        sanitizePlaybackResponseHeaders(sourceResponseHeaders)
    }
    val normalizedStreamType = remember(streamType) {
        normalizeStreamType(streamType)
    }
    val useLibmpvAss = playerSettings.useLibmpvAss && AiostreamsAss.isAvailable
    val useLibass = playerSettings.useLibass && !useLibmpvAss
    val aiostreamsAss = remember {
        if (useLibmpvAss) AiostreamsAssEngine(context, playerSettings.tunnelingEnabled) else null
    }
    val libassRenderMode = playerSettings.libassRenderMode
    val playerSourceKey = listOf(
        sourceUrl,
        sourceAudioUrl.orEmpty(),
        sanitizedSourceHeaders,
        sanitizedSourceResponseHeaders,
        normalizedStreamType.orEmpty(),
        useYoutubeChunkedPlayback,
        initialPositionRequestKey.orEmpty(),
        clearKeys.orEmpty(),
        playbackDrm,
    )
    // Prefer parsed Live TV DRM, including its license URL and headers. Existing player
    // ClearKey support remains the fallback for streams using the legacy clearKeys field.
    val drmSessionManagerProvider = remember(clearKeys, playbackDrm, sanitizedSourceHeaders) {
        playbackDrm?.exoDrmSessionManagerProvider(
            sourceUrl = sourceUrl,
            requestHeaders = sanitizedSourceHeaders,
        ) ?: clearKeys?.takeIf(String::isNotBlank)?.let { keys ->
            Log.i(TAG, "DRM: ClearKey with ${keys.count { it == ',' } + 1} key(s)")
            DrmSessionManagerProvider { ClearKeyDrmSessionManager(keys) }
        }
    }
    // Tracks whether an ASS track was actively selected and video effects need activation.
    // When this flips to true, the player remember key changes and player rebuilds with effects.
    var videoEffectsNeeded by remember(playerSourceKey) { mutableStateOf(false) }
    var animeRebuildGeneration by remember(playerSourceKey) { mutableStateOf(0) }
    var animeEnhancementStatus by remember(playerSourceKey) { mutableStateOf<AnimeEnhancementStatus?>(null) }
    val animeStatusTracker = remember(playerSourceKey) {
        val mainHandler = Handler(android.os.Looper.getMainLooper())
        AnimeShaderStatusTracker { status -> mainHandler.post { animeEnhancementStatus = status } }
    }
    val exoVideoEffects = remember(playerSourceKey) { ExoVideoEffectsHolder() }
    val playbackDiagnostics = remember(playerSourceKey) { PlaybackDiagnostics() }
    val videoStartupWatchdog = remember(playerSourceKey) { ExoVideoStartupWatchdog() }
    val videoFrameOutputGapWatchdog = remember(playerSourceKey) { VideoFrameOutputGapWatchdog() }
    val seekStallWatchdog = remember(playerSourceKey) { ExoSeekStallWatchdog() }
    var subtitleDelayMs by remember(playerSourceKey) { mutableStateOf(0) }
    var selectedExternalSubtitleMimeType by remember(playerSourceKey) { mutableStateOf<String?>(null) }
    // Addon subtitle attached by media reload. A player rebuild (libass VIDEO_EFFECT) prepares
    // resolvedMediaItem again, so it must carry this subtitle or the selection is lost.
    val subtitleRouteAuthority = remember(context, playerSourceKey, liveStream, diskCacheOwner) {
        SubtitleRouteAuthority(capturePlaybackSubtitleOwnerFence())
    }
    DisposableEffect(subtitleRouteAuthority) {
        onDispose { subtitleRouteAuthority.retire() }
    }
    var attachedAddonSubtitleConfig by remember(playerSourceKey, subtitleRouteAuthority) {
        mutableStateOf<MediaItem.SubtitleConfiguration?>(null)
    }
    val latestSubtitleDelayMs = rememberUpdatedState(subtitleDelayMs)
    // Read by the loading and playback threads; outlives player rebuilds of the same surface.
    val audioDelayUs = remember { AtomicLong(0L) }
    val selectedAudioTrack = remember(playerSourceKey) { AtomicBoolean(false) }
    val effectiveAudioDelayUsProvider = remember(playerSourceKey) {
        { effectiveAudioDelayUs(selectedAudioTrack.get(), audioDelayUs.get()) }
    }
    // Read by the playback thread's audio sink; every rebuilt player picks up the current gain.
    val audioAmplificationDb = remember { AtomicInteger(AUDIO_AMPLIFICATION_MIN_DB) }
    val centerMixLevelDb = remember { AtomicInteger(0) }
    // The current player's FFmpeg audio renderer, for center mix changes during playback.
    val ffmpegAudioRenderer = remember { AtomicReference<FfmpegAudioRenderer?>(null) }
    val latestExternalSubtitleMimeType = rememberUpdatedState(selectedExternalSubtitleMimeType)
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var alwaysFrameRateController by remember { mutableStateOf<AlwaysVideoFrameRateController?>(null) }
    var currentVideoFrameRate by remember(playerSourceKey) { mutableStateOf(Float.NaN) }
    var videoAspectRatio by remember(playerSourceKey) { mutableStateOf(0f) }
    val latestVideoAspectRatio = rememberUpdatedState(videoAspectRatio)
    val latestResizeMode = rememberUpdatedState(resizeMode)
    var currentSubtitleStyle by remember { mutableStateOf(SubtitleStyleState.DEFAULT) }
    val subtitlePresenter = remember(playerSourceKey) { SubtitleCuePresenter { currentSubtitleStyle } }
    val nativeSubtitleRtlSession = remember(playerSourceKey) {
        AtomicReference(PlayerSubtitleRtlFix.newSession())
    }
    val nativeSubtitleRtlTrackIdentity = remember(playerSourceKey) {
        AtomicReference<String?>(null)
    }
    var sidecarControllerRef by remember { mutableStateOf<SidecarSubtitleController?>(null) }
    val subtitleStyleGuard = remember { SubtitleStyleGuard() }
    var decoderPriorityOverride by remember(playerSourceKey) { mutableStateOf<Int?>(null) }
    var audioDecoderPriorityOverride by remember(playerSourceKey) { mutableStateOf<Int?>(null) }
    val excludedVideoMediaCodecs = remember(playerSourceKey) { CopyOnWriteArraySet<FailedMediaCodecIdentity>() }
    val excludedAudioMediaCodecs = remember(playerSourceKey) { CopyOnWriteArraySet<FailedMediaCodecIdentity>() }
    var decoderExclusionGeneration by remember(playerSourceKey) { mutableStateOf(0) }
    var forceSoftwareVideoFallback by remember(playerSourceKey) { mutableStateOf(false) }
    var fallbackStartPositionMs by remember(playerSourceKey) { mutableStateOf<Long?>(null) }
    var pendingPlaybackSpeed by remember(playerSourceKey) { mutableStateOf<Float?>(null) }
    var initializedVideoDecoderName by remember(playerSourceKey) { mutableStateOf<String?>(null) }
    var initializedAudioDecoderName by remember(playerSourceKey) { mutableStateOf<String?>(null) }
    var playerChapters by remember(playerSourceKey) { mutableStateOf<List<PlayerChapter>>(emptyList()) }
    var chaptersProbeDone by remember(playerSourceKey) { mutableStateOf(false) }
    var playbackResumeGeneration by remember(playerSourceKey) { mutableStateOf(0) }
    val stallSession = remember(playerSourceKey) { PlaybackReopenSession(initialPositionMs) }
    val effectiveDecoderPriority = decoderPriorityOverride ?: playerSettings.decoderPriority
    val volumeBoostAudioProcessor = remember(playerSourceKey) {
        PlayerOutputAudioProcessor(
            stereoDownmixEnabled = shouldStereoDownmixPcm(
                audioPassthroughEnabled = playerSettings.androidAudioPassthroughEnabled,
                appDownmixEnabled = playerSettings.effectiveDownmixEnabled,
                outputChannels = playerSettings.audioOutputChannels,
            ),
        ).apply {
            nightMode = playerSettings.androidNightMode
        }
    }
    LaunchedEffect(volumeBoostAudioProcessor) {
        PlayerSettingsRepository.uiState
            .map { it.androidNightMode }
            .distinctUntilChanged()
            .collect { volumeBoostAudioProcessor.nightMode = it }
    }

    var resolvedMediaItem by remember(playerSourceKey, externalSubtitles) {
        mutableStateOf(
            playbackMediaItemFromUrl(
                url = sourceUrl,
                responseHeaders = sanitizedSourceResponseHeaders,
                streamType = normalizedStreamType,
            ).buildUpon()
                .setMediaId(sourceUrl)
                .apply {
                    val subtitleConfigs = startupSubtitleConfigurations(externalSubtitles)
                    if (subtitleConfigs.isNotEmpty()) {
                        setSubtitleConfigurations(subtitleConfigs)
                    }
                }
                .build(),
        )
    }

    var probeAttempted by remember(playerSourceKey) { mutableStateOf(false) }

    val isLocalFileSource = remember(resolvedMediaItem) {
        resolvedMediaItem.isLocalFileSource()
    }

    val extractorsFactory = remember(sourceUrl, liveStream) {
        DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS or liveTsExtractorFlags(liveStream),
            )
            .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE)
            .let { factory -> // AutoSync hook: no observation while disabled.
                AutoSyncPreferencesRepository.ensureLoaded()
                if (AutoSyncPreferencesRepository.preferredSubtitleAutoSyncOnStart.value) {
                    AutoSyncExtractorsFactory(factory, sourceUrl)
                } else factory
            }
            .let { factory -> aiostreamsAss?.extractors(factory) ?: factory }
    }
    val networkBytesRead = remember(playerSourceKey) { AtomicLong(0L) }
    val networkSpeedSampler = remember(playerSourceKey) { ByteRateSampler() }
    val externalSubtitlesRef = remember(playerSourceKey) { AtomicReference(externalSubtitles) }
    SideEffect {
        externalSubtitlesRef.set(externalSubtitles)
    }
    val dataSourceFactory = remember(
        context,
        playerSourceKey,
        liveStream,
        networkBytesRead,
        diskCacheOwner,
        subtitleRouteAuthority,
    ) {
        val loopbackSource = isLoopbackPlaybackSource(sourceUrl)
        PlatformPlaybackDataSourceFactory.create(
            context = context,
            defaultRequestHeaders = sanitizedSourceHeaders,
            defaultResponseHeaders = sanitizedSourceResponseHeaders,
            useYoutubeChunkedPlayback = useYoutubeChunkedPlayback,
            useLongReadTimeout = loopbackSource,
            externalSubtitlesProvider = { externalSubtitlesRef.get() },
            subtitleRouteAuthority = subtitleRouteAuthority,
        ).let { factory ->
            // Reuse the resolved item from this composition. MIME resolution can inspect local
            // provider content synchronously; constructing another item here repeats that work.
            val hls = resolvedMediaItem.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8
            if (hls) {
                val inspectionFactory =
                    PlatformPlaybackDataSourceFactory.createHlsSegmentInspectionDataSourceFactory(
                        defaultRequestHeaders = sanitizedSourceHeaders,
                        useLongReadTimeout = loopbackSource,
                        useYoutubeChunkedPlayback = useYoutubeChunkedPlayback,
                    )
                HlsParameterSetInitDataSource.Factory(
                    upstreamFactory = factory,
                    segmentInspectionFactory = inspectionFactory ?: factory,
                )
            } else {
                factory
            }
        }.withPlaybackBuffering(
            context = context,
            settings = playerSettings,
            diskCacheOwner = diskCacheOwner,
            sourceRequestHeaders = sanitizedSourceHeaders,
            sourceResponseHeaders = sanitizedSourceResponseHeaders,
            // A live channel never ends and never repeats: the VOD disk cache would replay an old
            // session's bytes and then ask the server for a byte range, and read-ahead only adds delay.
            bufferedUrls = if (liveStream || useYoutubeChunkedPlayback || isLoopbackPlaybackSource(sourceUrl)) {
                emptySet()
            } else {
                playbackBufferedUrls(
                    videoUrl = sourceUrl,
                    audioUrl = sourceAudioUrl,
                    videoResponseHeaders = sanitizedSourceResponseHeaders,
                    videoStreamType = normalizedStreamType,
                )
            },
        ).countingNetworkBytes(networkBytesRead)
    }
    val bluraySession = remember(playerSourceKey, discPlaybackEnabled) {
        val adaptive = normalizedStreamType in setOf("hls", "m3u8", "dash", "mpd", "smoothstreaming", "ss")
        if (!discPlaybackEnabled || !sourceAudioUrl.isNullOrBlank() || useYoutubeChunkedPlayback || adaptive) {
            null
        } else {
            BlurayPlaybackSession(
                sourceUrl = sourceUrl,
                metadataFactory = PlatformPlaybackDataSourceFactory.create(
                    context = context,
                    defaultRequestHeaders = sanitizedSourceHeaders,
                    defaultResponseHeaders = sanitizedSourceResponseHeaders,
                    useYoutubeChunkedPlayback = false,
                    useLongReadTimeout = isLoopbackPlaybackSource(sourceUrl),
                ),
            )
        }
    }
    var discSnapshotVersion by remember(playerSourceKey) { mutableStateOf(0) }

    LaunchedEffect(playerSourceKey) {
        InAppLogger.info(
            "ExoPlayer/Android",
            "prepare source url=${InAppLogger.redactUrl(sourceUrl)} audio=${!sourceAudioUrl.isNullOrBlank()} " +
                "subtitles=${externalSubtitles.size} requestHeaders=${InAppLogger.headerKeys(sanitizedSourceHeaders)} " +
                "responseHeaderOverrides=${InAppLogger.headerKeys(sanitizedSourceResponseHeaders)} " +
                "streamType=${normalizedStreamType ?: "unknown"} youtubeChunked=$useYoutubeChunkedPlayback",
        )
    }

    fun ExoPlayer.setPlaybackMediaItem(videoMediaItem: MediaItem, startPositionMs: Long? = null) {
        // An explicit zero is equivalent to Media3's default start, but routes through a
        // position reset before the first decoded frame. Avoid that unnecessary reset.
        val explicitStartPositionMs = startPositionMs?.takeIf { shouldUseExplicitStartPosition(it) }
        val discSource = bluraySession?.mediaSource(dataSourceFactory, videoMediaItem)
        if (discSource != null) {
            val delayedSource = AudioDelayMediaSource(discSource, audioDelayUs::get)
            if (explicitStartPositionMs != null) {
                setMediaSource(delayedSource, explicitStartPositionMs)
            } else {
                setMediaSource(delayedSource)
            }
        } else if (!sourceAudioUrl.isNullOrBlank()) {
            // AIOStreams ASS scripts keep their own parser; otherwise reuse the libass factory so
            // addon ASS subtitles render the same way as sources the player builds itself.
            val mediaSourceFactory = aiostreamsAss?.let { ass ->
                DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                    .apply {
                        setSubtitleParserFactory(ass.scripts())
                        setLoadErrorHandlingPolicy(VodLoadErrorPolicy)
                    }
            } ?: getAssMediaSourceFactoryCompat()
                ?: DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                    .setLoadErrorHandlingPolicy(VodLoadErrorPolicy)
            val videoSource = mediaSourceFactory.createMediaSource(videoMediaItem)
            val audioSource = mediaSourceFactory.createMediaSource(playbackMediaItemFromUrl(sourceAudioUrl))
            val mergedSource = AudioDelayMediaSource(MergingMediaSource(videoSource, audioSource), audioDelayUs::get)
            if (explicitStartPositionMs != null) {
                setMediaSource(mergedSource, explicitStartPositionMs)
            } else {
                setMediaSource(mergedSource)
            }
        } else if (liveStream) {
            setMediaSource(
                AudioDelayMediaSource(
                    createLiveMediaSource(dataSourceFactory, extractorsFactory, videoMediaItem),
                    audioDelayUs::get,
                ),
            )
        } else if (explicitStartPositionMs != null) {
            setMediaItem(videoMediaItem, explicitStartPositionMs)
        } else {
            setMediaItem(videoMediaItem)
        }
        // A marked config may survive a concrete player rebuild for this source,
        // but once the actual MediaItem removes/replaces it, retire its route.
        subtitleRouteAuthority.retainOnly(videoMediaItem.localConfiguration?.subtitleConfigurations.orEmpty().map { it.uri })
    }

    // Identity belongs to this concrete ExoPlayer build, not just its URL.
    // Rebuilt players may briefly overlap while the old renderer is releasing.
    val audioSyncSessionKey = remember(
        sourceUrl,
        drmSessionManagerProvider,
        sourceAudioUrl,
        sanitizedSourceHeaders,
        sanitizedSourceResponseHeaders,
        normalizedStreamType,
        useYoutubeChunkedPlayback,
        effectiveDecoderPriority,
        audioDecoderPriorityOverride,
        initialPositionRequestKey,
        videoEffectsNeeded,
        animeRebuildGeneration,
        decoderExclusionGeneration,
        liveStream,
        // A replaced source authority owns a different DataSource.Factory.
        // Never keep a concrete player bound to its retired predecessor.
        subtitleRouteAuthority,
    ) { Any() }

    // Each concrete player gets a fresh meter-maturity window; the session key changes on rebuild.
    val bandwidthSampleMaturity = remember(audioSyncSessionKey) { BandwidthSampleMaturity() }
    val currentAudioSyncSessionKey by rememberUpdatedState(audioSyncSessionKey)

    // Audio recovery must use the exact renderer configuration built for this
    // session, even when the device routes sound elsewhere before an error.
    val audioRendererSelection = remember(audioSyncSessionKey) {
        selectAudioRendererPriority(
            bluetoothOutput = context.isMediaOutputBluetooth(),
            configuredDecoderPriority = playerSettings.decoderPriority,
            overridePriority = audioDecoderPriorityOverride,
        )
    }

    val exoPlayer = remember(
        audioSyncSessionKey,
        sourceUrl,
        sourceAudioUrl,
        sanitizedSourceHeaders,
        sanitizedSourceResponseHeaders,
        drmSessionManagerProvider,
        normalizedStreamType,
        useYoutubeChunkedPlayback,
        effectiveDecoderPriority,
        audioDecoderPriorityOverride,
        initialPositionRequestKey,
        videoEffectsNeeded,
        animeRebuildGeneration,
        decoderExclusionGeneration,
        liveStream,
    ) {
        aiostreamsAss?.reset(
            PlatformPlaybackDataSourceFactory.create(
                context = context,
                defaultRequestHeaders = sanitizedSourceHeaders,
                defaultResponseHeaders = sanitizedSourceResponseHeaders,
                useYoutubeChunkedPlayback = false,
                useLongReadTimeout = isLoopbackPlaybackSource(sourceUrl),
            ),
        )
        // Bluetooth headphones and speakers are stereo: decode audio with FFmpeg and mix surround
        // down to a clean 2.0, so dialogue keeps its level against music and effects.
        val bluetoothOutput = audioRendererSelection.bluetoothOutput
        val audioDownmix = when {
            bluetoothOutput -> FfmpegAudioDownmix(
                channels = AudioOutputChannels.CHANNELS_2_0,
                normalize = !playerSettings.maintainOriginalAudioOnDownmix,
            )
            playerSettings.effectiveDownmixEnabled -> FfmpegAudioDownmix(
                channels = playerSettings.audioOutputChannels,
                normalize = !playerSettings.maintainOriginalAudioOnDownmix,
            )
            else -> null
        }
        Log.i(TAG, "Audio downmix: ${audioDownmix?.channels?.settingValue ?: "off"} (bluetooth=$bluetoothOutput)")
        val renderersFactory = SubtitleOffsetRenderersFactory(
            context = context,
            subtitleDelayUsProvider = { latestSubtitleDelayMs.value.toLong() * 1_000L },
            audioDelayUsProvider = effectiveAudioDelayUsProvider,
            audioAmplificationDbProvider = audioAmplificationDb::get,
            audioDownmix = audioDownmix,
            forceSoftwareVideoDecoding = forceSoftwareVideoFallback,
            audioExtensionRendererMode = audioRendererSelection.activePriority,
            centerMixLevelDbProvider = centerMixLevelDb::get,
            onFfmpegAudioRenderer = ffmpegAudioRenderer::set,
            shouldNormalizeCuePositionProvider = {
                shouldNormalizeExternalVttCuePosition(
                    mimeType = latestExternalSubtitleMimeType.value,
                    placeUnpositionedTextInLetterbox =
                        currentSubtitleStyle.appearance.placeUnpositionedTextInLetterbox,
                )
            },
            shouldStripSdhProvider = { currentSubtitleStyle.stripSdh },
            volumeBoostAudioProcessor = volumeBoostAudioProcessor,
            audioPassthroughEnabled = playerSettings.androidAudioPassthroughEnabled,
            audioSyncSourceKey = audioSyncSessionKey,
            fixRtlCueText = { cue -> nativeSubtitleRtlSession.get().fixCue(cue) },
            excludedVideoMediaCodecs = excludedVideoMediaCodecs,
            excludedAudioMediaCodecs = excludedAudioMediaCodecs,
            mapDV7ToHevc = playerSettings.mapDV7ToHevc,
            presentCues = { cues ->
                val format = playerViewRef?.player?.currentTracks?.let(::selectedSubtitleFormat)
                if (sidecarControllerRef?.isSidecarActive() == true) emptyList()
                else subtitlePresenter.present(
                    cues,
                    canStyle = format?.sampleMimeType != MimeTypes.TEXT_SSA && format?.codecs != MimeTypes.TEXT_SSA,
                    allowLetterboxPlacement = shouldAllowLetterboxTextSubtitlePlacement(
                        mimeType = format?.sampleMimeType ?: latestExternalSubtitleMimeType.value,
                        placeUnpositionedTextInLetterbox =
                            currentSubtitleStyle.appearance.placeUnpositionedTextInLetterbox,
                    ),
                )
            },
            videoBoundsFractionProvider = {
                playerViewRef?.videoBoundsFraction(latestVideoAspectRatio.value, latestResizeMode.value)
            },
        )
            .setExtensionRendererMode(effectiveDecoderPriority)
            .setEnableDecoderFallback(true)

        val trackSelector = DisplayAwareDefaultTrackSelector(context).apply {
            var parameters = buildUponParameters()
                .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
            if (playerSettings.tunnelingEnabled) {
                parameters = parameters.setTunnelingEnabled(true)
            }
            val captioningManager = context.getSystemService(Context.CAPTIONING_SERVICE)
                as? android.view.accessibility.CaptioningManager
            if (captioningManager != null) {
                if (!runCatching { captioningManager.isEnabled }.getOrDefault(false)) {
                    parameters = parameters.setIgnoredTextSelectionFlags(
                        parameters.build().ignoredTextSelectionFlags or C.SELECTION_FLAG_DEFAULT
                    )
                }
                runCatching { captioningManager.locale }.getOrNull()?.let { locale ->
                    parameters = parameters.setPreferredTextLanguage(locale.isO3Language)
                }
            }
            if (playerSettings.subtitleStyle.useForcedSubtitles) {
                parameters = parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                parameters = parameters.setIgnoredTextSelectionFlags(
                    parameters.build().ignoredTextSelectionFlags or C.SELECTION_FLAG_FORCED
                )
            }
            setParameters(parameters.build().withAudioDescriptionPreference(context.isSystemAudioDescriptionRequested()))
        }

        val loadControl = playerSettings.buildPlaybackLoadControl(localFileSource = isLocalFileSource)
            .let { control -> if (liveStream) LiveStartLoadControl(control) else control }

        val animeSelection = PlayerSettingsRepository.uiState.value
            .animeShaderSelection().forContent(latestAnimeContent.value)
        val animeVideoEffects = if (playerSettings.tunnelingEnabled) {
            emptyList()
        } else {
            AnimeShaders.exoVideoEffects(
                context = context,
                selection = animeSelection,
                statusTracker = animeStatusTracker,
            )
        }

        InAppLogger.info(
            "ExoPlayer/Android",
            "Initializing ExoPlayer decoderPriority=${effectiveDecoderPriority.decoderPriorityName()} " +
                "decoderFallback=true tunneling=${playerSettings.tunnelingEnabled} libass=$useLibass " +
                "libassRenderMode=$libassRenderMode mapDV7ToHevc=${playerSettings.mapDV7ToHevc} " +
                "animeUpscale=${animeSelection.upscaleEnabled} " +
                "animeLineSharpen=${animeSelection.sharpenMode != null} " +
                "animeEffects=${animeVideoEffects.isNotEmpty()}",
        )

        // Seed adaptive playback from recent, confidence-gated measurements for this exact
        // network type. TIME_UNSET preserves Media3's built-in defaults when history is missing,
        // stale, or too weak.
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateSupplier { networkType ->
                bandwidthSampleMaturity.onInitialBitrateEstimateRequested(networkType)
                PlaybackBandwidthHistory.initialBitrateEstimate(
                    networkType = networkType,
                    nowMs = SystemClock.elapsedRealtime(),
                ) ?: C.TIME_UNSET
            }
            .build()

        // Audio focus is handled by PlayerAudioFocus, so a denied request (e.g. during a call)
        // doesn't stop playback.
        val playerBuilder = ExoPlayer.Builder(context)
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(playbackAudioAttributes, false)
            .setHandleAudioBecomingNoisy(true)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)

        val player = if (useLibass) {
            // Set render scale before building the player
            val scaleValue = when (playerSettings.libassRenderScale) {
                "THREE_QUARTER" -> 0.75f
                "HALF" -> 0.5f
                "THIRD" -> 0.33f
                "QUARTER" -> 0.25f
                else -> 1.0f
            }
            com.nuvio.tv.libass.media.AssHandler.setRenderScale(scaleValue)
            playerBuilder.buildWithAssSupportCompat(
                context = context,
                dataSourceFactory = dataSourceFactory,
                extractorsFactory = extractorsFactory,
                renderersFactory = renderersFactory,
                audioDelayUsProvider = audioDelayUs::get,
                drmSessionManagerProvider = drmSessionManagerProvider,
            ).also { builtPlayer ->
                builtPlayer.getAssHandlerCompat()?.applyAssFontScaleCompat(
                    playerSettings.subtitleStyle.assScale.toFloat(),
                )
                // Apply video effects only when ASS track was detected as selected.
                // On first init videoEffectsNeeded is false. When onTracksChanged
                // detects a selected ASS track, it flips to true which triggers a
                // player rebuild via the remember key.
                var assVideoEffects = emptyList<Effect>()
                if (videoEffectsNeeded) {
                    val effectiveMode = when {
                        playerSettings.tunnelingEnabled -> "OVERLAY"
                        animeVideoEffects.isNotEmpty() -> "VIDEO_EFFECT"
                        else -> playerSettings.libassRenderMode
                    }
                    if (effectiveMode != "OVERLAY") {
                        builtPlayer.getAssHandlerCompat()?.let { handler ->
                            assVideoEffects = listOf(com.nuvio.tv.libass.media.effect.AssVideoEffectAsync(handler))
                        }
                    }
                }
                val videoEffects = animeVideoEffects + assVideoEffects
                if (videoEffects.isNotEmpty()) {
                    builtPlayer.setVideoEffects(videoEffects)
                }
                exoVideoEffects.update(
                    pipelineConfigured = videoEffects.isNotEmpty(),
                    animeBuilt = animeVideoEffects.isNotEmpty(),
                    selection = animeSelection,
                )
            }
        } else {
            val mediaSourceFactory = DefaultMediaSourceFactory(
                dataSourceFactory,
                extractorsFactory,
            ).apply {
                drmSessionManagerProvider?.let(::setDrmSessionManagerProvider)
                setLoadErrorHandlingPolicy(VodLoadErrorPolicy)
            }
            aiostreamsAss?.let { mediaSourceFactory.setSubtitleParserFactory(it.scripts()) }

            playerBuilder
                .setRenderersFactory(renderersFactory)
                .setMediaSourceFactory(AudioDelayMediaSourceFactory(mediaSourceFactory, audioDelayUs::get))
                .build()
                .also { builtPlayer ->
                    if (animeVideoEffects.isNotEmpty()) {
                        builtPlayer.setVideoEffects(animeVideoEffects)
                    }
                    exoVideoEffects.update(
                        pipelineConfigured = animeVideoEffects.isNotEmpty(),
                        animeBuilt = animeVideoEffects.isNotEmpty(),
                        selection = animeSelection,
                    )
                }
        }

        player.applySystemVideoFrameRatePreference(context)
        player.applySubtitleTrackPreferences(
            preferredLanguage = playerSettings.preferredSubtitleLanguage,
            useForcedSubtitles = playerSettings.subtitleStyle.useForcedSubtitles,
            autoSelectionApplied = false,
            hasActiveSubtitle = false,
            useCustomSubtitles = false,
        )
        player
    }
    val exoPlayerReleased = remember(exoPlayer) { AtomicBoolean(false) }
    // VideoFrameMetadataListener executes on ExoPlayer:Playback. Publish Player state from
    // the application thread so the frame callback never calls Player getters itself.
    val framePlaybackContextStore = remember(exoPlayer) { VideoFramePlaybackContextStore() }
    var isExoPlayerPlaying by remember(exoPlayer) { mutableStateOf(exoPlayer.isPlaying) }

    val audioFocus = remember(context, exoPlayer) {
        PlayerAudioFocus(
            context = context,
            playWhenReady = { exoPlayer.playWhenReady },
            pause = exoPlayer::pause,
            resume = exoPlayer::play,
        )
    }

    val nowPlayingController = remember(context, exoPlayer) {
        AndroidPlayerNowPlayingController(
            context = context,
            controls = AndroidPlayerNowPlayingController.PlaybackControls(
                play = {
                    if (!exoPlayerReleased.get() && currentAudioSyncSessionKey === audioSyncSessionKey) {
                        exoPlayer.playWhenReady = true
                        exoPlayer.play()
                    }
                },
                pause = { audioFocus.onUserPause(); exoPlayer.pause() },
                seekTo = { positionMs -> exoPlayer.seekTo(positionMs.coerceAtLeast(0L)) },
                seekBy = { offsetMs ->
                    exoPlayer.seekTo((exoPlayer.currentPosition + offsetMs).coerceAtLeast(0L))
                },
            ),
        )
    }

    val exoMediaInfoCache = remember(exoPlayer) { ExoMediaInfoCache() }
    val liveEdgeRejoin = remember(exoPlayer) { if (liveStream) LiveEdgeRejoin() else null }

    fun dispatchExoPlayerSnapshot() {
        val snapshot = exoPlayer.snapshot(
            initializedVideoDecoderName,
            initializedAudioDecoderName,
            playerChapters,
            exoMediaInfoCache,
            playbackDiagnostics.droppedVideoFrameCount,
            ffmpegAudioRenderer.get(),
        ).copy(animeEnhancement = animeEnhancementStatus)
            .let { base ->
                val session = bluraySession
                if (session == null || !session.hasTitles) {
                    base
                } else {
                    val extra = session.isExtraPlaying
                    base.copy(
                        isEnded = base.isEnded && !extra,
                        discTitles = session.titles(),
                        activeDiscTitleIndex = session.activeIndex,
                        discExtraPlaying = extra,
                        discFeaturePositionMs = session.featurePositionMs,
                    )
                }
            }
        framePlaybackContextStore.updatePlayerState(
            currentMediaIdentity = playbackDiagnosticMediaIdentity(exoPlayer.currentMediaItem),
            playbackPositionMs = snapshot.positionMs,
        )
        latestOnSnapshot.value(snapshot)
        nowPlayingController.syncPlayback(snapshot)
    }

    LaunchedEffect(exoPlayer, playerSourceKey) {
        if (chaptersProbeDone || useYoutubeChunkedPlayback || liveStream) return@LaunchedEffect
        collectExoChapterProbeDemand(
            PlayerSettingsRepository.uiState.map {
                needsExoChapterProbe(it.androidExoChaptersEnabled, it.skipIntroEnabled)
            },
        ) {
            if (chaptersProbeDone ||
                !isProgressivePlaybackSource(sourceUrl, sanitizedSourceResponseHeaders, normalizedStreamType)
            ) return@collectExoChapterProbeDemand
            while (
                exoPlayer.playbackState != Player.STATE_READY ||
                exoPlayer.duration == C.TIME_UNSET ||
                exoPlayer.isCurrentMediaItemLive
            ) {
                delay(500)
            }
            val chapterDataSourceFactory = PlatformPlaybackDataSourceFactory.create(
                context = context,
                defaultRequestHeaders = sanitizedSourceHeaders,
                defaultResponseHeaders = sanitizedSourceResponseHeaders,
                useYoutubeChunkedPlayback = false,
                useLongReadTimeout = isLoopbackPlaybackSource(sourceUrl),
            )
            val chapters = withTimeoutOrNull(20_000L) {
                PlayerChapterReader.read(sourceUrl, chapterDataSourceFactory)
            }.orEmpty()
            currentCoroutineContext().ensureActive()
            // A completed intrinsic chapter read belongs to this source even if the
            // settings flow changes before its next emission is collected. Visibility
            // and skip consumers remain independently gated; don't discard and repeat it.
            chaptersProbeDone = true
            if (chapters.isNotEmpty()) {
                playerChapters = chapters
                dispatchExoPlayerSnapshot()
            }
        }
    }

    DisposableEffect(nowPlayingController) {
        onDispose { nowPlayingController.release() }
    }

    DisposableEffect(audioFocus) {
        onDispose { audioFocus.abandon() }
    }

    fun beginExoPlayerPrepareAttempt(
        reason: String,
        details: String = "",
        mediaItem: MediaItem? = exoPlayer.currentMediaItem,
    ) {
        val expectedMediaIdentity = playbackDiagnosticMediaIdentity(mediaItem)
        playbackDiagnostics.beginAttempt(
            SystemClock.elapsedRealtime(),
            expectedMediaIdentity = expectedMediaIdentity,
        )
        framePlaybackContextStore.beginAttempt(
            attempt = playbackDiagnostics.attempt,
            expectedMediaIdentity = expectedMediaIdentity,
            currentMediaIdentity = playbackDiagnosticMediaIdentity(exoPlayer.currentMediaItem),
            playbackPositionMs = exoPlayer.currentPosition,
        )
        videoStartupWatchdog.beginAttempt(playbackDiagnostics.attempt)
        videoFrameOutputGapWatchdog.beginAttempt(playbackDiagnostics.attempt)
        seekStallWatchdog.beginAttempt(playbackDiagnostics.attempt)
        Log.i(
            PLAYER_DIAGNOSTIC_TAG,
            "prepare begin attempt=${playbackDiagnostics.attempt} reason=$reason ${details}".trimEnd(),
        )
    }

    LaunchedEffect(exoPlayer, resolvedMediaItem, initialPositionRequestKey, playbackResumeGeneration) {
        val mediaItem = attachedAddonSubtitleConfig?.let { config ->
            resolvedMediaItem.buildUpon().setSubtitleConfigurations(listOf(config)).build()
        } ?: resolvedMediaItem
        InAppLogger.info(
            "ExoPlayer/Android",
            "load mediaItem uri=${InAppLogger.redactUrl(mediaItem.localConfiguration?.uri?.toString() ?: sourceUrl)} " +
                "mime=${mediaItem.localConfiguration?.mimeType ?: "unknown"} startPositionMs=${fallbackStartPositionMs ?: 0L}",
        )
        val requestedStartPositionMs = reprepareStartPositionMs(
            decoderFallbackMs = fallbackStartPositionMs,
            sessionFallbackMs = stallSession.fallbackStartPositionMs,
            currentPositionMs = exoPlayer.currentMediaItem
                ?.takeIf { exoPlayer.playbackState != Player.STATE_IDLE }
                ?.let { exoPlayer.currentPosition },
            initialPositionMs = initialPositionMs,
        )
        val mediaMimeType = mediaItem.localConfiguration?.mimeType
        if (bluraySession != null && mediaMimeType != MimeTypes.APPLICATION_M3U8 &&
            mediaMimeType != MimeTypes.APPLICATION_MPD && mediaMimeType != MimeTypes.APPLICATION_SS
        ) {
            if (bluraySession.resolveBeforePlayback() != null) {
                InAppLogger.info("ExoPlayer/Android", "Blu-ray source detected url=${InAppLogger.redactUrl(sourceUrl)}")
                discSnapshotVersion += 1
            }
        }
        beginExoPlayerPrepareAttempt(
            reason = "initial",
            details = "source=${diagnosticPlaybackSource(sourceUrl)} " +
                "audioSource=${!sourceAudioUrl.isNullOrBlank()} " +
                "mime=${mediaItem.localConfiguration?.mimeType ?: "auto"} " +
                "startPositionMs=${requestedStartPositionMs ?: 0L}",
            mediaItem = mediaItem,
        )
        exoPlayer.setPlaybackMediaItem(mediaItem, requestedStartPositionMs)
        exoPlayer.prepare()
        UsenetPlayback.markStartup(sourceUrl, "prepare")
        if (!stallSession.isReopening(fallbackStartPositionMs)) {
            initialPositionRequestKey?.let { key ->
                latestOnInitialPositionHandled.value(
                    key,
                    requestedStartPositionMs != null,
                )
            }
        }
    }

    // Keep pending selections across a same-source player rebuild, but never carry them into a new source.
    val pendingSubtitleTrackIndex = remember(playerSourceKey) { mutableListOf<Int>() }
    val pendingAudioTrackSelection = remember(playerSourceKey) { mutableListOf<PendingAudioTrackSelection>() }
    val automaticAudioRestoreOverride = remember(exoPlayer) { AtomicBoolean(false) }
    var subtitleSelectionJob by remember { mutableStateOf<Job?>(null) }
    val isInPip = rememberIsInPictureInPicture()
    // SubtitleView content-frame size outside PiP, sharing coordinates with the video surface.
    var subtitleViewSizeOutsidePip by remember { mutableStateOf(IntSize.Zero) }
    val pipVideoHeightPx by rememberUpdatedState(
        if (isInPip) displayedVideoHeightPx(subtitleViewSizeOutsidePip, exoPlayer.videoSize, resizeMode) ?: 0f else null,
    )

    val admitRemoteSubtitle = {
        currentAudioSyncSessionKey === audioSyncSessionKey && subtitleRouteAuthority.isOwnerCurrent()
    }
    val sidecarController = remember(exoPlayer, coroutineScope) {
        SidecarSubtitleController(
            scope = coroutineScope,
            getPlayer = { exoPlayer },
            admitRemoteSubtitle = admitRemoteSubtitle,
            getSubtitleDelayMs = { latestSubtitleDelayMs.value },
            getAudioDelayUs = effectiveAudioDelayUsProvider,
            presentCues = { cues ->
                val mimeType = sidecarControllerRef?.subtitleMimeType
                subtitlePresenter.present(
                    cues,
                    canStyle = mimeType != MimeTypes.TEXT_SSA,
                    allowLetterboxPlacement = supportsLetterboxTextSubtitleMimeType(mimeType),
                )
            },
        ).also { sidecarControllerRef = it }
    }

    val autoSyncCoordinator = rememberAutoSyncCoordinator( // AutoSync hook
        scope = coroutineScope,
        player = exoPlayer,
        sidecar = sidecarController,
        audioSyncSessionKey = audioSyncSessionKey,
        sourceUrl = sourceUrl,
        sourceHeaders = sanitizedSourceHeaders,
        externalSubtitles = externalSubtitles,
        useLibass = useLibass || useLibmpvAss,
        preferredSubtitleLanguage = playerSettings.preferredSubtitleLanguage,
        onMimeTypeSelected = { selectedExternalSubtitleMimeType = it },
        onSubtitleDelayChanged = { subtitleDelayMs = it },
    )

    fun syncPlayerViewKeepScreenOn() {
        playerViewRef?.keepScreenOn = exoPlayer.shouldKeepPlayerScreenOn()
    }

    fun preserveAudioSelectionForReload(reason: String) {
        pendingAudioTrackSelection.clear()
        val selection = exoPlayer.captureSelectedTrack(C.TRACK_TYPE_AUDIO) ?: return
        val parameters = exoPlayer.trackSelectionParameters
        pendingAudioTrackSelection.add(
            PendingAudioTrackSelection(
                selection = selection,
                explicitSelection = !automaticAudioRestoreOverride.get() &&
                    parameters.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO },
                descriptionPreferred = parameters.audioDescriptionPreferred,
            ),
        )
        Log.d(TAG, "$reason: preserving audio track index=${selection.index} id=${selection.id}")
    }

    fun preservePlaybackSpeedForReload(reason: String) {
        pendingPlaybackSpeed = playbackSpeedToRestoreAfterRebuild(exoPlayer.playbackParameters.speed)
        pendingPlaybackSpeed?.let { speed ->
            Log.d(TAG, "$reason: preserving playback speed=$speed")
        }
    }

    LaunchedEffect(exoPlayer, animeEnhancementStatus, discSnapshotVersion) {
        dispatchExoPlayerSnapshot()
    }

    fun playDiscTitle(startPositionMs: Long, reason: String) {
        val mediaItem = attachedAddonSubtitleConfig?.let { config ->
            resolvedMediaItem.buildUpon().setSubtitleConfigurations(listOf(config)).build()
        } ?: resolvedMediaItem
        InAppLogger.info(
            "ExoPlayer/Android",
            "Blu-ray $reason title=${bluraySession?.activeIndex} startPositionMs=$startPositionMs",
        )
        beginExoPlayerPrepareAttempt(reason = "bluray:$reason", details = "startPositionMs=$startPositionMs", mediaItem = mediaItem)
        exoPlayer.setPlaybackMediaItem(mediaItem, startPositionMs)
        exoPlayer.prepare()
        // An automatic disc-title transition must not reopen a lost audio route.
        exoPlayer.playWhenReady = audioFocus.resolveExoPlaybackIntent(!latestAudioRoutePaused.value)
        discSnapshotVersion += 1
    }

    fun returnToDiscFeature(reason: String): Boolean {
        val resumeMs = bluraySession?.returnToFeature() ?: return false
        playDiscTitle(resumeMs, reason)
        return true
    }

    val liveSelection by rememberAnimeSelection()
    val effectiveAnimeSelection = liveSelection.forContent(animeContent)
    LaunchedEffect(exoPlayer, effectiveAnimeSelection) {
        val upscale = effectiveAnimeSelection.upscaleEnabled
        val sharpen = effectiveAnimeSelection.sharpenMode != null
        if (playerSettings.tunnelingEnabled) return@LaunchedEffect
        if (exoVideoEffects.matches(effectiveAnimeSelection)) return@LaunchedEffect
        if (!exoVideoEffects.pipelineConfigured && !upscale && !sharpen) {
            exoVideoEffects.update(
                pipelineConfigured = false,
                animeBuilt = false,
                selection = effectiveAnimeSelection,
            )
            return@LaunchedEffect
        }
        delay(ANIME_EFFECTS_REBUILD_DEBOUNCE_MS)
        InAppLogger.info("ExoPlayer/Android", "anime effects changed, rebuilding player upscale=$upscale lineSharpen=$sharpen mode=${effectiveAnimeSelection.sharpenMode}")
        preserveAudioSelectionForReload("animeEffectsRebuild")
        preservePlaybackSpeedForReload("animeEffectsRebuild")
        val currentTracks = exoPlayer.currentTracks
        subtitleTrackIndexForReload(
            selectedTrackIndex = currentTracks.selectedTextTrackOrdinal(),
            hasTextTracks = currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT },
            textTrackTypeDisabled = C.TRACK_TYPE_TEXT in exoPlayer.trackSelectionParameters.disabledTrackTypes,
        )?.let { selectedSubtitleIndex ->
            pendingSubtitleTrackIndex.clear()
            pendingSubtitleTrackIndex.add(selectedSubtitleIndex)
        }
        if (useLibass && (upscale || sharpen) && !videoEffectsNeeded &&
            exoPlayer.currentTracks.hasSelectedAssWithoutDolbyVision()
        ) {
            videoEffectsNeeded = true
        }
        fallbackStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        animeRebuildGeneration += 1
    }

    fun updateAlwaysFrameRateState(
        playWhenReady: Boolean = exoPlayer.playWhenReady,
        playbackState: Int = exoPlayer.playbackState,
        durationMs: Long = exoPlayer.duration,
    ) {
        val preference = context.videoFrameRateUserPreference()
        // Keep the manual CHANGE_FRAME_RATE_ALWAYS request aligned with the actual playback
        // cadence, not just the source cadence (e.g. 24 fps at 1.5x requests 36 fps).
        alwaysFrameRateController?.updateVideoFrameRate(
            currentVideoFrameRate,
            exoPlayer.playbackParameters.speed,
        )
        val alwaysRequested = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            shouldUseAlwaysSurfaceFrameRateMatching(preference)
        val manualModeActive = alwaysRequested &&
            alwaysFrameRateController?.hasRequestedFrameRate == true &&
            shouldApplyAlwaysVideoFrameRate(playWhenReady, playbackState, durationMs, liveStream)
        exoPlayer.setVideoChangeFrameRateStrategy(
            if (manualModeActive) {
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            } else {
                videoFrameRateStrategyForSystemPreference(preference)
            },
        )
        alwaysFrameRateController?.updatePlaybackState(
            playWhenReady,
            playbackState,
            durationMs,
            liveStream,
        )
    }

    val pipActivity = context.findActivity()
    DisposableEffect(exoPlayer, pipActivity, audioFocus) {
        val registration = pipActivity?.let { activity ->
            PlayerPictureInPictureManager.registerPausePlaybackCallback(activity) {
                audioFocus.onUserPause()
                exoPlayer.pause()
            }
        }
        onDispose {
            registration?.let(PlayerPictureInPictureManager::unregisterPausePlaybackCallback)
        }
    }

    DisposableEffect(exoPlayer) {
        var errorDisplayMessageJob: Job? = null
        val audioRecovery = AudioDecoderRecoveryGate()
        var errorListenerDisposed = false
        fun ownsErrorSession(): Boolean = !errorListenerDisposed && !exoPlayerReleased.get() &&
            currentAudioSyncSessionKey === audioSyncSessionKey

        fun preservePlaybackForDecoderRetry(reason: String) {
            preserveAudioSelectionForReload(reason)
            preservePlaybackSpeedForReload(reason)
            val currentTracks = exoPlayer.currentTracks
            subtitleTrackIndexForReload(
                selectedTrackIndex = currentTracks.selectedTextTrackOrdinal(),
                hasTextTracks = currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT },
                textTrackTypeDisabled = C.TRACK_TYPE_TEXT in exoPlayer.trackSelectionParameters.disabledTrackTypes,
            )?.let { selectedSubtitleIndex ->
                pendingSubtitleTrackIndex.clear()
                pendingSubtitleTrackIndex.add(selectedSubtitleIndex)
            }
            fallbackStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        }

        fun reportPlayerError(error: PlaybackException) {
            if (!ownsErrorSession()) return
            val failedRenderer = error as? ExoPlaybackException
            val failedRendererType = failedRenderer
                ?.takeIf {
                    it.type == ExoPlaybackException.TYPE_RENDERER &&
                        it.rendererIndex in 0 until exoPlayer.rendererCount
                }
                ?.let { exoPlayer.getRendererType(it.rendererIndex) }
                ?: C.TRACK_TYPE_UNKNOWN
            val failedRendererTrackType = when {
                isVideoRendererPlaybackFailure(error, failedRendererType) -> C.TRACK_TYPE_VIDEO
                isAudioRendererPlaybackFailure(error, failedRendererType) -> C.TRACK_TYPE_AUDIO
                else -> C.TRACK_TYPE_UNKNOWN
            }
            val decoderFailure = error.isDecoderFailure()
            if (audioRecovery.shouldIgnore(failedRendererTrackType, decoderFailure)) return
            if (decoderFailure &&
                failedRendererTrackType in setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO)
            ) {
                val excludedCodecs = when (failedRendererTrackType) {
                    C.TRACK_TYPE_VIDEO -> excludedVideoMediaCodecs
                    C.TRACK_TYPE_AUDIO -> excludedAudioMediaCodecs
                    else -> return
                }
                val newExclusions = newFailedMediaCodecExclusions(
                    failedMediaCodecs = failedMediaCodecIdentities(error),
                    previouslyExcluded = excludedCodecs.toSet(),
                )
                if (newExclusions.isNotEmpty()) {
                    preservePlaybackForDecoderRetry("failed codec exclusion")
                    audioRecovery.markScheduled(failedRendererTrackType)
                    if (failedRendererTrackType == C.TRACK_TYPE_AUDIO) errorDisplayMessageJob?.cancel()
                    excludedCodecs.addAll(newExclusions)
                    decoderExclusionGeneration += 1
                    val trackName = if (failedRendererTrackType == C.TRACK_TYPE_VIDEO) "video" else "audio"
                    val excludedNames = newExclusions.joinToString { it.name + "(" + it.mimeType + ")" }
                    Log.w(
                        TAG,
                        "Excluding failed " + trackName + " MediaCodec " + excludedNames +
                            "; rebuilding with fallback-safe codec filtering",
                    )
                    InAppLogger.warn(
                        "ExoPlayer/Android",
                        "Decoder failure " + error.errorCodeName + "; excluded " + trackName + " codec " + excludedNames,
                    )
                    latestOnError.value(null)
                    return
                }
            }
            val fallback = decoderPriorityFallbackForRendererFailure(
                failedRendererType = failedRendererTrackType,
                configuredVideoPriority = playerSettings.decoderPriority,
                activeVideoPriority = effectiveDecoderPriority,
                audioSelection = audioRendererSelection,
                audioFallbackAlreadyAttempted = audioDecoderPriorityOverride != null,
                isDecoderFailure = decoderFailure,
            )
            if (fallback != null) {
                val fallbackDecoderPriority = fallback.priority
                val fallbackPriorityName = fallbackDecoderPriority.decoderPriorityName()
                Log.w(
                    TAG,
                    "${if (fallback.trackType == C.TRACK_TYPE_VIDEO) "Video" else "Audio"} decoder failure " +
                        "(${error.errorCodeName}); rebuilding that renderer at priority=$fallbackPriorityName. " +
                        "cause=${diagnosticThrowableChain(error)}",
                )
                InAppLogger.warn(
                    "ExoPlayer/Android",
                    "${if (fallback.trackType == C.TRACK_TYPE_VIDEO) "Video" else "Audio"} decoder failure " +
                        "${error.errorCodeName}; retrying that renderer at priority=$fallbackPriorityName. " +
                        "cause=${error.cause?.let(::diagnosticThrowableChain) ?: diagnosticThrowableChain(error)}",
                )
                // The same session state must survive codec-specific and priority fallbacks.
                preservePlaybackForDecoderRetry("decoder fallback")
                if (fallback.trackType == C.TRACK_TYPE_VIDEO) {
                    if (fallbackDecoderPriority == DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER) {
                        forceSoftwareVideoFallback = true
                    }
                    decoderPriorityOverride = fallbackDecoderPriority
                } else {
                    audioRecovery.markScheduled(C.TRACK_TYPE_AUDIO)
                    errorDisplayMessageJob?.cancel()
                    audioDecoderPriorityOverride = fallbackDecoderPriority
                }
                latestOnError.value(null)
                return
            }
            InAppLogger.error(
                "ExoPlayer/Android",
                "Playback error code=${error.errorCodeName} " +
                    "message=${diagnosticPlayerMessage(error.localizedMessage ?: error.message)} " +
                    "cause=${error.cause?.let(::diagnosticThrowableChain) ?: "none"}",
            )
            // Player callbacks run on the playback application looper. Resource-backed
            // error text is suspend work; never block that looper while resolving it.
            errorDisplayMessageJob?.cancel()
            errorDisplayMessageJob = coroutineScope.launch {
                val message = error.toDisplayMessage()
                if (ownsErrorSession()) latestOnError.value(message)
            }
        }

        val listener = object : Player.Listener {
            // Media3 delivers onEvents after the individual callbacks in this looper turn.
            // Keep their side effects immediate, then read the combined player state once.
            private var snapshotPending = false

            override fun onEvents(player: Player, events: Player.Events) {
                if (!snapshotPending) return
                snapshotPending = false
                if (!exoPlayerReleased.get()) dispatchExoPlayerSnapshot()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    val recorded = seekStallWatchdog.recordSeek(
                        attempt = playbackDiagnostics.attempt,
                        startedAtMs = SystemClock.elapsedRealtime(),
                        fromPositionMs = oldPosition.positionMs,
                        targetPositionMs = newPosition.positionMs,
                    )
                    if (recorded) {
                        Log.i(
                            PLAYER_DIAGNOSTIC_TAG,
                            "seek begin attempt=${playbackDiagnostics.attempt} " +
                                "fromMs=${oldPosition.positionMs.coerceAtLeast(0L)} " +
                                "targetMs=${newPosition.positionMs.coerceAtLeast(0L)}",
                        )
                    }
                }
                snapshotPending = true
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                updateAlwaysFrameRateState()
                snapshotPending = true
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!ownsErrorSession()) return
                syncPlayerViewKeepScreenOn()
                InAppLogger.error(
                    "ExoPlayer/Android",
                    "onPlayerError code=${error.errorCodeName} recoverableProbe=${!probeAttempted} " +
                        "failureContext=${error.playbackFailureDiagnosticContext()} " +
                        "causeChain=${diagnosticThrowableChain(error)} " +
                        "stacktrace=${diagnosticThrowableStackTrace(error)} " +
                        "message=${diagnosticPlayerMessage(error.localizedMessage ?: error.message)}",
                )
                Log.e(
                    PLAYER_DIAGNOSTIC_TAG,
                    "error attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "code=${error.errorCodeName} sourceFailure=${error.toPlaybackSourceFailure()} " +
                        "failureContext=${error.playbackFailureDiagnosticContext()} " +
                        "cause=${error.cause?.javaClass?.simpleName ?: "none"} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)} " +
                        "bufferedAheadMs=${bufferedAheadDurationMs(exoPlayer.currentPosition, exoPlayer.bufferedPosition)} " +
                        "durationMs=${exoPlayer.duration.coerceAtLeast(0L)} " +
                        "message=${diagnosticPlayerMessage(error.message)} " +
                        "causeChain=${diagnosticThrowableChain(error)}",
                )

                // Keep the complete failure frames when Android can format them. Some broken
                // Throwable implementations can throw while materializing their stack trace;
                // diagnostic formatting must never replace the original playback error.
                try {
                    Log.e(PLAYER_DIAGNOSTIC_TAG, "playback stacktrace", error)
                } catch (diagnosticFailure: RuntimeException) {
                    Log.w(
                        PLAYER_DIAGNOSTIC_TAG,
                        "stacktrace formatting failed type=${diagnosticFailure.javaClass.simpleName} " +
                            "message=${diagnosticPlayerMessage(diagnosticFailure.message)}",
                    )
                }

                if (liveEdgeRejoin?.tryRejoin(error, exoPlayer) == true) {
                    InAppLogger.warn("ExoPlayer/Android", "Live stream fell behind its window; rejoining the live edge")
                    latestOnError.value(null)
                    return
                }

                if (bluraySession?.isExtraPlaying == true) {
                    InAppLogger.warn(
                        "ExoPlayer/Android",
                        "Blu-ray extra failed code=${error.errorCodeName}; returning to the feature",
                    )
                    if (returnToDiscFeature("extra failed")) {
                        latestOnError.value(null)
                        coroutineScope.launch {
                            Toast.makeText(
                                context,
                                getString(Res.string.player_disc_title_failed),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        return
                    }
                }

                val positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val durationMs = exoPlayer.duration.coerceAtLeast(0L)
                if (
                    stallSession.onFailure(
                        failure = error.toPlaybackSourceFailure(),
                        positionMs = positionMs,
                        durationMs = durationMs,
                    )
                ) {
                    val resumeMs = stallSession.prepareStartPositionMs()
                    Log.w(TAG, "Playback stalled at ${resumeMs}ms. Reopening at that position.")
                    Log.i(
                        PLAYER_DIAGNOSTIC_TAG,
                        "stall resume positionMs=$resumeMs durationMs=$durationMs",
                    )
                    preserveAudioSelectionForReload("stall resume")
                    playbackResumeGeneration = stallSession.resumeGeneration
                    latestOnError.value(null)
                    return
                }

                val isSourceError = error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                        error.hasUnrecognizedInputFormatCause() ||
                        // A channel link often names no format (or the wrong one): the probe reads what the server sends.
                        (liveStream && error.errorCode in LIVE_PROBE_ERROR_CODES)

                val discSession = bluraySession
                val isContainerError = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                    error.hasUnrecognizedInputFormatCause()
                if (discSession != null && discSession.canProbeAfterFailure && isContainerError && exoPlayer.duration == C.TIME_UNSET) {
                    val resumeMs = stallSession.prepareStartPositionMs(fallbackStartPositionMs) ?: positionMs
                    coroutineScope.launch {
                        val probedDisc = discSession.probeAfterFailure()
                        if (!ownsErrorSession()) return@launch
                        if (probedDisc != null) {
                            InAppLogger.warn(
                                "ExoPlayer/Android",
                                "Source error recovered by Blu-ray probe url=${InAppLogger.redactUrl(sourceUrl)}",
                            )
                            latestOnError.value(null)
                            playDiscTitle(resumeMs, "probe")
                            return@launch
                        }
                        handleSourceError(error, isSourceError)
                    }
                    return
                }

                handleSourceError(error, isSourceError)
            }

            private fun handleSourceError(error: PlaybackException, isSourceError: Boolean) {
                if (isSourceError && !stallSession.probeAttempted) {
                    stallSession.markMimeProbe()
                    val failedMime = resolvedMediaItem.localConfiguration?.mimeType
                    coroutineScope.launch {
                        val probedMime = withContext(Dispatchers.IO) {
                            probeMimeType(sourceUrl, sanitizedSourceHeaders, failedMime)
                        }
                        if (!ownsErrorSession()) return@launch
                        if (probedMime != null && probedMime != resolvedMediaItem.localConfiguration?.mimeType) {
                            Log.d(TAG, "Playback failed with source error. Probed MIME type: $probedMime. Retrying...")
                            InAppLogger.warn(
                                "ExoPlayer/Android",
                                "Source error recovered by MIME probe mime=$probedMime url=${InAppLogger.redactUrl(sourceUrl)}",
                            )
                            resolvedMediaItem = resolvedMediaItem.buildUpon()
                                .setMimeType(probedMime)
                                .build()
                            latestOnError.value(null)
                            return@launch
                        }
                        reportPlayerError(error)
                    }
                    return
                }

                reportPlayerError(error)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateAlwaysFrameRateState(playbackState = playbackState)
                val stateName = when (playbackState) {
                    Player.STATE_IDLE -> "IDLE"
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> "READY"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "UNKNOWN($playbackState)"
                }
                Log.d(TAG, "onPlaybackStateChanged: $stateName")
                InAppLogger.debug("ExoPlayer/Android", "state=$stateName playWhenReady=${exoPlayer.playWhenReady}")
                if (playbackState == Player.STATE_BUFFERING) playbackDiagnostics.markRebufferStarted()
                if (playbackState == Player.STATE_READY) {
                    playbackDiagnostics.markReady()
                    UsenetPlayback.markStartup(sourceUrl, "player_ready")
                }
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "state=$stateName attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)} " +
                        "bufferedAheadMs=${bufferedAheadDurationMs(exoPlayer.currentPosition, exoPlayer.bufferedPosition)} " +
                        "durationMs=${exoPlayer.duration.coerceAtLeast(0L)} " +
                        "playWhenReady=${exoPlayer.playWhenReady} " +
                        "terminalError=${exoPlayer.playerError?.errorCodeName ?: "none"}",
                )
                if (playbackState == Player.STATE_ENDED && bluraySession?.isExtraPlaying == true &&
                    returnToDiscFeature("extra ended")
                ) {
                    syncPlayerViewKeepScreenOn()
                    return
                }
                if (playbackState == Player.STATE_READY) {
                    fallbackStartPositionMs = null
                    stallSession.onReady()
                    latestOnError.value(null)
                    exoPlayer.logCurrentTracks("STATE_READY")
                    exoPlayer.logSelectedPlaybackDetails("STATE_READY")
                }
                syncPlayerViewKeepScreenOn()
                snapshotPending = true
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!ownsErrorSession()) return
                updateAlwaysFrameRateState(playWhenReady = playWhenReady)
                if (playWhenReady) {
                    if (audioFocus.onExoPlay(reason) ||
                        (latestAudioRoutePaused.value && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    ) latestOnAudioRoutePlaybackIntentChanged.value(true)
                    audioFocus.request()
                } else if (audioFocus.onExoPause(reason)) {
                    // Report only a terminal route loss; transient focus pause remains resumable.
                    latestOnAudioRoutePlaybackIntentChanged.value(false)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isExoPlayerPlaying = isPlaying
                InAppLogger.debug("ExoPlayer/Android", "isPlaying=$isPlaying")
                if (isPlaying) playbackDiagnostics.markPlaybackStarted()
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "isPlaying=$isPlaying attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}",
                )
                syncPlayerViewKeepScreenOn()
                snapshotPending = true
            }

            override fun onRenderedFirstFrame() {
                UsenetPlayback.onFirstFrame(sourceUrl)
                InAppLogger.info(
                    "ExoPlayer/Android",
                    "firstFrame attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}",
                )
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "firstFrame attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}",
                )
            }

            override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
                updateAlwaysFrameRateState()
                InAppLogger.debug(
                    "ExoPlayer/Android",
                    "playbackSpeed=${playbackParameters.speed} pitch=${playbackParameters.pitch}",
                )
                snapshotPending = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                InAppLogger.info("ExoPlayer/Android", "videoSize=${videoSize.toLogSummary()}")
                // Clear stale geometry and frame-rate requests when a source reports
                // UNKNOWN/invalid dimensions (for example, switching to audio-only media).
                // Keep the same pixel-aspect calculation used by PiP and subtitle geometry.
                videoAspectRatio = videoAspectRatioFromSize(videoSize) ?: 0f
                if (videoAspectRatio == 0f) {
                    currentVideoFrameRate = Float.NaN
                    updateAlwaysFrameRateState()
                }
                if (exoVideoEffects.pipelineConfigured) {
                    val sourceFormat = exoPlayer.videoFormat
                    if (sourceFormat != null && sourceFormat.width > 0 && sourceFormat.height > 0) {
                        exoPlayer.getAssHandlerCompat()?.setVideoSize(sourceFormat.width, sourceFormat.height)
                    }
                }
                snapshotPending = true
                playerViewRef?.post {
                    playerViewRef?.syncLibassOverlayGeometry()
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (!tracks.isEmpty) UsenetPlayback.markStartup(sourceUrl, "tracks_known")
                Log.d(TAG, "onTracksChanged: ${tracks.groups.size} groups total")
                InAppLogger.info("ExoPlayer/Android", "tracksChanged groups=${tracks.groups.size}")
                val selectedTextFormat = selectedSubtitleFormat(tracks)
                val nextSubtitleTrackIdentity = selectedTextFormat?.let { format ->
                    listOf(
                        format.id.orEmpty(),
                        format.language.orEmpty(),
                        format.sampleMimeType.orEmpty(),
                        format.codecs.orEmpty(),
                    ).joinToString(separator = "\u0000")
                }
                if (nativeSubtitleRtlTrackIdentity.getAndSet(nextSubtitleTrackIdentity) != nextSubtitleTrackIdentity) {
                    nativeSubtitleRtlSession.set(PlayerSubtitleRtlFix.newSession())
                }
                selectedAudioTrack.set(
                    tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected },
                )
                exoPlayer.logCurrentTracks("onTracksChanged")
                exoPlayer.logSelectedPlaybackDetails("onTracksChanged")
                pendingAudioTrackSelection.firstOrNull()?.let { pending ->
                    if (tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }) {
                        pendingAudioTrackSelection.clear()
                        if (shouldRestoreAudioTrackAfterDescriptionPreferenceChange(
                                explicitSelection = pending.explicitSelection,
                                capturedDescriptionPreference = pending.descriptionPreferred,
                                currentDescriptionPreference = exoPlayer.trackSelectionParameters.audioDescriptionPreferred,
                            )
                        ) {
                            val restored = exoPlayer.restoreTrackSelection(pending.selection)
                            if (restored) automaticAudioRestoreOverride.set(!pending.explicitSelection)
                            Log.d(TAG, "onTracksChanged: restored pending audio selection=$restored")
                        }
                    }
                }
                val pendingSubtitleIndex = pendingSubtitleTrackIndex.firstOrNull()
                val hasTextTracks = tracks.groups.any { it.type == C.TRACK_TYPE_TEXT }
                if (pendingSubtitleIndex != null && shouldApplyPendingSubtitleTrackSelection(
                    pendingSubtitleIndex,
                    hasTrackGroups = tracks.groups.isNotEmpty(),
                    hasTextTracks = hasTextTracks,
                )) {
                    val idx = pendingSubtitleTrackIndex.removeAt(0)
                    Log.d(TAG, "onTracksChanged: applying pending subtitle selection index=$idx")
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, idx < 0)
                        .build()
                    if (idx >= 0) {
                        exoPlayer.selectTrackByIndex(C.TRACK_TYPE_TEXT, idx)
                    }
                }
                // Trigger player rebuild with video effects when ASS track becomes selected
                // and render mode is VIDEO_EFFECT.
                if (!videoEffectsNeeded && useLibass && exoVideoEffects.libassRenderMode(libassRenderMode) != "OVERLAY") {
                    val hasSelectedAss = tracks.groups.any { group ->
                        group.isSelected && group.type == C.TRACK_TYPE_TEXT &&
                            (0 until group.length).any { i ->
                                group.isTrackSelected(i) && group.getTrackFormat(i).isAssSubtitleFormat()
                            }
                    }
                    val hasDvVideo = tracks.groups.any { group ->
                        group.isSelected && group.type == C.TRACK_TYPE_VIDEO &&
                            (0 until group.length).any { i ->
                                group.getTrackFormat(i).sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
                            }
                    }
                    if (hasSelectedAss && !hasDvVideo) {
                        Log.d(TAG, "onTracksChanged: ASS track selected, triggering video effect rebuild")
                        // Save current subtitle selection to restore after rebuild.
                        // Find the selected text track index in the current tracks.
                        var selectedSubIdx = -1
                        var textIdx = 0
                        for (group in tracks.groups) {
                            if (group.type != C.TRACK_TYPE_TEXT) continue
                            for (i in 0 until group.length) {
                                if (group.isTrackSelected(i)) {
                                    selectedSubIdx = textIdx
                                }
                                textIdx++
                            }
                        }
                        if (selectedSubIdx >= 0) {
                            pendingSubtitleTrackIndex.clear()
                            pendingSubtitleTrackIndex.add(selectedSubIdx)
                        }
                        preserveAudioSelectionForReload("assVideoEffectRebuild")
                        preservePlaybackSpeedForReload("assVideoEffectRebuild")
                        fallbackStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                        videoEffectsNeeded = true
                    }
                }
                snapshotPending = true
            }
        }

        val analyticsListener = object : AnalyticsListener {
            private var lastBandwidthLogUptimeMs = 0L


            private fun loadKind(dataType: Int): String = when (dataType) {
                C.DATA_TYPE_MANIFEST -> "manifest"
                C.DATA_TYPE_MEDIA -> "media"
                C.DATA_TYPE_MEDIA_INITIALIZATION -> "media_init"
                C.DATA_TYPE_DRM -> "drm"
                C.DATA_TYPE_TIME_SYNCHRONIZATION -> "time_sync"
                else -> "other"
            }

            private fun trackKind(trackType: Int): String = when (trackType) {
                C.TRACK_TYPE_VIDEO -> "video"
                C.TRACK_TYPE_AUDIO -> "audio"
                C.TRACK_TYPE_TEXT -> "text"
                C.TRACK_TYPE_METADATA -> "metadata"
                else -> "other($trackType)"
            }

            override fun onLoadStarted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                retryCount: Int,
            ) {
                if (
                    retryCount != 0 ||
                    !playbackDiagnostics.isLoadForCurrentAttempt(
                        loadEventInfo.elapsedRealtimeMs,
                        loadEventInfo.loadDurationMs,
                        playbackDiagnosticEventMediaIdentity(eventTime),
                    )
                ) return
                val elapsedMs = eventTime.realtimeMs - playbackDiagnostics.prepareStartedAtMs
                if (elapsedMs < 0L) return
                val isFirstLoad = playbackDiagnostics.claimFirstLoad(
                    mediaLoadData.dataType,
                    mediaLoadData.trackType,
                    loadEventInfo.loadTaskId,
                )
                val isRebufferLoad = playbackDiagnostics.claimRebufferLoad(
                    mediaLoadData.dataType,
                    mediaLoadData.trackType,
                    loadEventInfo.loadTaskId,
                )
                if (!isFirstLoad && !isRebufferLoad) return
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "loadStart kind=${loadKind(mediaLoadData.dataType)} phase=${if (isRebufferLoad) "rebuffer" else "initial"} " +
                        "attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=$elapsedMs " +
                        "track=${trackKind(mediaLoadData.trackType)} " +
                        "url=${InAppLogger.redactUrl(loadEventInfo.uri.toString())}",
                )
            }

            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
            ) {
                if (
                    !playbackDiagnostics.isLoadForCurrentAttempt(
                        loadEventInfo.elapsedRealtimeMs,
                        loadEventInfo.loadDurationMs,
                        playbackDiagnosticEventMediaIdentity(eventTime),
                    )
                ) return
                val elapsedMs = eventTime.realtimeMs - playbackDiagnostics.prepareStartedAtMs
                if (elapsedMs < 0L) return
                val isFirstCompletion = playbackDiagnostics.claimFirstCompletion(
                    mediaLoadData.dataType,
                    mediaLoadData.trackType,
                    loadEventInfo.loadTaskId,
                )
                val isRebufferCompletion = playbackDiagnostics.claimRebufferLoadCompletion(
                    mediaLoadData.dataType,
                    mediaLoadData.trackType,
                    loadEventInfo.loadTaskId,
                )
                if (!isFirstCompletion && !isRebufferCompletion) return
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "loadComplete kind=${loadKind(mediaLoadData.dataType)} phase=${if (isRebufferCompletion) "rebuffer" else "initial"} " +
                        "attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=$elapsedMs " +
                        "durationMs=${loadEventInfo.loadDurationMs} " +
                        "bytes=${loadEventInfo.bytesLoaded} " +
                        "track=${trackKind(mediaLoadData.trackType)}",
                )
            }

            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long,
            ) {
                // Unlike Player.Listener, AnalyticsListener carries the event's media identity.
                // Use it to reject a delayed first-frame event from a previous playlist item.
                val eventMediaIdentity = playbackDiagnosticEventMediaIdentity(eventTime)
                if (playbackDiagnostics.isCurrentMediaIdentity(eventMediaIdentity)) {
                    videoStartupWatchdog.markFirstFrame(playbackDiagnostics.attempt)
                }
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                if (droppedFrames <= 0) return
                val sourceSessionTotal = playbackDiagnostics.recordDroppedVideoFrames(droppedFrames)
                Log.w(
                    PLAYER_DIAGNOSTIC_TAG,
                    "videoFramesDropped count=$droppedFrames sourceSessionTotal=$sourceSessionTotal " +
                        "intervalMs=$elapsedMs positionMs=${eventTime.eventPlaybackPositionMs} " +
                        "decoder=${initializedVideoDecoderName ?: "unknown"}",
                )
                dispatchExoPlayerSnapshot()
            }

            override fun onVideoFrameProcessingOffset(
                eventTime: AnalyticsListener.EventTime,
                totalProcessingOffsetUs: Long,
                frameCount: Int,
            ) {
                val averageOffsetUs = averageVideoFrameProcessingOffsetUs(totalProcessingOffsetUs, frameCount)
                    ?: return
                Log.d(
                    PLAYER_DIAGNOSTIC_TAG,
                    "videoFrameProcessing frames=$frameCount totalOffsetUs=$totalProcessingOffsetUs " +
                        "averageOffsetUs=$averageOffsetUs positionMs=${eventTime.eventPlaybackPositionMs}",
                )
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) {
                // Media3 uses NO_VALUE for unknown rates. Never carry a previous
                // video's frame-rate request across a stream/format transition.
                currentVideoFrameRate = normalizedVideoFrameRate(format.frameRate) ?: Float.NaN
                updateAlwaysFrameRateState()

                // Record signalled HDR/Dolby Vision input metadata at format boundaries only.
                // This proves what Media3 selected, not what the display ultimately rendered.
                val colorInfo = format.colorInfo
                val isDolbyVision = format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
                val isHdrTransfer = colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 ||
                    colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG
                if (isDolbyVision || isHdrTransfer) {
                    val transfer = when (colorInfo?.colorTransfer) {
                        C.COLOR_TRANSFER_ST2084 -> "PQ"
                        C.COLOR_TRANSFER_HLG -> "HLG"
                        C.COLOR_TRANSFER_SDR -> "SDR"
                        Format.NO_VALUE, null -> "unknown"
                        else -> "other"
                    }
                    Log.i(
                        PLAYER_DIAGNOSTIC_TAG,
                        "videoFormatHdr attempt=${playbackDiagnostics.attempt} " +
                            "mime=${format.sampleMimeType ?: "unknown"} codecs=${format.codecs ?: "unknown"} " +
                            "size=${format.width}x${format.height} frameRate=${format.frameRate} " +
                            "colorSpace=${colorInfo?.colorSpace ?: Format.NO_VALUE} " +
                            "colorRange=${colorInfo?.colorRange ?: Format.NO_VALUE} " +
                            "transfer=$transfer lumaBitDepth=${colorInfo?.lumaBitdepth ?: Format.NO_VALUE} " +
                            "chromaBitDepth=${colorInfo?.chromaBitdepth ?: Format.NO_VALUE} " +
                            "staticHdrMetadata=${colorInfo?.hdrStaticInfo != null} " +
                            "decoder=${initializedVideoDecoderName ?: "not_initialized"}",
                    )
                }
            }

            // Codec-error callbacks are diagnostic only: Media3 may recover internally, so
            // they must never trigger an application-level retry or user-visible failure.
            override fun onVideoCodecError(
                eventTime: AnalyticsListener.EventTime,
                videoCodecError: Exception,
            ) {
                InAppLogger.warn(
                    "ExoPlayer/Android",
                    "videoCodecError decoder=${initializedVideoDecoderName ?: "unknown"} " +
                        "format=${exoPlayer.videoFormat?.toTrackLogSummary(C.TRACK_TYPE_VIDEO) ?: "unknown"} " +
                        "positionMs=${eventTime.eventPlaybackPositionMs} " +
                        "attempt=${playbackDiagnostics.attempt} error=${diagnosticThrowableChain(videoCodecError)}",
                )
            }

            override fun onAudioCodecError(
                eventTime: AnalyticsListener.EventTime,
                audioCodecError: Exception,
            ) {
                InAppLogger.warn(
                    "ExoPlayer/Android",
                    "audioCodecError decoder=${initializedAudioDecoderName ?: "unknown"} " +
                        "format=${exoPlayer.audioFormat?.toTrackLogSummary(C.TRACK_TYPE_AUDIO) ?: "unknown"} " +
                        "positionMs=${eventTime.eventPlaybackPositionMs} " +
                        "attempt=${playbackDiagnostics.attempt} error=${diagnosticThrowableChain(audioCodecError)}",
                )
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                UsenetPlayback.markStartup(sourceUrl, "decoder_ready")
                UsenetPlayback.markStartupValue(sourceUrl, "decoder_init_duration", initializationDurationMs)
                initializedVideoDecoderName = decoderName
                InAppLogger.info(
                    "ExoPlayer/Android",
                    "videoDecoder=$decoderName acceleration=${decoderName.decoderAccelerationHint()} initMs=$initializationDurationMs",
                )
                dispatchExoPlayerSnapshot()
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                UsenetPlayback.markStartup(sourceUrl, "decoder_ready")
                UsenetPlayback.markStartupValue(sourceUrl, "decoder_init_duration", initializationDurationMs)
                initializedAudioDecoderName = decoderName
                InAppLogger.info(
                    "ExoPlayer/Android",
                    "audioDecoder=$decoderName acceleration=${decoderName.decoderAccelerationHint()} initMs=$initializationDurationMs",
                )
                dispatchExoPlayerSnapshot()
            }
            override fun onAudioDisabled(
                eventTime: AnalyticsListener.EventTime,
                decoderCounters: DecoderCounters,
            ) {
                initializedAudioDecoderName = null
                dispatchExoPlayerSnapshot()
            }

            override fun onLoadError(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: IOException,
                wasCanceled: Boolean,
            ) {
                InAppLogger.warn(
                    "Network/Playback",
                    "loadError url=${InAppLogger.redactUrl(loadEventInfo.uri.toString())} " +
                        "type=${mediaLoadData.dataType} trackType=${mediaLoadData.trackType} canceled=$wasCanceled " +
                        "error=${diagnosticThrowableChain(error)}",
                )
            }

            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                // DefaultBandwidthMeter excludes transfers that are not backed by full-speed
                // network I/O. Retain only the network type and estimate, never source URLs.
                val networkType = NetworkTypeObserver.getInstance(context.applicationContext).networkType
                if (
                    bandwidthSampleMaturity.observe(
                        observedNetworkType = networkType,
                        bytesLoaded = totalBytesLoaded,
                        loadTimeMs = totalLoadTimeMs,
                    )
                ) {
                    PlaybackBandwidthHistory.record(
                        networkType = networkType,
                        bitrateEstimateBps = bitrateEstimate,
                        bytesLoaded = totalBytesLoaded,
                        loadTimeMs = totalLoadTimeMs,
                        nowMs = SystemClock.elapsedRealtime(),
                    )
                }
                val now = SystemClock.uptimeMillis()
                if (now - lastBandwidthLogUptimeMs < 5_000L) return
                lastBandwidthLogUptimeMs = now
                InAppLogger.debug(
                    "Network/Playback",
                    "bandwidth bitrate=${bitrateEstimate.formatBitrate()} " +
                        "totalBytes=${totalBytesLoaded.formatBytes()} loadTimeMs=$totalLoadTimeMs",
                )
            }
        }

        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            errorListenerDisposed = true
            exoPlayer.removeListener(listener)
            exoPlayer.removeAnalyticsListener(analyticsListener)
            alwaysFrameRateController?.release()
            alwaysFrameRateController = null
            playerViewRef?.keepScreenOn = false
            playerViewRef?.let { view ->
                if (view.player === exoPlayer) view.player = null
            }
            subtitleSelectionJob?.cancel()
            errorDisplayMessageJob?.cancel()
            sidecarController.stopSidecarAddonSubtitle(clearView = true)
        }
    }

    LaunchedEffect(exoPlayer, videoStartupWatchdog, videoFrameOutputGapWatchdog, seekStallWatchdog) {
        while (isActive) {
            val attempt = playbackDiagnostics.attempt
            val positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val tracks = exoPlayer.currentTracks
            val hasSelectedVideoTrack = tracks.groups.any { group ->
                group.type == C.TRACK_TYPE_VIDEO && group.isSelected &&
                    (0 until group.length).any(group::isTrackSelected)
            }
            if (videoStartupWatchdog.shouldReportNoFirstFrame(
                    attempt = attempt,
                    nowMs = SystemClock.elapsedRealtime(),
                    isPlaying = exoPlayer.isPlaying,
                    playbackState = exoPlayer.playbackState,
                    hasSelectedVideoTrack = hasSelectedVideoTrack,
                    timeoutMs = NO_FIRST_VIDEO_FRAME_DIAGNOSTIC_TIMEOUT_MS,
                )
            ) {
                val bufferedAheadMs = bufferedAheadDurationMs(positionMs, exoPlayer.bufferedPosition)
                Log.w(
                    PLAYER_DIAGNOSTIC_TAG,
                    "no_first_video_frame attempt=$attempt " +
                        "positionMs=$positionMs bufferedAheadMs=$bufferedAheadMs " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)}",
                )
                InAppLogger.warn(
                    "ExoPlayer/Android",
                    "Selected video track is playing but no first frame has rendered; " +
                        "positionMs=$positionMs bufferedAheadMs=$bufferedAheadMs",
                )
            }
            if (videoFrameOutputGapWatchdog.shouldReportGap(
                    attempt = attempt,
                    nowMs = SystemClock.elapsedRealtime(),
                    playbackPositionMs = positionMs,
                    isPlaying = exoPlayer.isPlaying,
                    playbackState = exoPlayer.playbackState,
                    hasSelectedVideoTrack = hasSelectedVideoTrack,
                    timeoutMs = VIDEO_FRAME_OUTPUT_GAP_DIAGNOSTIC_TIMEOUT_MS,
                    minimumPositionProgressMs = VIDEO_FRAME_OUTPUT_GAP_MIN_POSITION_PROGRESS_MS,
                )
            ) {
                val lastFramePtsUs = videoFrameOutputGapWatchdog.lastFramePresentationTimeUs(attempt)
                val message = "Video frame output stopped while playback position advanced; " +
                    "positionMs=$positionMs lastFramePtsUs=${lastFramePtsUs ?: "unknown"}"
                Log.w(PLAYER_DIAGNOSTIC_TAG, "video_frame_output_gap attempt=$attempt $message")
                InAppLogger.warn("ExoPlayer/Android", message)
            }
            val seekStall = seekStallWatchdog.poll(
                attempt = attempt,
                nowMs = SystemClock.elapsedRealtime(),
                playbackState = exoPlayer.playbackState,
                playWhenReady = exoPlayer.playWhenReady,
                isPlaybackSuppressed = exoPlayer.playbackSuppressionReason !=
                    Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                currentPositionMs = positionMs,
                timeoutMs = SEEK_STALL_DIAGNOSTIC_TIMEOUT_MS,
            )
            if (seekStall != null) {
                val bufferedAheadMs = bufferedAheadDurationMs(positionMs, exoPlayer.bufferedPosition)
                Log.w(
                    PLAYER_DIAGNOSTIC_TAG,
                    "seek_buffering_stall attempt=$attempt fromMs=${seekStall.fromPositionMs} " +
                        "targetMs=${seekStall.targetPositionMs} positionMs=$positionMs " +
                        "activeBufferingMs=${seekStall.activeBufferingMs} " +
                        "seekElapsedMs=${seekStall.seekElapsedMs} " +
                        "bufferedAheadMs=$bufferedAheadMs isLoading=${exoPlayer.isLoading}",
                )
                InAppLogger.warn(
                    "ExoPlayer/Android",
                    "Seek has remained in active buffering for ${seekStall.activeBufferingMs}ms " +
                        "(target=${seekStall.targetPositionMs}ms, bufferedAhead=${bufferedAheadMs}ms). " +
                        "Diagnostic only; playback recovery was not triggered.",
                )
            }
            delay(1_000L)
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val descriptionRegistration = context.observeSystemAudioDescription { requested ->
            if (!exoPlayerReleased.get()) {
                val current = exoPlayer.trackSelectionParameters
                val updated = current.withAudioDescriptionPreference(
                    requested = requested,
                    clearAutomaticOverride = automaticAudioRestoreOverride.get(),
                )
                if (updated !== current) {
                    automaticAudioRestoreOverride.set(false)
                    exoPlayer.trackSelectionParameters = updated
                }
            }
        }
        val activity = context.findActivity()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    InAppLogger.debug(
                        "ExoPlayer/Android",
                        "lifecycle ON_START restorePlayWhenReady=${latestPlayWhenReady.value}",
                    )
                    exoPlayer.playWhenReady = audioFocus.resolveExoPlaybackIntent(latestPlayWhenReady.value)
                }
                Lifecycle.Event.ON_STOP -> {
                    val isInPictureInPicture =
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true
                    val isFinishing = activity?.isFinishing == true
                    InAppLogger.debug(
                        "ExoPlayer/Android",
                        "lifecycle ON_STOP pip=$isInPictureInPicture finishing=$isFinishing positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}",
                    )
                    if (!isInPictureInPicture || isFinishing) {
                        exoPlayer.pause()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            descriptionRegistration.close()
            lifecycleOwner.lifecycle.removeObserver(observer)
            InAppLogger.info(
                "ExoPlayer/Android",
                "release positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)} durationMs=${exoPlayer.duration.coerceAtLeast(0L)}",
            )
            playerViewRef?.releaseLibassOverlay()
            exoPlayer.setScrubbingModeEnabled(false)
            exoPlayerReleased.set(true)
            exoPlayer.releaseWithAssSupportCompat()
        }
    }

    DisposableEffect(aiostreamsAss) {
        onDispose { aiostreamsAss?.release() }
    }

    DisposableEffect(exoPlayer, aiostreamsAss) {
        aiostreamsAss?.bind(exoPlayer)
        onDispose { aiostreamsAss?.unbind(exoPlayer) }
    }

    LaunchedEffect(aiostreamsAss, subtitleDelayMs) {
        aiostreamsAss?.setSubtitleDelayMs(subtitleDelayMs)
    }

    LaunchedEffect(exoPlayer) {
        val speedToRestore = pendingPlaybackSpeed ?: return@LaunchedEffect
        exoPlayer.setPlaybackSpeed(speedToRestore)
        pendingPlaybackSpeed = null
        Log.d(TAG, "restored playback speed=$speedToRestore after player rebuild")
    }

    LaunchedEffect(exoPlayer, playWhenReady) {
        exoPlayer.playWhenReady = audioFocus.resolveExoPlaybackIntent(latestPlayWhenReady.value)
        syncPlayerViewKeepScreenOn()
        dispatchExoPlayerSnapshot()
    }

    LaunchedEffect(exoPlayer) {
        onControllerReady(
            autoSyncCoordinator.wrap(object : PlayerEngineController { // AutoSync hook
                override val playbackEngine = AndroidPlaybackEngine.ExoPlayer
                override val supportsLetterboxTextSubtitles = true

                private var lastAppliedVolume: Float? = null

                override fun networkSpeedBytesPerSecond(): Long? =
                    networkSpeedSampler.sample(networkBytesRead.get(), SystemClock.elapsedRealtime())

                private val audioTrackCache = AudioTrackCache()
                override fun play() {
                    if (latestAudioRoutePaused.value || !audioFocus.resolveExoPlaybackIntent(requested = true)) return
                    playFromUser()
                }

                override fun playFromUser() {
                    if (exoPlayerReleased.get() || currentAudioSyncSessionKey !== audioSyncSessionKey) return
                    InAppLogger.debug("ExoPlayer/Android", "control play positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}")
                    exoPlayer.playWhenReady = true
                    exoPlayer.play()
                }

                // Fork: ExoPlayer chapters come from PlayerChapterReader (MKV + MP4) through the
                // playback snapshot, requested by chapter visibility or skip detection in
                // ExoPlayerSurface. Upstream's MatroskaChapterLoader is not used.

                override fun pause() {
                    InAppLogger.debug("ExoPlayer/Android", "control pause positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}")
                    audioFocus.onUserPause()
                    exoPlayer.pause()
                }

                override fun seekTo(positionMs: Long) {
                    val targetMs = positionMs.coerceAtLeast(0L)
                    InAppLogger.info(
                        "ExoPlayer/Android",
                        "control seekTo fromMs=${exoPlayer.currentPosition.coerceAtLeast(0L)} targetMs=$targetMs",
                    )
                    exoPlayer.seekTo(targetMs)
                }

                override fun setScrubbingMode(enabled: Boolean, fractionalSeekTolerance: Double?) {
                    if (exoPlayerReleased.get()) return
                    val currentParameters = exoPlayer.scrubbingModeParameters
                    exoPlayer.setScrubbingModeParameters(
                        currentParameters.buildUpon()
                            .setFractionalSeekTolerance(
                                fractionalSeekTolerance.takeIf { enabled },
                                fractionalSeekTolerance.takeIf { enabled },
                            )
                            .build(),
                    )
                    exoPlayer.setScrubbingModeEnabled(enabled)
                }

                override fun seekBy(offsetMs: Long) {
                    val currentMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val targetMs = (currentMs + offsetMs).coerceAtLeast(0L)
                    InAppLogger.info("ExoPlayer/Android", "control seekBy offsetMs=$offsetMs fromMs=$currentMs targetMs=$targetMs")
                    exoPlayer.seekTo(targetMs)
                }

                override fun retry() {
                    if (exoPlayerReleased.get() || currentAudioSyncSessionKey !== audioSyncSessionKey) return
                    InAppLogger.info("ExoPlayer/Android", "control retry positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}")
                    beginExoPlayerPrepareAttempt(reason = "manual_retry")
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                }

                override fun setPlaybackSpeed(speed: Float) {
                    InAppLogger.info("ExoPlayer/Android", "control speed=$speed")
                    exoPlayer.setPlaybackSpeed(speed)
                }

                override fun setVideoZoom(scale: Float) {
                    val playerView = playerViewRef ?: return
                    val target = playerView
                        .findViewById<View>(androidx.media3.ui.R.id.exo_content_frame)
                        ?: playerView.videoSurfaceView
                        ?: return
                    target.scaleX = scale
                    target.scaleY = scale
                    playerView.syncLibassOverlayGeometry()
                }

                override fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {
                    nowPlayingController.updateMetadata(info)
                }

                override fun clearNowPlayingInfo() {
                    nowPlayingController.clear()
                }

                override fun currentPlayerVolume(): PlayerAudioLevel {
                    val current = volumeBoostAudioProcessor.level.coerceIn(0f, 2f)
                    return PlayerAudioLevel(
                        fraction = current,
                        isMuted = current <= 0.001f,
                    )
                }

                override fun setPlayerVolume(level: Float): PlayerAudioLevel {
                    val target = level.coerceIn(0f, 2f)
                    if (target != lastAppliedVolume) {
                        lastAppliedVolume = target
                        exoPlayer.volume = 1f
                        volumeBoostAudioProcessor.level = target
                    }
                    return PlayerAudioLevel(
                        fraction = target,
                        isMuted = target <= 0.001f,
                    )
                }

                override fun getAudioTracks(): List<AudioTrack> =
                    audioTrackCache.tracks(exoPlayer, context)

                override fun selectDiscTitle(index: Int) {
                    val session = bluraySession ?: return
                    val startMs = session.select(index, exoPlayer.currentPosition) ?: return
                    playDiscTitle(startMs, "select")
                }

                override fun loadDiscTitleDetails() {
                    val session = bluraySession ?: return
                    if (!session.hasTitles) return
                    coroutineScope.launch {
                        session.loadLanguages { discSnapshotVersion += 1 }
                    }
                }

                override suspend fun getMediaInfo(): PlayerMediaInfo {
                    val video = exoPlayer.videoFormat
                    val audio = exoPlayer.audioFormat
                    return PlayerMediaInfo(
                        videoCodec = exoVideoCodec(video),
                        videoWidth = video?.width?.takeIf { it > 0 },
                        videoHeight = video?.height?.takeIf { it > 0 },
                        videoFrameRate = video?.frameRate?.takeIf { it > 0f },
                        videoBitrate = video?.bitrate?.takeIf { it > 0 },
                        audioCodec = CustomDefaultTrackNameProvider.formatNameFromMime(audio?.sampleMimeType),
                        audioChannels = audio?.channelCount?.takeIf { it > 0 },
                        audioSampleRate = audio?.sampleRate?.takeIf { it > 0 },
                        audioProfiles = exoAudioProfiles(audio),
                        hdr = video?.hdrFormats().orEmpty(),
                        bitDepth = video?.exoBitDepth(),
                        videoColorPrimaries = video?.colorPrimariesForPlaybackInfo()?.takeIf { it.isNotBlank() },
                        videoTransferFunction = video?.transferFunctionForPlaybackInfo()?.takeIf { it.isNotBlank() },
                        videoColorRange = video?.colorRangeForPlaybackInfo()?.takeIf { it.isNotBlank() },
                        videoOutputWidth = exoPlayer.videoSize.width.takeIf { it > 0 },
                        videoOutputHeight = exoPlayer.videoSize.height.takeIf { it > 0 },
                    )
                }

                override fun getSubtitleTracks(): List<SubtitleTrack> {
                    val tracks = exoPlayer.extractSubtitleTracks(context)
                    InAppLogger.debug(
                        "ExoPlayer/Android",
                        "getSubtitleTracks count=${tracks.size} selected=${tracks.firstOrNull { it.isSelected }?.index ?: -1}",
                    )
                    Log.d(TAG, "getSubtitleTracks: found ${tracks.size} tracks")
                    tracks.forEach { t ->
                        Log.d(TAG, "  track idx=${t.index} id=${t.id} label='${t.label}' lang=${t.language} selected=${t.isSelected}")
                    }
                    return tracks
                }

                override fun selectAudioTrack(index: Int) {
                    InAppLogger.info("ExoPlayer/Android", "select audio track index=$index")
                    if (exoPlayer.selectTrackByIndex(C.TRACK_TYPE_AUDIO, index)) {
                        automaticAudioRestoreOverride.set(false)
                    }
                }

                override fun applyAudioLanguagePreferences(languages: List<String>) {
                    automaticAudioRestoreOverride.set(false)
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                        .setPreferredAudioLanguages(*languages.toTypedArray())
                        .build()
                }

                override fun selectSubtitleTrack(index: Int) {
                    InAppLogger.info("ExoPlayer/Android", "select subtitle track index=$index")
                    Log.d(TAG, "selectSubtitleTrack: index=$index")
                    sidecarController.stopSidecarAddonSubtitle(clearView = true)
                    aiostreamsAss?.clearExternal()
                    if (index < 0) {
                        Log.d(TAG, "selectSubtitleTrack: disabling text tracks")
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                        return
                    }
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .build()
                    exoPlayer.selectTrackByIndex(C.TRACK_TYPE_TEXT, index)
                    Log.d(TAG, "selectSubtitleTrack: after selection, textDisabled=${exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)}")
                    exoPlayer.logCurrentTracks("after selectSubtitleTrack")
                }

                override fun setSubtitleUri(url: String) {
                    if (currentAudioSyncSessionKey !== audioSyncSessionKey || !subtitleRouteAuthority.isSourceLive()) return
                    val isLocalSubtitle = url.isLocalSubtitleUri()
                    if (isLocalSubtitle) {
                        // Local startup/download subtitles come from the current local launch,
                        // not an arbitrary addon file/content URI.
                        if (!isLocalFileSource || externalSubtitlesRef.get().none { it.url == url }) {
                            InAppLogger.warn("ExoPlayer/Android", "Rejected unauthorized local external subtitle")
                            return
                        }
                    } else if (validatedSubtitleHttpUri(url) == null) {
                        InAppLogger.warn("ExoPlayer/Android", "Rejected invalid external subtitle URI")
                        return
                    }
                    if (!isLocalSubtitle && !admitRemoteSubtitle()) return
                    Log.d(TAG, "setSubtitleUri: url=${url.redactedForLogs()}")
                    InAppLogger.info("ExoPlayer/Android", "set external subtitle url=${InAppLogger.redactUrl(url)}")
                    subtitleSelectionJob?.cancel()
                    if (aiostreamsAss != null && useNativeAssAddonSubtitleRoute(
                            mimeType = PlayerSubtitleUtils.mimeTypeFromUrl(url),
                            clearNativeExternal = aiostreamsAss::clearExternal,
                        )
                    ) {
                        sidecarController.stopSidecarAddonSubtitle(clearView = true)
                        val headers = externalSubtitlesRef.get().firstOrNull { it.url == url }?.headers.orEmpty()
                        subtitleSelectionJob = coroutineScope.launch {
                            if (!admitRemoteSubtitle()) return@launch
                            val attached = aiostreamsAss.showExternal(url, headers, admitRemoteSubtitle)
                            if (!admitRemoteSubtitle()) return@launch
                            if (attached) {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                            } else {
                                InAppLogger.warn("ExoPlayer/Android", "libmpv ASS could not load external subtitle")
                            }
                        }
                        return
                    }
                    if (!isLocalSubtitle && sidecarController.canAttachAddonSubtitleViaSidecar(url, useLibass)) {
                        Log.d(TAG, "setSubtitleUri: using buffer-preserving remote sidecar")
                        val headers = externalSubtitlesRef.get().firstOrNull { it.url == url }?.headers.orEmpty()
                        val attached = sidecarController.startSidecarAddonSubtitle(
                            url = url,
                            headers = headers,
                            useLibass = useLibass,
                        )
                        if (attached) {
                            attachedAddonSubtitleConfig = null
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            return
                        }
                    }
                    subtitleSelectionJob = coroutineScope.launch {
                        if (currentAudioSyncSessionKey !== audioSyncSessionKey || !subtitleRouteAuthority.isSourceLive()) return@launch
                        val currentPosition = exoPlayer.currentPosition
                        val wasPlaying = exoPlayer.isPlaying
                        val currentMediaItem = exoPlayer.currentMediaItem ?: run {
                            Log.e(TAG, "setSubtitleUri: currentMediaItem is null, aborting")
                            InAppLogger.warn("ExoPlayer/Android", "set external subtitle aborted: currentMediaItem is null")
                            return@launch
                        }
                        preserveAudioSelectionForReload("setSubtitleUri")
                        val resolvedMime = PlayerSubtitleUtils.mimeTypeFromUrl(url)
                        selectedExternalSubtitleMimeType = resolvedMime
                        InAppLogger.info(
                            "ExoPlayer/Android",
                            "external subtitle resolved mime=$resolvedMime positionMs=$currentPosition wasPlaying=$wasPlaying",
                        )
                        Log.d(TAG, "setSubtitleUri: currentPosition=$currentPosition, wasPlaying=$wasPlaying")
                        val subtitleUri = if (isLocalSubtitle) Uri.parse(url) else subtitleRouteAuthority.mark(url)
                            ?: return@launch
                        // A direct/local configuration must not inherit the previous sidecar cues.
                        // Retire that generation only after the actual route is admitted.
                        sidecarController.stopSidecarAddonSubtitle(clearView = true)
                        val subtitleConfig = MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                            .setId(addonSubtitleTrackId(url))
                            .setMimeType(resolvedMime)
                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                            .setRoleFlags(C.ROLE_FLAG_SUBTITLE)
                            .build()
                        Log.d(
                            TAG,
                            "setSubtitleUri: subtitleConfig built, uri=${url.redactedForLogs()}, mime=${subtitleConfig.mimeType}, selectionFlags=${subtitleConfig.selectionFlags}"
                        )
                        attachedAddonSubtitleConfig = subtitleConfig
                        val newMediaItem = currentMediaItem.buildUpon()
                            .setSubtitleConfigurations(listOf(subtitleConfig))
                            .build()
                        Log.d(TAG, "setSubtitleUri: newMediaItem subtitleConfigs count=${newMediaItem.localConfiguration?.subtitleConfigurations?.size}")
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .setPreferredTextRoleFlags(C.ROLE_FLAG_SUBTITLE)
                            .build()
                        Log.d(TAG, "setSubtitleUri: track params set before prepare, textDisabled=${exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)}")
                        beginExoPlayerPrepareAttempt(reason = "external_subtitle_set", details = "positionMs=$currentPosition", mediaItem = newMediaItem)
                        exoPlayer.setPlaybackMediaItem(newMediaItem, currentPosition)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = audioFocus.resolveExoPlaybackIntent(wasPlaying)
                        Log.d(TAG, "setSubtitleUri: prepare() called, waiting for STATE_READY")
                    }
                }

                override fun clearExternalSubtitle() {
                    if (currentAudioSyncSessionKey !== audioSyncSessionKey || !subtitleRouteAuthority.isSourceLive()) return
                    Log.d(TAG, "clearExternalSubtitle called")
                    InAppLogger.info("ExoPlayer/Android", "clear external subtitle")
                    subtitleSelectionJob?.cancel()
                    sidecarController.stopSidecarAddonSubtitle(clearView = true)
                    aiostreamsAss?.clearExternal()
                    selectedExternalSubtitleMimeType = null
                    attachedAddonSubtitleConfig = null
                    val currentPosition = exoPlayer.currentPosition
                    val wasPlaying = exoPlayer.isPlaying
                    val currentMediaItem = exoPlayer.currentMediaItem ?: run {
                        InAppLogger.warn("ExoPlayer/Android", "clear external subtitle aborted: currentMediaItem is null")
                        return
                    }
                    if (currentMediaItem.localConfiguration?.subtitleConfigurations?.isNotEmpty() == true) {
                        preserveAudioSelectionForReload("clearExternalSubtitle")
                        val newMediaItem = currentMediaItem.buildUpon()
                            .setSubtitleConfigurations(emptyList())
                            .build()
                        beginExoPlayerPrepareAttempt(reason = "external_subtitle_clear", details = "positionMs=$currentPosition", mediaItem = newMediaItem)
                        exoPlayer.setPlaybackMediaItem(newMediaItem, currentPosition)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = audioFocus.resolveExoPlaybackIntent(wasPlaying)
                    } else {
                        selectSubtitleTrack(-1)
                    }
                    Log.d(TAG, "clearExternalSubtitle: done, position=$currentPosition")
                }

                override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
                    if (currentAudioSyncSessionKey !== audioSyncSessionKey || !subtitleRouteAuthority.isSourceLive()) return
                    Log.d(TAG, "clearExternalSubtitleAndSelect: trackIndex=$trackIndex")
                    InAppLogger.info("ExoPlayer/Android", "clear external subtitle and select builtInIndex=$trackIndex")
                    subtitleSelectionJob?.cancel()
                    sidecarController.stopSidecarAddonSubtitle(clearView = true)
                    aiostreamsAss?.clearExternal()
                    selectedExternalSubtitleMimeType = null
                    attachedAddonSubtitleConfig = null
                    val currentPosition = exoPlayer.currentPosition
                    val wasPlaying = exoPlayer.isPlaying
                    val currentMediaItem = exoPlayer.currentMediaItem ?: run {
                        InAppLogger.warn("ExoPlayer/Android", "clear external subtitle/select aborted: currentMediaItem is null")
                        return
                    }
                    if (currentMediaItem.localConfiguration?.subtitleConfigurations?.isNotEmpty() == true) {
                        pendingSubtitleTrackIndex.clear()
                        pendingSubtitleTrackIndex.add(trackIndex)
                        preserveAudioSelectionForReload("clearExternalSubtitleAndSelect")
                        val newMediaItem = currentMediaItem.buildUpon()
                            .setSubtitleConfigurations(emptyList())
                            .build()
                        beginExoPlayerPrepareAttempt(reason = "external_subtitle_clear_select", details = "positionMs=$currentPosition", mediaItem = newMediaItem)
                        exoPlayer.setPlaybackMediaItem(newMediaItem, currentPosition)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = audioFocus.resolveExoPlaybackIntent(wasPlaying)
                    } else {
                        pendingSubtitleTrackIndex.clear()
                        selectSubtitleTrack(trackIndex)
                    }
                    Log.d(TAG, "clearExternalSubtitleAndSelect: done, pending=$trackIndex position=$currentPosition")
                }

                override fun applySubtitleStyle(style: SubtitleStyleState) {
                    InAppLogger.debug(
                        "ExoPlayer/Android",
                        "apply subtitle style font=${style.fontSizeSp} bold=${style.bold} outline=${style.outlineEnabled}:${style.outlineWidth} bottom=${style.bottomOffset}",
                    )
                    currentSubtitleStyle = style
                    playerViewRef?.subtitleView?.setCues(subtitlePresenter.refresh())
                    playerViewRef?.applySubtitleStyle(style, pipVideoHeightPx)
                }

                override fun applySubtitlePreferences(
                    preferredLanguage: String,
                    secondaryPreferredLanguage: String?,
                    useForcedSubtitles: Boolean,
                    autoSelectionApplied: Boolean,
                    hasActiveSubtitle: Boolean,
                    useCustomSubtitles: Boolean,
                ) {
                    exoPlayer.applySubtitleTrackPreferences(
                        preferredLanguage = preferredLanguage,
                        useForcedSubtitles = useForcedSubtitles,
                        autoSelectionApplied = autoSelectionApplied,
                        hasActiveSubtitle = hasActiveSubtitle,
                        useCustomSubtitles = useCustomSubtitles,
                    )
                }

                override fun setSubtitleDelayMs(delayMs: Int) {
                    val targetMs = delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
                    InAppLogger.info("ExoPlayer/Android", "set subtitle delay ms=$targetMs")
                    subtitleDelayMs = targetMs
                    exoPlayer.getAssHandlerCompat()?.let {
                        it.subtitleDelayUs = subtitleDelayMs.toLong() * 1000L
                    }
                }

                override val supportsAudioDelay = true

                override fun setAudioDelayMs(delayMs: Int) {
                    val delayUs = delayMs.coerceIn(AUDIO_DELAY_MIN_MS, AUDIO_DELAY_MAX_MS).toLong() * 1000L
                    audioDelayUs.set(delayUs)
                    exoPlayer.getAssHandlerCompat()?.audioDelayUs = delayUs
                }

                override val supportsAudioAmplification = true

                override fun setAudioAmplificationDb(db: Int) {
                    audioAmplificationDb.set(db.coerceIn(AUDIO_AMPLIFICATION_MIN_DB, AUDIO_AMPLIFICATION_MAX_DB))
                }

                override fun isCenterMixActive(): Boolean =
                    ffmpegAudioRenderer.get()?.isCenterMixActive() == true

                override fun setCenterMixLevelDb(db: Int) {
                    val clamped = db.coerceIn(CENTER_MIX_LEVEL_MIN_DB, CENTER_MIX_LEVEL_MAX_DB)
                    centerMixLevelDb.set(clamped)
                    ffmpegAudioRenderer.get()?.setCenterMixLevelDb(clamped)
                }
            }),
        )
    }

    LaunchedEffect(exoPlayer, isExoPlayerPlaying) {
        val pollIntervalMs = playbackSnapshotPollingIntervalMs(isExoPlayerPlaying)
            ?: return@LaunchedEffect
        while (isActive) {
            dispatchExoPlayerSnapshot()
            delay(pollIntervalMs)
        }
    }

    fun updateAlwaysFrameRateController(playerView: PlayerView) {
        val alwaysRequested = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            shouldUseAlwaysSurfaceFrameRateMatching(context.videoFrameRateUserPreference())
        if (!alwaysRequested) {
            alwaysFrameRateController?.release()
            alwaysFrameRateController = null
            updateAlwaysFrameRateState()
            return
        }
        if (alwaysFrameRateController == null) {
            val surfaceView = playerView.videoSurfaceView as? android.view.SurfaceView
            if (surfaceView != null) {
                alwaysFrameRateController = AlwaysVideoFrameRateController(surfaceView)
            }
        }
        updateAlwaysFrameRateState()
    }

    val onVideoFrameMetadata: (Long, Long, Float) -> Unit = { presentationTimeUs, elapsedRealtimeMs, frameRate ->
        // This callback runs on ExoPlayer:Playback. Read only the immutable snapshot published
        // by Player.Listener / the main-thread polling loop; never query ExoPlayer here.
        val frameContext = framePlaybackContextStore.snapshot()
        if (frameContext.isCurrentMedia) {
            videoFrameOutputGapWatchdog.recordFrame(
                attempt = frameContext.attempt,
                elapsedRealtimeMs = elapsedRealtimeMs,
                playbackPositionMs = frameContext.playbackPositionMs,
                presentationTimeUs = presentationTimeUs,
                frameRate = frameRate,
            )
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                FrameMonitoringPlayerView(viewContext, onVideoFrameMetadata).apply {
                    // Media3's opt-in SurfaceSyncGroup workaround fixes SurfaceView
                    // resizing/clipping when PlayerView is hosted in Compose AndroidView on API 34.
                    if (shouldEnableComposeSurfaceSyncWorkaround(Build.VERSION.SDK_INT)) {
                        setEnableComposeSurfaceSyncWorkaround(true)
                    }
                    useController = useNativeController
                    layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                    player = exoPlayer
                    keepScreenOn = exoPlayer.shouldKeepPlayerScreenOn()
                    this.resizeMode = resizeMode.toExoResizeMode()
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    playerViewRef = this
                    updateAlwaysFrameRateController(this)
                    sidecarController.bindSubtitleView(this.subtitleView)
                    subtitleView?.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            context.findActivity()?.isInPictureInPictureMode == true
                        // SubtitleView shares the AspectRatioFrameLayout coordinate space with the video surface.
                        // Keep the PiP reference in that same space, including intentional ZOOM expansion.
                        val size = IntSize(
                            view.width - view.paddingLeft - view.paddingRight,
                            view.height - view.paddingTop - view.paddingBottom,
                        )
                        if (!inPip && size.width > 0 && size.height > 0) subtitleViewSizeOutsidePip = size
                    }
                    syncLibassOverlay(
                        player = exoPlayer,
                        enabled = useLibass,
                        renderMode = exoVideoEffects.libassRenderMode(libassRenderMode),
                        tunnelingEnabled = playerSettings.tunnelingEnabled,
                    )
                    aiostreamsAss?.attach(this)
                    aiostreamsAss?.setStyle(currentSubtitleStyle)
                    if (subtitleStyleGuard.shouldApply(this, currentSubtitleStyle, pipVideoHeightPx)) {
                        applySubtitleStyle(currentSubtitleStyle, pipVideoHeightPx)
                    }
                }
            },
            update = { playerView ->
                playerView.updateFrameMetadataCallback(onVideoFrameMetadata)
                playerView.player = exoPlayer
                playerView.useController = useNativeController
                playerView.resizeMode = resizeMode.toExoResizeMode()
                playerViewRef = playerView
                updateAlwaysFrameRateController(playerView)
                sidecarController.bindSubtitleView(playerView.subtitleView)
                syncPlayerViewKeepScreenOn()
                playerView.syncLibassOverlay(
                    player = exoPlayer,
                    enabled = useLibass,
                    renderMode = exoVideoEffects.libassRenderMode(libassRenderMode),
                    tunnelingEnabled = playerSettings.tunnelingEnabled,
                )
                aiostreamsAss?.attach(playerView)
                aiostreamsAss?.setStyle(currentSubtitleStyle)
                if (subtitleStyleGuard.shouldApply(playerView, currentSubtitleStyle, pipVideoHeightPx)) {
                    playerView.applySubtitleStyle(currentSubtitleStyle, pipVideoHeightPx)
                }
            },
        )
        StyledSubtitleOverlay(
            subtitlePresenter.cues,
            currentSubtitleStyle,
            videoAspectRatio = videoAspectRatio,
            videoResizeMode = resizeMode,
        )
    }
}

@Composable
private fun LibmpvPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    clearKeys: String?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    modifier: Modifier,
    playWhenReady: Boolean,
    audioRoutePaused: Boolean,
    onAudioRoutePlaybackIntentChanged: (Boolean) -> Unit,
    resizeMode: PlayerResizeMode,
    videoOutput: AndroidLibmpvVideoOutput,
    renderQuality: AndroidLibmpvRenderQuality,
    upscaler: AndroidLibmpvScalingFilter,
    downscaler: AndroidLibmpvScalingFilter,
    chromaScaler: AndroidLibmpvScalingFilter,
    debandEnabled: Boolean,
    hardwareDecodingEnabled: Boolean,
    yuv420pEnabled: Boolean,
    animeSelection: AnimeShaderSelection,
    animeContent: Boolean,
    preferredSubtitleLanguage: String?,
    liveStream: Boolean,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnSnapshot = rememberUpdatedState(onSnapshot)
    val latestOnError = rememberUpdatedState(onError)
    val latestPlayWhenReady = rememberUpdatedState(playWhenReady)
    val latestAudioRoutePaused = rememberUpdatedState(audioRoutePaused)
    val latestOnAudioRoutePlaybackIntentChanged = rememberUpdatedState(onAudioRoutePlaybackIntentChanged)
    val coroutineScope = rememberCoroutineScope()
    val playbackDiagnostics = remember { PlaybackDiagnostics() }
    val sanitizedSourceHeaders = remember(sourceHeaders) {
        sanitizePlaybackHeaders(sourceHeaders)
    }
    val autoSyncCoordinator = rememberLibmpvAutoSyncCoordinator( // AutoSync hook
        scope = coroutineScope,
        sourceUrl = sourceUrl,
        sourceHeaders = sanitizedSourceHeaders,
        externalSubtitles = externalSubtitles,
        preferredSubtitleLanguage = preferredSubtitleLanguage,
    )
    var playerViewRef by remember { mutableStateOf<NuvioLibmpvView?>(null) }
    val mpvPaused = remember { AtomicBoolean(true) }
    val audioFocus = remember(context) {
        PlayerAudioFocus(
            context = context,
            playWhenReady = { !mpvPaused.get() },
            pause = { playerViewRef?.setPaused(true) },
            resume = { playerViewRef?.setPaused(false) },
        )
    }
    val nowPlayingController = remember(context, playerViewRef) {
        playerViewRef?.let { view ->
            AndroidPlayerNowPlayingController(
                context = context,
                controls = AndroidPlayerNowPlayingController.PlaybackControls(
                    play = {
                        if (playerViewRef === view) {
                            if (latestAudioRoutePaused.value) latestOnAudioRoutePlaybackIntentChanged.value(true)
                            view.setPaused(false)
                        }
                    },
                    pause = {
                        audioFocus.onUserPause()
                        view.setPaused(true)
                    },
                    seekTo = { positionMs -> view.seekToMs(positionMs) },
                    seekBy = { offsetMs -> view.seekByMs(offsetMs) },
                ),
            )
        }
    }

    DisposableEffect(nowPlayingController) {
        onDispose { nowPlayingController?.release() }
    }
    val isForeground = remember(lifecycleOwner) {
        AtomicBoolean(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    val latestSourceUrl = rememberUpdatedState(sourceUrl)
    val errorLog = remember { MpvErrorLog() }
    val startupErrorReported = remember { AtomicBoolean(false) }
    DisposableEffect(audioFocus) {
        onDispose { audioFocus.abandon() }
    }

    DisposableEffect(lifecycleOwner, nowPlayingController) {
        val activity = context.findActivity()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isForeground.set(true)
                    playerViewRef?.setPaused(!latestPlayWhenReady.value)
                }
                Lifecycle.Event.ON_STOP -> {
                    val isInPictureInPicture =
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true
                    val isFinishing = activity?.isFinishing == true
                    isForeground.set(isInPictureInPicture && !isFinishing)
                    val view = playerViewRef ?: return@LifecycleEventObserver
                    if (!isInPictureInPicture || isFinishing) {
                        view.setPaused(true)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(playerViewRef, nowPlayingController) {
        val view = playerViewRef ?: return@DisposableEffect onDispose {}
        suspend fun publishSnapshot(updateKeepScreenOn: Boolean = false) {
            val snapshot = view.snapshot()
            latestOnSnapshot.value(snapshot)
            nowPlayingController?.syncPlayback(snapshot)
            if (updateKeepScreenOn) {
                view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
            }
        }
        fun dispatchSnapshot(updateKeepScreenOn: Boolean = false) {
            coroutineScope.launch(Dispatchers.Main.immediate) { publishSnapshot(updateKeepScreenOn) }
        }
        // Position events are observations, not command history. Share one worker with
        // periodic fallback reads while keeping critical playback events direct.
        val positionSnapshotPump = MpvPositionSnapshotPump(coroutineScope) {
            publishSnapshot(updateKeepScreenOn = true)
        }
        val recentErrorLogs = ArrayDeque<String>()
        val progressWatchdog = MpvPlaybackProgressWatchdog()
        val playbackRestarted = AtomicBoolean(false)
        val mpvSeeking = AtomicBoolean(false)
        val observer = object : MPV.EventObserver {
            override fun eventProperty(property: String) {
                if (property == "sub-text" || property == "sid") view.updateStyledSubtitle()
            }
            override fun eventProperty(property: String, value: Long) {
                if (property == "sid") view.updateStyledSubtitle()
                if (property == "cache-buffering-state") {
                    dispatchSnapshot(updateKeepScreenOn = true)
                }
            }
            override fun eventProperty(property: String, value: Boolean) {
                if (property == "eof-reached" && value) {
                    Log.w(
                        PLAYER_DIAGNOSTIC_TAG,
                        "mpv_property=eof-reached value=true attempt=${playbackDiagnostics.attempt} " +
                            "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)}",
                    )
                }
                if (property == "seeking") mpvSeeking.set(value)
                if (property == "idle-active") view.updateStartupIdleActive(value)
                if (property == "pause") {
                    mpvPaused.set(value)
                    if (!value) coroutineScope.launch(Dispatchers.Main.immediate) { audioFocus.request() }
                }
                if (property == "pause" || property == "eof-reached") view.updateSurfaceFrameRateHint()
                if (property == "eof-reached" || property == "pause" || property == "paused-for-cache" || property == "seeking") {
                    dispatchSnapshot(updateKeepScreenOn = true)
                }
            }
            override fun eventProperty(property: String, value: String) {
                if (property == "video-codec" || property == "audio-codec" || property == "hwdec-current") {
                    InAppLogger.info("MPV/Android", "$property=$value")
                }
                if (property == "sub-text" || property == "sid") view.updateStyledSubtitle()
            }
            override fun eventProperty(property: String, value: Double) {
                if (property == "demuxer-cache-duration") view.updateStartupCacheDuration(value)
                if (property == "time-pos") {
                    positionSnapshotPump.request()
                } else if (property == "duration" || property == "speed") {
                    dispatchSnapshot()
                }
                if (property == "duration" || property == "speed" || property == "current-tracks/video/demux-fps") {
                    view.updateSurfaceFrameRateHint()
                }
            }
            override fun eventProperty(property: String, value: MPVNode) {
                when (property) {
                    "track-list" -> {
                        InAppLogger.info("MPV/Android", "track-list updated")
                        view.refreshTracks(context)
                        view.updateStyledSubtitle()
                        view.updateSurfaceFrameRateHint()
                        dispatchSnapshot()
                    }
                    "video-params" -> InAppLogger.info("MPV/Android", "videoParams=${value.toMpvNodeSummary()}")
                    "audio-params" -> InAppLogger.info("MPV/Android", "audioParams=${value.toMpvNodeSummary()}")
                }
            }
            override fun event(eventId: Int, data: MPVNode) {
                when (eventId) {
                    MPV.mpvEvent.MPV_EVENT_START_FILE -> {
                        playbackRestarted.set(false)
                        progressWatchdog.beginAttempt(playbackDiagnostics.attempt)
                        view.onFileStarted()
                        errorLog.clear()
                        startupErrorReported.set(false)
                        synchronized(recentErrorLogs) { recentErrorLogs.clear() }
                        Log.i(
                            PLAYER_DIAGNOSTIC_TAG,
                            "mpv_event=START_FILE attempt=${playbackDiagnostics.attempt} " +
                                "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)}",
                        )
                        coroutineScope.launch(Dispatchers.Main.immediate) {
                            latestOnError.value(null)
                            val snapshot = PlayerPlaybackSnapshot()
                            latestOnSnapshot.value(snapshot)
                            nowPlayingController?.syncPlayback(snapshot)
                        }
                    }
                    MPV.mpvEvent.MPV_EVENT_FILE_LOADED,
                    MPV.mpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                        if (eventId == MPV.mpvEvent.MPV_EVENT_PLAYBACK_RESTART) {
                            playbackRestarted.set(true)
                            progressWatchdog.rebaseline()
                        }
                        if (eventId == MPV.mpvEvent.MPV_EVENT_FILE_LOADED) {
                            view.onFileLoaded()
                            startupErrorReported.set(false)
                            view.updateSurfaceFrameRateHint()
                            view.attachStartupSubtitles()
                        }
                        coroutineScope.launch(Dispatchers.Main.immediate) {
                            InAppLogger.info(
                                "MPV/Android",
                                "event=$eventId playback ready ${view.playbackDiagnosticsForLogs()}",
                            )
                            latestOnError.value(null)
                            errorLog.clear()
                            synchronized(recentErrorLogs) { recentErrorLogs.clear() }
                            val snapshot = view.snapshot()
                            Log.i(
                                PLAYER_DIAGNOSTIC_TAG,
                                "mpv_event=${if (eventId == MPV.mpvEvent.MPV_EVENT_FILE_LOADED) "FILE_LOADED" else "PLAYBACK_RESTART"} " +
                                    "attempt=${playbackDiagnostics.attempt} " +
                                    "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                                    "positionMs=${snapshot.positionMs} bufferedMs=${snapshot.bufferedPositionMs} " +
                                    "durationMs=${snapshot.durationMs}",
                            )
                            latestOnSnapshot.value(snapshot)
                            nowPlayingController?.syncPlayback(snapshot)
                        }
                    }
                    MPV.mpvEvent.MPV_EVENT_END_FILE -> {
                        playbackRestarted.set(false)
                        progressWatchdog.rebaseline()
                        val endDetails = sanitizeMpvEndFileDetails(
                            reason = data.nodeString("reason"),
                            fileError = data.nodeString("file_error"),
                        )
                        val capturedLogLine = listOfNotNull(
                            errorLog.logLine(),
                            synchronized(recentErrorLogs) { recentErrorLogs.toList() }
                                .joinToString("\n")
                                .takeIf { it.isNotBlank() },
                        ).joinToString("\n").ifBlank { null }
                        coroutineScope.launch(Dispatchers.Main.immediate) {
                            val snapshot = view.snapshot()
                            Log.w(
                                PLAYER_DIAGNOSTIC_TAG,
                                "mpv_event=END_FILE attempt=${playbackDiagnostics.attempt} " +
                                    "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                                    "positionMs=${snapshot.positionMs} bufferedMs=${snapshot.bufferedPositionMs} " +
                                    "durationMs=${snapshot.durationMs} eof=${snapshot.isEnded} " +
                                    "details=${endDetails.formatted()}",
                            )
                            InAppLogger.info("MPV/Android", "event=end-file")
                            if (endDetails.reason == "error") {
                                val safeFileError = endDetails.fileError
                                Log.e(
                                    PLAYER_DIAGNOSTIC_TAG,
                                    "mpv_error attempt=${playbackDiagnostics.attempt} " +
                                        "fileError=${diagnosticPlayerMessage(safeFileError)}",
                                )
                                val logLine = capturedLogLine
                                val httpCode = mpvHttpStatusCode(logLine)
                                if (startupErrorReported.get()) return@launch
                                if (view.tryRetryWithFallbackUserAgent(
                                        httpStatus = httpCode,
                                        playWhenReady = latestPlayWhenReady.value,
                                        resumePositionMs = snapshot.positionMs,
                                    )
                                ) {
                                    return@launch
                                }
                                if (!startupErrorReported.compareAndSet(false, true)) return@launch
                                latestOnSnapshot.value(snapshot)
                                nowPlayingController?.syncPlayback(snapshot)
                                view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
                                val codecContext = if (httpCode == null) {
                                    runCatching { view.codecContextLine(logLine.orEmpty()) }.getOrNull()
                                } else {
                                    null
                                }
                                latestOnError.value(
                                    mpvErrorMessage(
                                        fileError = safeFileError,
                                        logLine = logLine,
                                        codecContext = codecContext,
                                        fallback = getString(Res.string.player_unable_to_play_stream),
                                        httpExplanation = httpCode?.let { httpStatusExplanationText(it) }.orEmpty(),
                                        statusExplanation = if (httpCode == null) {
                                            mpvNonHttpExplanationText(safeFileError, logLine)
                                        } else {
                                            ""
                                        },
                                    ),
                                )
                            } else {
                                latestOnSnapshot.value(snapshot)
                                nowPlayingController?.syncPlayback(snapshot)
                                view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
                            }
                        }
                    }
                }
            }
        }
        val logObserver = object : MPV.LogObserver {
            override fun logMessage(prefix: String, level: Int, text: String) {
                val safeLog = sanitizeMpvLogMessage(prefix, text) ?: return
                if (safeLog.prefix == "af" || safeLog.prefix == "lavfi" ||
                    safeLog.prefix.startsWith("af/") || safeLog.message.contains("acompressor")
                ) {
                    InAppLogger.warn("Player/NightMode", "mpv ${safeLog.formatted()}")
                }
                Log.w(
                    PLAYER_DIAGNOSTIC_TAG,
                    "mpv_log level=$level prefix=${safeLog.prefix} message=${safeLog.message}",
                )
                errorLog.onLog(safeLog.prefix, level, safeLog.message)
                if (level <= MPV.mpvLogLevel.MPV_LOG_LEVEL_ERROR) {
                    synchronized(recentErrorLogs) {
                        recentErrorLogs.addLast(safeLog.formatted())
                        while (recentErrorLogs.size > MAX_RECENT_MPV_ERROR_LOGS) {
                            recentErrorLogs.removeFirst()
                        }
                    }
                }
            }
        }
        view.addObserver(observer)
        view.addLogObserver(logObserver)
        val fallbackSnapshotJob = coroutineScope.launch {
            positionSnapshotPump.runPeriodicFallback(250L)
        }
        val progressWatchdogJob = coroutineScope.launch {
            while (isActive) {
                delay(3_000L)
                val attempt = playbackDiagnostics.attempt
                val sampleTimeMs = SystemClock.elapsedRealtime()
                // Avoid waking the MPV dispatcher for idle, paused or seeking playback.
                // An ineligible sample still re-baselines the clock without consuming a stall window.
                if (!playbackRestarted.get() || mpvPaused.get() || mpvSeeking.get()) {
                    progressWatchdog.sample(
                        attempt = attempt,
                        nowMs = sampleTimeMs,
                        positionMs = 0L,
                        playbackSpeed = 1f,
                        eligible = false,
                    )
                    continue
                }
                val snapshot = runCatching { view.snapshot() }.getOrNull() ?: continue
                val report = progressWatchdog.sample(
                    attempt = attempt,
                    nowMs = sampleTimeMs,
                    positionMs = snapshot.positionMs,
                    playbackSpeed = snapshot.playbackSpeed,
                    eligible = !snapshot.isEnded,
                )
                if (report != null) {
                    Log.w(
                        PLAYER_DIAGNOSTIC_TAG,
                        "mpv_playback_progress_stall attempt=${report.attempt} " +
                            "elapsedMs=${report.elapsedMs} mediaProgressMs=${report.mediaProgressMs} " +
                            "expectedProgressMs=${report.expectedProgressMs} " +
                            "slowSamples=${report.consecutiveSlowSamples} diagnosticOnly=true",
                    )
                }
            }
        }
        onDispose {
            fallbackSnapshotJob.cancel()
            positionSnapshotPump.close()
            progressWatchdogJob.cancel()
            view.removeObserver(observer)
            view.removeLogObserver(logObserver)
        }
    }

    val pipActivity = context.findActivity()
    DisposableEffect(playerViewRef, pipActivity, audioFocus) {
        val view = playerViewRef ?: return@DisposableEffect onDispose {}
        val registration = pipActivity?.let { activity ->
            PlayerPictureInPictureManager.registerPausePlaybackCallback(activity) {
                audioFocus.onUserPause()
                view.setPaused(true)
            }
        }
        onDispose {
            registration?.let(PlayerPictureInPictureManager::unregisterPausePlaybackCallback)
        }
    }

    DisposableEffect(playerViewRef) {
        val view = playerViewRef ?: return@DisposableEffect onDispose {}
        onDispose {
            view.keepScreenOn = false
        }
    }

    LaunchedEffect(playerViewRef, sourceUrl, sourceAudioUrl, sanitizedSourceHeaders, clearKeys, externalSubtitles) {
        val view = playerViewRef ?: return@LaunchedEffect
        startupErrorReported.set(false)
        errorLog.clear()
        playbackDiagnostics.beginAttempt(SystemClock.elapsedRealtime())
        Log.i(
            PLAYER_DIAGNOSTIC_TAG,
            "mpv_prepare_begin attempt=${playbackDiagnostics.attempt} " +
                "source=${diagnosticPlaybackSource(sourceUrl)} audioSource=${!sourceAudioUrl.isNullOrBlank()}",
        )
        val snapshot = PlayerPlaybackSnapshot()
        latestOnSnapshot.value(snapshot)
        nowPlayingController?.syncPlayback(snapshot)
        try {
            view.loadSource(
                sourceUrl = sourceUrl,
                sourceAudioUrl = sourceAudioUrl,
                requestHeaders = sanitizedSourceHeaders,
                clearKeys = clearKeys,
                externalSubtitles = externalSubtitles,
                playWhenReady = latestPlayWhenReady.value,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            val message = diagnosticPlayerMessage(error.localizedMessage ?: error.message)
            Log.e(TAG, "Failed to prepare libmpv playback: $message")
            InAppLogger.error("MPV/Android", "Failed to prepare libmpv playback: $message")
            startupErrorReported.set(true)
            latestOnError.value(message.takeUnless { it == "none" } ?: "libmpv unavailable")
        }
    }

    val liveSelection by rememberAnimeSelection()
    val effectiveAnimeSelection = liveSelection.forContent(animeContent)
    LaunchedEffect(playerViewRef, effectiveAnimeSelection) {
        val view = playerViewRef ?: return@LaunchedEffect
        val paths = AnimeShaders.mpvShaderPaths(
            context = context,
            selection = effectiveAnimeSelection,
        )
        view.setAnimeShaderPaths(paths)
    }

    LaunchedEffect(playerViewRef, playWhenReady) {
        val view = playerViewRef ?: return@LaunchedEffect
        view.setPaused(!latestPlayWhenReady.value)
        val snapshot = view.snapshot()
        view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
        latestOnSnapshot.value(snapshot)
        nowPlayingController?.syncPlayback(snapshot)
    }

    LaunchedEffect(playerViewRef, resizeMode) {
        playerViewRef?.applyResizeMode(resizeMode)
    }

    LaunchedEffect(playerViewRef) {
        val view = playerViewRef ?: return@LaunchedEffect
        PlayerSettingsRepository.uiState
            .map { it.androidNightMode }
            .distinctUntilChanged()
            .collect { view.applyNightMode(it) }
    }

    LaunchedEffect(playerViewRef, sourceUrl, sourceAudioUrl, sanitizedSourceHeaders, externalSubtitles) {
        val view = playerViewRef ?: return@LaunchedEffect
        onControllerReady(
            autoSyncCoordinator.wrap( // AutoSync hook
                view.controller(
                    context,
                    nowPlayingController,
                    onRetry = { startupErrorReported.set(false) },
                    onUserPause = audioFocus::onUserPause,
                ),
                view::replaceExternalSubtitle,
            ),
        )
    }

    LaunchedEffect(playerViewRef) {
        val view = playerViewRef ?: return@LaunchedEffect
        var trackedAttemptId = view.currentStartupAttemptId()
        var counters = MpvStartupWatchdogPolicy.Counters()
        val cacheGrowth = MpvStartupWatchdogPolicy.CacheGrowth()
        while (isActive) {
            delay(MpvStartupWatchdogPolicy.POLL_INTERVAL_MS)
            val attemptId = view.currentStartupAttemptId()
            if (attemptId != trackedAttemptId) {
                trackedAttemptId = attemptId
                counters = MpvStartupWatchdogPolicy.Counters()
                cacheGrowth.reset()
            }
            val currentUrl = latestSourceUrl.value
            val enabled = !view.isFileLoaded() &&
                !startupErrorReported.get() &&
                latestPlayWhenReady.value &&
                isForeground.get() &&
                currentUrl.isNotBlank()
            val waitingForSurface = !view.isSurfaceReady()
            val idleActive = enabled && !waitingForSurface && view.isIdleActiveNow()
            val cacheProgressing = enabled && !waitingForSurface && !idleActive &&
                cacheGrowth.observe(view.demuxerCacheDurationSecNow())
            val limits = MpvStartupWatchdogPolicy.limitsFor(
                url = currentUrl,
                loopbackSession = isLoopbackPlaybackSource(currentUrl),
            )
            val step = MpvStartupWatchdogPolicy.step(
                MpvStartupWatchdogPolicy.Input(
                    enabled = enabled,
                    waitingForSurface = waitingForSurface,
                    idleActive = idleActive,
                    cacheProgressing = cacheProgressing,
                    counters = counters,
                    limits = limits,
                ),
            )
            counters = step.counters
            if (step.action != MpvStartupWatchdogPolicy.Action.Continue &&
                startupErrorReported.compareAndSet(false, true)
            ) {
                Log.e(
                    PLAYER_DIAGNOSTIC_TAG,
                    "mpv_startup_watchdog action=${step.action} attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)}",
                )
                view.abortStartupLoad()
                val logLine = errorLog.logLine()
                val httpCode = mpvHttpStatusCode(logLine)
                val message = when (step.action) {
                    MpvStartupWatchdogPolicy.Action.SurfaceTimeout ->
                        getString(Res.string.player_error_mpv_unavailable)
                    MpvStartupWatchdogPolicy.Action.IdleError -> mpvErrorMessage(
                        fileError = "loading failed",
                        logLine = logLine,
                        codecContext = null,
                        fallback = getString(Res.string.player_unable_to_play_stream),
                        httpExplanation = httpCode?.let { httpStatusExplanationText(it) }.orEmpty(),
                        statusExplanation = if (httpCode == null) {
                            mpvNonHttpExplanationText("loading failed", logLine)
                        } else {
                            ""
                        },
                    )
                    MpvStartupWatchdogPolicy.Action.StallTimeout,
                    MpvStartupWatchdogPolicy.Action.AbsoluteTimeout,
                    -> {
                        val timeoutTicks = if (step.action == MpvStartupWatchdogPolicy.Action.StallTimeout) {
                            limits.stallTicks
                        } else {
                            limits.absoluteTicks
                        }
                        val timeoutSec = ((timeoutTicks * MpvStartupWatchdogPolicy.POLL_INTERVAL_MS) / 1000L)
                            .toInt()
                            .coerceAtLeast(1)
                        val timeoutText = getString(Res.string.player_error_source_startup_timeout, timeoutSec)
                        if (logLine.isNullOrBlank()) {
                            timeoutText
                        } else {
                            mpvErrorMessage(
                                fileError = "loading failed",
                                logLine = logLine,
                                codecContext = null,
                                fallback = timeoutText,
                                httpExplanation = httpCode?.let { httpStatusExplanationText(it) }.orEmpty(),
                                statusExplanation = if (httpCode == null) timeoutText else "",
                            )
                        }
                    }
                    MpvStartupWatchdogPolicy.Action.Continue -> ""
                }
                if (message.isNotBlank()) latestOnError.value(message)
            }
        }
    }


    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                NuvioLibmpvView(
                    context = viewContext,
                    videoOutput = videoOutput,
                    initialRenderQuality = renderQuality,
                    initialUpscaler = upscaler,
                    initialDownscaler = downscaler,
                    initialChromaScaler = chromaScaler,
                    initialDebandEnabled = debandEnabled,
                    hardwareDecodingEnabled = hardwareDecodingEnabled,
                    yuv420pEnabled = yuv420pEnabled,
                    liveStream = liveStream,
                    onSurfaceError = { error ->
                        startupErrorReported.set(true)
                        val message = diagnosticPlayerMessage(error.localizedMessage ?: error.message)
                        latestOnError.value(message.takeUnless { it == "none" } ?: "libmpv unavailable")
                    },
                    animeShaderPaths = AnimeShaders.mpvShaderPaths(
                        context = viewContext,
                        selection = animeSelection,
                    ),
                ).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                    keepScreenOn = false
                    playerViewRef = this
                    coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            initialize(
                                configDir = viewContext.filesDir.path,
                                cacheDir = viewContext.cacheDir.path,
                            ) {
                                Utils.copyAssets(viewContext)
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            val safeMessage = diagnosticPlayerMessage(error.localizedMessage ?: error.message)
                            startupErrorReported.set(true)
                            Log.e(TAG, "Failed to initialize libmpv: $safeMessage")
                            InAppLogger.error("MPV/Android", "Failed to initialize libmpv: $safeMessage")
                            latestOnError.value(error.localizedMessage ?: "libmpv unavailable")
                        }
                    }
                }
            },
            update = { view ->
                playerViewRef = view
                view.setRenderQuality(renderQuality)
                view.setScalingFilters(upscaler, downscaler, chromaScaler)
                view.setDebandEnabled(debandEnabled)
                view.applyResizeMode(resizeMode)
            },
            onRelease = { view ->
                if (playerViewRef === view) playerViewRef = null
                view.releaseMpv()
            },
        )
        playerViewRef?.let { view ->
            StyledSubtitleOverlay(
                view.subtitleCues,
                view.subtitleStyle,
                videoAspectRatio = view.subtitleVideoAspectRatio,
                videoResizeMode = resizeMode,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

private class NuvioLibmpvView(
    context: Context,
    private val videoOutput: AndroidLibmpvVideoOutput,
    private val initialRenderQuality: AndroidLibmpvRenderQuality,
    private val initialUpscaler: AndroidLibmpvScalingFilter,
    private val initialDownscaler: AndroidLibmpvScalingFilter,
    private val initialChromaScaler: AndroidLibmpvScalingFilter,
    private val initialDebandEnabled: Boolean,
    private val hardwareDecodingEnabled: Boolean,
    private val yuv420pEnabled: Boolean,
    private val animeShaderPaths: List<String>,
    private val liveStream: Boolean,
    private val onSurfaceError: (Throwable) -> Unit,
) : MpvSurfaceView(context, videoOutput.mpvValue) {
    override fun onSurfaceFailure(error: Throwable) {
        onSurfaceError(error)
    }
    @Volatile
    private var activeAnimeShaderPaths = animeShaderPaths
    @Volatile
    private var activeRenderQuality = initialRenderQuality
    @Volatile
    private var requestedRenderQuality = initialRenderQuality
    @Volatile
    private var requestedUpscaler = initialUpscaler
    @Volatile
    private var requestedDownscaler = initialDownscaler
    @Volatile
    private var requestedChromaScaler = initialChromaScaler
    @Volatile
    private var activeDebandEnabled = initialDebandEnabled
    @Volatile
    private var requestedDebandEnabled = initialDebandEnabled

    fun setScalingFilters(
        upscaler: AndroidLibmpvScalingFilter,
        downscaler: AndroidLibmpvScalingFilter,
        chromaScaler: AndroidLibmpvScalingFilter,
    ) {
        if (
            upscaler == requestedUpscaler &&
            downscaler == requestedDownscaler &&
            chromaScaler == requestedChromaScaler
        ) return
        requestedUpscaler = upscaler
        requestedDownscaler = downscaler
        requestedChromaScaler = chromaScaler
        executeMpv {
            applyScalingFilters(activeRenderQuality, upscaler, downscaler, chromaScaler)
            InAppLogger.info(
                "MPV/Android",
                "scaling filters changed up=" + upscaler.name +
                    " down=" + downscaler.name + " chroma=" + chromaScaler.name,
            )
        }
    }

    private fun applyScalingFilters(
        quality: AndroidLibmpvRenderQuality,
        upscaler: AndroidLibmpvScalingFilter,
        downscaler: AndroidLibmpvScalingFilter,
        chromaScaler: AndroidLibmpvScalingFilter,
    ) {
        mpvScalingOptionValues(quality, upscaler, downscaler, chromaScaler).forEach { (option, value) ->
            mpv.setPropertyString("options/$option", value)
        }
    }

    fun setDebandEnabled(enabled: Boolean) {
        if (enabled == requestedDebandEnabled) return
        requestedDebandEnabled = enabled
        executeMpv {
            if (activeDebandEnabled != enabled) {
                mpv.setPropertyBoolean("options/deband", enabled)
                activeDebandEnabled = enabled
                InAppLogger.info("MPV/Android", "deband changed enabled=$enabled")
            }
        }
    }

    fun setRenderQuality(quality: AndroidLibmpvRenderQuality) {
        if (quality == requestedRenderQuality) return
        requestedRenderQuality = quality
        executeMpv {
            mpvRenderProfileTransition(activeRenderQuality, quality).forEach { action ->
                if (action.restore) {
                    mpv.command("apply-profile", action.profileName, "restore")
                } else {
                    mpv.command("apply-profile", action.profileName)
                }
            }
            // Keep the independent user deband choice stable if a future built-in profile changes it.
            val debandAfterProfile = requestedDebandEnabled
            mpv.setPropertyBoolean("options/deband", debandAfterProfile)
            activeDebandEnabled = debandAfterProfile
            applyScalingFilters(quality, requestedUpscaler, requestedDownscaler, requestedChromaScaler)
            activeRenderQuality = quality
            InAppLogger.info("MPV/Android", "render quality changed to=${quality.name}")
        }
    }

    fun setAnimeShaderPaths(paths: List<String>) {
        if (paths == activeAnimeShaderPaths) return
        activeAnimeShaderPaths = paths
        InAppLogger.info(
            "MPV/Android",
            "anime shaders updated live: ${paths.joinToString(",") { it.substringAfterLast('/') }.ifEmpty { "none" }}",
        )
        executeMpv {
            mpv.setPropertyString("glsl-shaders", paths.joinToString(":"))
        }
    }
    private var currentSourceUrl: String? = null
    private var currentSourceAudioUrl: String? = null
    private var originalRequestHeaders: Map<String, String> = emptyMap()
    private var currentRequestHeaders: Map<String, String> = emptyMap()
    private var currentClearKeys: String? = null
    private var fallbackUserAgentRetried: Boolean = false
    private var startedWithCachedFallbackUa: Boolean = false
    private var currentExternalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle> = emptyList()
    @Volatile
    private var latestSnapshot = PlayerPlaybackSnapshot()

    val subtitleVideoAspectRatio: Float
        get() = latestSnapshot.let { snapshot ->
            if (snapshot.videoWidth > 0 && snapshot.videoHeight > 0) {
                snapshot.videoWidth.toFloat() / snapshot.videoHeight.toFloat()
            } else {
                0f
            }
        }

    @Volatile
    private var libmpvVolumeLevel = 1f
    /** mpv has opened the current file and read its tracks. */
    @Volatile
    private var fileLoaded = false
    private val startupAttemptId = AtomicInteger(0)
    @Volatile
    private var startupIdleActive = true
    @Volatile
    private var startupDemuxerCacheDurationSec = 0.0
    @Volatile
    private var latestAudioTracks: List<LibmpvTrack> = emptyList()
    @Volatile
    private var latestSubtitleTracks: List<LibmpvTrack> = emptyList()

    var subtitleCues by mutableStateOf(StyledSubtitleCues())
        private set
    var subtitleStyle by mutableStateOf(SubtitleStyleState.DEFAULT)
        private set
    private var appliedSubtitleStyle = SubtitleStyleState.DEFAULT
    private var styledSubtitleVisible = false
    private var appliedAssOverride: String? = null
    private var appliedAssScale = 1.0
    private var appliedSubPos: Int? = null
    private var appliedResizeMode = PlayerResizeMode.Fit
    private var appliedVideoZoomScale = 1f
    private var appliedAssForceMargins: Boolean? = null

    private fun applyAssForceMarginsLocked() {
        val forceMargins = resolveMpvAssForceMargins(appliedResizeMode, appliedVideoZoomScale)
        if (appliedAssForceMargins != forceMargins) {
            mpv.setPropertyString("sub-ass-force-margins", if (forceMargins) "yes" else "no")
            appliedAssForceMargins = forceMargins
        }
    }

    fun updateSurfaceFrameRateHint() = executeMpv {
        val mediaFrameRate = mpv.getPropertyDouble("current-tracks/video/demux-fps") ?: 0.0
        val playbackSpeed = mpv.getPropertyDouble("speed") ?: 1.0
        val durationSeconds = mpv.getPropertyDouble("duration") ?: 0.0
        val isPaused = mpv.getPropertyBoolean("pause") ?: true
        val isEnded = mpv.getPropertyBoolean("eof-reached") ?: false
        updateMpvSurfaceFrameRateHint(
            mediaFrameRate = mediaFrameRate,
            playbackSpeed = playbackSpeed,
            durationSeconds = durationSeconds,
            isPlaying = !isPaused && !isEnded,
            liveStream = liveStream,
        )
    }

    fun updateStyledSubtitle() {
        executeMpv {
            val codec = mpv.getPropertyString("current-tracks/sub/codec").orEmpty()
            val style = appliedSubtitleStyle
            val assOverride = SubtitleRendering.assOverride(codec, style.appearance.customizeAss, style.assScale)
            if (appliedAssOverride != assOverride) {
                mpv.setPropertyString("sub-ass-override", assOverride)
                appliedAssOverride = assOverride
            }
            val scale = if (assOverride == "scale") style.assScale else 1.0
            if (appliedAssScale != scale) {
                mpv.setPropertyDouble("sub-scale", scale)
                appliedAssScale = scale
            }
            val subPos = if (assOverride == "scale") 100 else (100 - style.bottomOffset / 10).coerceIn(0, 100)
            if (appliedSubPos != subPos) {
                mpv.setPropertyInt("sub-pos", subPos)
                appliedSubPos = subPos
            }
            val styled = style.usesStyledOverlay && SubtitleRendering.supportsTextOverlay(codec)
            if (styled != styledSubtitleVisible) {
                mpv.setPropertyBoolean("sub-visibility", !styled)
                styledSubtitleVisible = styled
            }
            val text = if (styled) {
                mpv.getPropertyString("sub-text/ass") ?: mpv.getPropertyString("sub-text").orEmpty()
            } else {
                ""
            }
            val cues = parseMpvSubtitleText(text)
            post {
                if (!released.get()) {
                    subtitleCues = cues
                    subtitleStyle = style
                }
            }
        }
    }

    override fun initOptions() {
        InAppLogger.info(
            "MPV/Android",
            "Initializing libmpv vo=${videoOutput.mpvValue} hwdec=${if (hardwareDecodingEnabled) "auto" else "no"} yuv420p=$yuv420pEnabled " +
                "renderQuality=${initialRenderQuality.name} deband=$initialDebandEnabled " +
                "filmGrain=${mpvFilmGrainMode(videoOutput)} " +
                "animeShaders=${animeShaderPaths.joinToString(",") { it.substringAfterLast('/') }.ifEmpty { "none" }}",
        )
        // Runtime profiles are destructive; save their previous values so quality changes can restore them.
        mpv.setOptionString("profile-restore", "copy").logIfMpvError("profile-restore")
        initialRenderQuality.profileName?.let { mpv.command("apply-profile", it) }
        mpv.setOptionString("deband", if (initialDebandEnabled) "yes" else "no").logIfMpvError("deband")
        mpvScalingOptionValues(initialRenderQuality, initialUpscaler, initialDownscaler, initialChromaScaler)
            .forEach { (option, value) -> mpv.setOptionString(option, value).logIfMpvError(option) }
        mpv.setOptionString("hwdec", if (hardwareDecodingEnabled) "auto" else "no")
        if (yuv420pEnabled) {
            mpv.setOptionString("vf", "format=yuv420p")
        }
        mpv.setOptionString("msg-level", "all=warn")
        mpv.setOptionString("user-agent", PlayerPlaybackNetworking.DEFAULT_USER_AGENT)
        // Android has no youtube-dl, so mpv's fallback to it can only fail and bury the real error.
        mpv.setOptionString("ytdl", "no").logIfMpvError("ytdl")
        mpv.setOptionString("tls-verify", "yes")
        mpv.setOptionString("tls-ca-file", "${context.filesDir.path}/cacert.pem")
        mpv.setOptionString("demuxer-lavf-o", "protocol_whitelist=[file,crypto,data,http,https,tcp,tls]").logIfMpvError("demuxer-lavf-o")
        mpv.setOptionString("demuxer-max-bytes", "${libmpvCacheBytes()}").logIfMpvError("demuxer-max-bytes")
        mpv.setOptionString("demuxer-max-back-bytes", "${libmpvCacheBytes()}").logIfMpvError("demuxer-max-back-bytes")
        // Room above 100% for the player's amplification (+10 dB is about 316%).
        mpv.setOptionString("volume-max", "$LIBMPV_MAX_VOLUME_PERCENT").logIfMpvError("volume-max")
        mpv.setOptionString("vd-lavc-film-grain", mpvFilmGrainMode(videoOutput))
            .logIfMpvError("vd-lavc-film-grain")
        mpv.setOptionString("sub-ass-override", "no")
        if (animeShaderPaths.isNotEmpty()) {
            mpv.setOptionString("glsl-shaders", animeShaderPaths.joinToString(":")).logIfMpvError("glsl-shaders")
        }
        mpv.setPropertyBoolean("keep-open", true)
        mpv.setPropertyBoolean("input-default-bindings", true)
        mpv.setPropertyBoolean("audio-fallback-to-null", true)
    }

    override fun observeProperties() {
        val props = mapOf(
            "pause" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "paused-for-cache" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "core-idle" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "eof-reached" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "seeking" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "cache-buffering-state" to MPV.mpvFormat.MPV_FORMAT_INT64,
            "duration" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "time-pos" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "demuxer-cache-time" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "speed" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "current-tracks/video/demux-fps" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "video-params/w" to MPV.mpvFormat.MPV_FORMAT_INT64,
            "video-params/h" to MPV.mpvFormat.MPV_FORMAT_INT64,
            "video-out-params/w" to MPV.mpvFormat.MPV_FORMAT_INT64,
            "video-out-params/h" to MPV.mpvFormat.MPV_FORMAT_INT64,
            "track-list" to MPV.mpvFormat.MPV_FORMAT_NODE,
            "video-codec" to MPV.mpvFormat.MPV_FORMAT_STRING,
            "audio-codec" to MPV.mpvFormat.MPV_FORMAT_STRING,
            "hwdec-current" to MPV.mpvFormat.MPV_FORMAT_STRING,
            "video-params" to MPV.mpvFormat.MPV_FORMAT_NODE,
            "audio-params" to MPV.mpvFormat.MPV_FORMAT_NODE,
            "sid" to MPV.mpvFormat.MPV_FORMAT_INT64,
            "sub-text" to MPV.mpvFormat.MPV_FORMAT_STRING,
        )
        props.forEach { (name, format) -> mpv.observeProperty(name, format) }
    }

    suspend fun loadSource(
        sourceUrl: String,
        sourceAudioUrl: String?,
        requestHeaders: Map<String, String>,
        clearKeys: String?,
        externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
        playWhenReady: Boolean,
    ) {
        surfaceReady.await()
        withContext(mpvDispatcher) {
            withSurfaceLifecycleLock {
                if (!released.get()) {
                    val sameSource =
                        currentSourceUrl == sourceUrl &&
                            currentSourceAudioUrl == sourceAudioUrl &&
                            originalRequestHeaders == requestHeaders &&
                            currentClearKeys == clearKeys &&
                            currentExternalSubtitles == externalSubtitles
                    currentSourceUrl = sourceUrl
                    currentSourceAudioUrl = sourceAudioUrl
                    originalRequestHeaders = requestHeaders
                    currentClearKeys = clearKeys
                    currentExternalSubtitles = externalSubtitles
                    if (!sameSource) {
                        InAppLogger.info(
                            "MPV/Android",
                            "loadfile url=${sourceUrl.redactedPlaybackUrlForLogs()} audio=${!sourceAudioUrl.isNullOrBlank()} subtitles=${externalSubtitles.size} playWhenReady=$playWhenReady",
                        )
                        val effectiveHeaders = PlayerPlaybackNetworking.resolvePlaybackHeadersForUrl(sourceUrl, requestHeaders)
                        currentRequestHeaders = effectiveHeaders
                        startedWithCachedFallbackUa = effectiveHeaders != requestHeaders
                        fallbackUserAgentRetried = false
                        loadCurrentSourceNow(playWhenReady = playWhenReady)
                    } else {
                        applyRequestHeadersNow(currentRequestHeaders)
                        setPausedNow(!playWhenReady)
                    }
                }
            }
        }
    }

    suspend fun codecContextLine(logLine: String): String? = withContext(mpvDispatcher) {
        if (released.get()) null else mpvCodecContextLine(mpv, logLine)
    }

    suspend fun tryRetryWithFallbackUserAgent(
        httpStatus: Int?,
        playWhenReady: Boolean,
        resumePositionMs: Long = 0L,
    ): Boolean {
        if (released.get()) return false
        return withContext(mpvDispatcher) {
            if (released.get()) return@withContext false
            val sourceUrl = currentSourceUrl ?: return@withContext false
            val decision = PlayerPlaybackNetworking.mpvRetryDecision(
                httpStatus = httpStatus,
                sourceUrl = sourceUrl,
                originalHeaders = originalRequestHeaders,
                currentHeaders = currentRequestHeaders,
                startedWithCachedFallbackUa = startedWithCachedFallbackUa,
                alreadyRetried = fallbackUserAgentRetried,
            ) ?: return@withContext false
            if (decision.forgetCachedHost) {
                PlayerPlaybackNetworking.forgetFallbackUserAgentHost(sourceUrl)
                startedWithCachedFallbackUa = false
                Log.w(PLAYER_DIAGNOSTIC_TAG, "mpv_ua_cache_evict httpStatus=$httpStatus")
            } else {
                Log.w(PLAYER_DIAGNOSTIC_TAG, "mpv_ua_fallback_retry httpStatus=$httpStatus")
            }
            fallbackUserAgentRetried = true
            currentRequestHeaders = decision.headers
            loadCurrentSourceNow(playWhenReady = playWhenReady, resumePositionMs = resumePositionMs)
            true
        }
    }

    private fun loadCurrentSourceNow(playWhenReady: Boolean, resumePositionMs: Long = 0L) {
        val sourceUrl = currentSourceUrl ?: return
        startupAttemptId.incrementAndGet()
        startupIdleActive = true
        startupDemuxerCacheDurationSec = 0.0
        applyRequestHeadersNow(currentRequestHeaders)
        // Set or clear this global option before every file so keys cannot leak to the next stream.
        mpv.setPropertyString("demuxer-lavf-o", playbackLavfOptions(currentClearKeys))
        setPausedNow(!playWhenReady)
        mpv.setPropertyString("aid", "auto")
        fileLoaded = false
        if (resumePositionMs > 0L) {
            val startOption = "start=+" + (resumePositionMs / 1000.0).toString()
            mpv.command("loadfile", sourceUrl.toMpvSource(), "replace", "-1", startOption)
        } else {
            mpv.command("loadfile", sourceUrl.toMpvSource(), "replace")
        }
        currentSourceAudioUrl?.takeIf { it.isNotBlank() }?.let { sourceAudioUrl ->
            mpv.command("audio-add", sourceAudioUrl.toMpvSource(), "auto")
        }
        setPausedNow(!playWhenReady)
    }

    fun onFileStarted() {
        fileLoaded = false
        startupAttemptId.incrementAndGet()
        startupIdleActive = false
        startupDemuxerCacheDurationSec = 0.0
    }

    fun currentStartupAttemptId(): Int = startupAttemptId.get()

    fun isSurfaceReady(): Boolean = surfaceReady.isCompleted()

    fun isFileLoaded(): Boolean = fileLoaded

    fun isIdleActiveNow(): Boolean = startupIdleActive

    fun demuxerCacheDurationSecNow(): Double = startupDemuxerCacheDurationSec

    fun updateStartupIdleActive(value: Boolean) {
        startupIdleActive = value
    }

    fun updateStartupCacheDuration(value: Double) {
        startupDemuxerCacheDurationSec = value.coerceAtLeast(0.0)
    }

    fun abortStartupLoad() {
        executeMpv { mpv.command("stop") }
    }

    fun onFileLoaded() {
        fileLoaded = true
        executeMpv {
            val sourceUrl = currentSourceUrl
            if (sourceUrl != null &&
                fallbackUserAgentRetried &&
                !PlayerPlaybackNetworking.isBrowserUserAgent(
                    PlayerPlaybackNetworking.effectiveUserAgent(currentRequestHeaders),
                )
            ) {
                PlayerPlaybackNetworking.rememberFallbackUserAgentHost(sourceUrl)
            }
        }
    }

    fun attachStartupSubtitles() {
        executeMpv {
            currentExternalSubtitles.forEachIndexed { index, subtitle ->
                val flag = if (index == 0) "auto" else "cached"
                mpv.command("sub-add", subtitle.url.toMpvSource(), flag, subtitle.name ?: subtitle.language, subtitle.language)
            }
        }
    }

    private fun String.toMpvSource(): String =
        if (!startsWith("file:", ignoreCase = true)) {
            this
        } else {
            runCatching { File(URI(this)).absolutePath }.getOrDefault(this)
        }

    fun setPaused(paused: Boolean) {
        executeMpv { setPausedNow(paused) }
    }

    fun seekToMs(positionMs: Long) {
        executeMpv {
            mpv.command("seek", (positionMs.coerceAtLeast(0L) / 1000.0).toString(), "absolute")
        }
    }

    /** mpv lists the chapters of the loaded file itself. */
    suspend fun readChapters(): List<PlayerChapter> {
        if (released.get()) return emptyList()
        return runCatching {
            withContext(mpvDispatcher) {
                if (released.get()) return@withContext emptyList()
                val count = mpv.getPropertyInt("chapter-list/count") ?: 0
                (0 until count).mapNotNull { i ->
                    val seconds = mpv.getPropertyDouble("chapter-list/$i/time") ?: return@mapNotNull null
                    PlayerChapter(
                        startMs = (seconds * 1000.0).toLong(),
                        title = mpv.getPropertyString("chapter-list/$i/title")?.trim()?.takeIf { it.isNotBlank() },
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun snapshot(): PlayerPlaybackSnapshot {
        if (released.get()) return latestSnapshot
        return withContext(mpvDispatcher) {
            if (released.get()) {
                latestSnapshot
            } else {
                runCatching { readSnapshotNow() }
                    .onSuccess { latestSnapshot = it }
                    .getOrDefault(latestSnapshot)
            }
        }
    }

    suspend fun mediaInfo(): PlayerMediaInfo {
        if (released.get()) return PlayerMediaInfo()
        return withContext(mpvDispatcher) {
            if (released.get()) {
                PlayerMediaInfo()
            } else {
                runCatching { mpvMediaInfo(mpv::getPropertyString) }.getOrDefault(PlayerMediaInfo())
            }
        }
    }

    @Volatile
    private var cacheSpeedBytesPerSecond: Long? = null

    private var cachedChapters: List<PlayerChapter> = emptyList()
    private var cachedChaptersKey: String? = null

    private fun readSnapshotNow(): PlayerPlaybackSnapshot {
        val paused = mpv.getPropertyBoolean("pause") ?: true
        val pausedForCache = mpv.getPropertyBoolean("paused-for-cache") ?: false
        val idle = mpv.getPropertyBoolean("core-idle") ?: false
        val ended = mpv.getPropertyBoolean("eof-reached") ?: false
        val seeking = mpv.getPropertyBoolean("seeking") ?: false
        val cacheBufferingState = mpv.getPropertyInt("cache-buffering-state")
        cacheSpeedBytesPerSecond = mpv.getPropertyInt("cache-speed")
            ?.takeIf { it >= 0 }
            ?.toLong()
        val durationMs = mpv.getPropertyDouble("duration").toMillis()
        val positionMs = mpv.getPropertyDouble("time-pos")
            ?.let { timePos ->
                mpvPlaybackPositionSec(
                    timePosSec = timePos,
                    audioPtsSec = mpv.getPropertyDouble("audio-pts"),
                    seeking = seeking,
                    audioDelaySec = mpv.getPropertyDouble("audio-delay") ?: 0.0,
                )
            }
            .toMillis()
        val cachePositionMs = mpv.getPropertyDouble("demuxer-cache-time").toMillis()
        val isCacheBuffering = cacheBufferingState != null && cacheBufferingState in 0 until 100
        val isLoading = pausedForCache ||
            (!paused && !ended && (seeking || isCacheBuffering || (idle && durationMs <= 0L)))
        val videoWidth = mpv.getPropertyInt("video-out-params/dw")
            ?: mpv.getPropertyInt("video-params/dw")
            ?: 0
        val videoHeight = mpv.getPropertyInt("video-out-params/dh")
            ?: mpv.getPropertyInt("video-params/dh")
            ?: 0
        return PlayerPlaybackSnapshot(
            isLoading = isLoading,
            isOpening = !fileLoaded,
            isPlaying = !paused && !isLoading && !idle && !ended,
            isEnded = ended,
            durationMs = durationMs,
            positionMs = positionMs,
            bufferedPositionMs = maxOf(positionMs, cachePositionMs),
            playbackSpeed = (mpv.getPropertyDouble("speed") ?: 1.0).toFloat(),
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            mediaInfoJson = buildLibmpvMediaInfoJson(),
            chapters = chaptersFor(durationMs),
            animeEnhancement = AnimeShaders.mpvStatus(
                context = context,
                shaderPaths = activeAnimeShaderPaths,
                videoWidth = mpv.getPropertyInt("video-params/w") ?: 0,
                videoHeight = mpv.getPropertyInt("video-params/h") ?: 0,
                outputWidth = mpv.getPropertyInt("osd-width") ?: width,
                outputHeight = mpv.getPropertyInt("osd-height") ?: height,
            ),
        )
    }

    private fun chaptersFor(durationMs: Long): List<PlayerChapter> {
        if (durationMs <= 0L) return emptyList()
        val key = "$currentSourceUrl|$durationMs"
        if (key != cachedChaptersKey) {
            cachedChaptersKey = key
            cachedChapters = runCatching { PlayerChapters.normalize(mpvChapters(mpv::getPropertyString)) }.getOrDefault(emptyList())
        }
        return cachedChapters
    }


    private fun buildLibmpvMediaInfoJson(): String {
        return try {
            val nodes = mpv.getPropertyNode("track-list")?.asArray()?.toList().orEmpty()
            var videoCodec = mpv.getPropertyString("video-codec").orEmpty()
            var videoDecoder = ""
            var dvProfile = ""
            var codecProfile = ""
            val filename = currentSourceUrl?.substringBefore('?')?.substringAfterLast('/').orEmpty()
            val gamma = mpv.getPropertyString("video-params/gamma").orEmpty()
            val primaries = mpv.getPropertyString("video-params/primaries").orEmpty()
            val colorMatrix = mpv.getPropertyString("video-params/colormatrix").orEmpty()
            val colorLevels = mpv.getPropertyString("video-params/colorlevels").orEmpty()
            val colorRange = mpvPlaybackColorRange(colorLevels).orEmpty()
            val outputColorLevels = mpv.getPropertyString("video-out-params/colorlevels").orEmpty()
            val outputColorRange = mpvPlaybackColorRange(outputColorLevels).orEmpty()
            val outputPrimaries = mpv.getPropertyString("video-out-params/primaries").orEmpty()
            val outputGamma = mpv.getPropertyString("video-out-params/gamma").orEmpty()
            val outputColorMatrix = mpv.getPropertyString("video-out-params/colormatrix").orEmpty()
            val outputVideoWidth = mpv.getPropertyInt("video-out-params/w") ?: 0
            val outputVideoHeight = mpv.getPropertyInt("video-out-params/h") ?: 0
            val pixelFormat = mpv.getPropertyString("video-out-params/pixelformat").orEmpty()
            val sourcePixelFormat = mpv.getPropertyString("video-params/pixelformat").orEmpty()
            val bitDepth = mpvBitDepth(sourcePixelFormat) ?: 0
            val outputBitDepth = mpvBitDepth(pixelFormat) ?: 0
            val videoWidth = mpv.getPropertyInt("video-params/w") ?: 0
            val videoHeight = mpv.getPropertyInt("video-params/h") ?: 0
            val fps = mpv.getPropertyDouble("container-fps") ?: 0.0
            val estimatedOutputFps = mpvPlaybackEstimatedFps(mpv.getPropertyDouble("estimated-vf-fps")) ?: 0.0
            val hwdecCurrent = mpv.getPropertyString("hwdec-current").orEmpty()
            val decoderFrameDrops = mpv.getPropertyLong("decoder-frame-drop-count")?.takeIf { it >= 0L }
            val outputFrameDrops = mpv.getPropertyLong("frame-drop-count")?.takeIf { it >= 0L }
            val delayedFrameCount = mpv.getPropertyLong("vo-delayed-frame-count")?.takeIf { it >= 0L }
            val mistimedFrameCount = mpv.getPropertyLong("mistimed-frame-count")?.takeIf { it >= 0L }
            val estimatedFrameNumber = mpv.getPropertyLong("estimated-frame-number")?.takeIf { it >= 0L }
            val avSyncMs = mpv.getPropertyDouble("avsync")?.takeIf { it.isFinite() }?.times(1_000.0)
            val displayFps = mpv.getPropertyDouble("display-fps")?.takeIf { it.isFinite() && it > 0.0 }
            val estimatedDisplayFps = mpv.getPropertyDouble("estimated-display-fps")
                ?.takeIf { it.isFinite() && it > 0.0 }
            val presentationDelayMs = mpv.getPropertyDouble("vo-presentation-delay")
                ?.takeIf { it.isFinite() }
                ?.times(1_000.0)

            for (node in nodes) {
                if (node.nodeString("type") == "video" && node.nodeBoolean("selected") != false) {
                    videoCodec = node.nodeString("codec") ?: videoCodec
                    videoDecoder = node.nodeString("decoder-desc").orEmpty()
                    dvProfile = node.nodeString("dolby-vision-profile")
                        ?: node.nodeString("dv_profile")
                        ?: ""
                    codecProfile = node.nodeString("codec-profile").orEmpty()
                    break
                }
            }

            val hdrFormat = mpvPlaybackHdrFormat(
                dvProfile = dvProfile,
                videoCodec = videoCodec,
                videoDecoder = videoDecoder,
                codecProfile = codecProfile,
                gamma = gamma,
                colorMatrix = colorMatrix,
            )

            var audioCodec = mpv.getPropertyString("audio-codec").orEmpty()
            var audioDecoder = ""
            var audioChannels = ""
            var audioSampleRate = ""
            var audioLang = ""
            for (node in nodes) {
                if (node.nodeString("type") == "audio" && node.nodeBoolean("selected") == true) {
                    audioCodec = node.nodeString("codec") ?: audioCodec
                    audioDecoder = node.nodeString("decoder-desc").orEmpty()
                    val channelCount = node.nodeInt("demux-channel-count") ?: 0
                    audioChannels = if (channelCount > 0) channelCount.toString() else ""
                    val sampleRate = node.nodeInt("demux-samplerate") ?: 0
                    audioSampleRate = if (sampleRate > 0) sampleRate.toString() else ""
                    audioLang = node.nodeString("lang").orEmpty()
                    break
                }
            }

            val videoBitrate = mpv.getPropertyDouble("video-bitrate") ?: 0.0
            val audioBitrate = mpv.getPropertyDouble("audio-bitrate") ?: 0.0
            val videoBitrateKbps = if (videoBitrate.isFinite() && videoBitrate > 0) (videoBitrate / 1000.0).toInt() else 0
            val audioBitrateKbps = if (audioBitrate.isFinite() && audioBitrate > 0) (audioBitrate / 1000.0).toInt() else 0

            buildString {
                append('{')
                appendJsonString("engine", "libmpv")
                append(',')
                appendJsonString("filename", filename)
                append(',')
                appendJsonString("videoCodec", videoCodec)
                append(',')
                appendJsonString("videoDecoder", videoDecoder)
                append(',')
                appendJsonString("dvProfile", dvProfile)
                append(',')
                appendJsonString("codecProfile", codecProfile)
                append(',')
                appendJsonString("hdrFormat", hdrFormat)
                append(',')
                appendJsonString("gamma", gamma)
                append(',')
                appendJsonString("primaries", primaries)
                append(',')
                appendJsonString("colorLevels", colorLevels)
                append(',')
                appendJsonString("colorRange", colorRange)
                append(',')
                appendJsonString("colorMatrix", colorMatrix)
                append(',')
                appendJsonString("sourcePixelFormat", sourcePixelFormat)
                append(',')
                appendJsonString("pixelFormat", pixelFormat)
                append(',')
                appendJsonString("outputColorRange", outputColorRange)
                append(',')
                appendJsonString("outputPrimaries", outputPrimaries)
                append(',')
                appendJsonString("outputGamma", outputGamma)
                append(',')
                appendJsonString("outputColorMatrix", outputColorMatrix)
                append(',')
                append("\"videoWidth\":").append(videoWidth).append(',')
                append("\"videoHeight\":").append(videoHeight).append(',')
                append("\"outputVideoWidth\":").append(outputVideoWidth).append(',')
                append("\"outputVideoHeight\":").append(outputVideoHeight).append(',')
                append("\"bitDepth\":").append(bitDepth).append(',')
                append("\"outputBitDepth\":").append(outputBitDepth).append(',')
                append("\"fps\":").append(if (fps.isFinite()) fps else 0.0).append(',')
                append("\"estimatedOutputFps\":").append(estimatedOutputFps).append(',')
                appendJsonString("hwdecCurrent", hwdecCurrent)
                append(',')
                append("\"decoderFrameDrops\":").append(decoderFrameDrops ?: -1L).append(',')
                append("\"outputFrameDrops\":").append(outputFrameDrops ?: -1L).append(',')
                append("\"delayedFrameCount\":").append(delayedFrameCount ?: -1L).append(',')
                append("\"mistimedFrameCount\":").append(mistimedFrameCount ?: -1L).append(',')
                append("\"estimatedFrameNumber\":").append(estimatedFrameNumber ?: -1L).append(',')
                append("\"avSyncMs\":").append(avSyncMs?.toString() ?: "null").append(',')
                append("\"displayFps\":").append(displayFps?.toString() ?: "null").append(',')
                append("\"estimatedDisplayFps\":").append(estimatedDisplayFps?.toString() ?: "null").append(',')
                append("\"presentationDelayMs\":").append(presentationDelayMs?.toString() ?: "null").append(',')
                appendJsonString("audioCodec", audioCodec)
                append(',')
                appendJsonString("audioDecoder", audioDecoder)
                append(',')
                appendJsonString("audioChannels", audioChannels)
                append(',')
                appendJsonString("audioSampleRate", audioSampleRate)
                append(',')
                appendJsonString("audioLang", audioLang)
                append(',')
                append("\"videoBitrateKbps\":").append(videoBitrateKbps).append(',')
                append("\"audioBitrateKbps\":").append(audioBitrateKbps)
                append('}')
            }
        } catch (error: Throwable) {
            InAppLogger.warn("MPV/Android", "Failed to build playback info: ${diagnosticThrowableChain(error)}")
            "{}"
        }
    }

    suspend fun playbackDiagnosticsForLogs(): String {
        if (released.get()) return "released"
        return withContext(mpvDispatcher) {
            if (released.get()) {
                "released"
            } else {
                runCatching {
                    buildString {
                        append("videoCodec=")
                        append(mpv.getPropertyString("video-codec") ?: "unknown")
                        append(" audioCodec=")
                        append(mpv.getPropertyString("audio-codec") ?: "unknown")
                        append(" hwdec=")
                        append(mpv.getPropertyString("hwdec-current") ?: "unknown")
                        append(" decoderDrops=")
                        append(mpv.getPropertyLong("decoder-frame-drop-count") ?: -1L)
                        append(" outputDrops=")
                        append(mpv.getPropertyLong("frame-drop-count") ?: -1L)
                        append(" delayedFrames=")
                        append(mpv.getPropertyLong("vo-delayed-frame-count") ?: -1L)
                        append(" mistimedFrames=")
                        append(mpv.getPropertyLong("mistimed-frame-count") ?: -1L)
                        append(" avSync=")
                        append(mpv.getPropertyDouble("avsync") ?: Double.NaN)
                        append(" videoParams=")
                        append(mpv.getPropertyNode("video-params")?.toMpvNodeSummary() ?: "unknown")
                        append(" audioParams=")
                        append(mpv.getPropertyNode("audio-params")?.toMpvNodeSummary() ?: "unknown")
                    }
                }.getOrDefault("unavailable")
            }
        }
    }

    fun applyNightMode(mode: NightMode) {
        executeMpv {
            runCatching { mpv.command("af", "remove", PlayerNightMode.MPV_FILTER_LABEL) }
            val filter = PlayerNightMode.androidMpvFilter(mode)
            if (filter != null) {
                mpv.command("af", "add", filter)
            }
            val installed = runCatching { mpv.getPropertyString("af") }.getOrNull()?.contains(PlayerNightMode.MPV_FILTER_LABEL) == true
            InAppLogger.info("Player/NightMode", "libmpv night mode=$mode filterInstalled=$installed")
            if (filter != null && !installed) {
                InAppLogger.warn("Player/NightMode", "libmpv did not keep the night mode filter; acompressor may be missing from its FFmpeg build")
            }
        }
    }

    fun applyResizeMode(resizeMode: PlayerResizeMode) {
        executeMpv {
            appliedResizeMode = resizeMode
            when (resizeMode) {
                PlayerResizeMode.Fit -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyDouble("panscan", 0.0)
                    mpv.setPropertyString("video-aspect-override", "no")
                }
                PlayerResizeMode.Fill -> {
                    mpv.setPropertyString("keepaspect", "no")
                    mpv.setPropertyDouble("panscan", 0.0)
                    mpv.setPropertyString("video-aspect-override", "no")
                }
                PlayerResizeMode.Zoom -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyDouble("panscan", 1.0)
                    mpv.setPropertyString("video-aspect-override", "no")
                }
            }
            applyAssForceMarginsLocked()
        }
    }

    fun seekByMs(offsetMs: Long) {
        executeMpv {
            mpv.command("seek", (offsetMs / 1000.0).toString(), "relative")
        }
    }

    fun controller(
        context: Context,
        nowPlayingController: AndroidPlayerNowPlayingController?,
        onRetry: () -> Unit = {},
        onUserPause: () -> Unit = {},
    ): PlayerEngineController =
        object : PlayerEngineController {
            override val playbackEngine = AndroidPlaybackEngine.Libmpv

            override fun networkSpeedBytesPerSecond(): Long? = cacheSpeedBytesPerSecond

            private var lastAppliedVolume: Float? = null
            private var lastLoggedAudioTracks: String? = null
            private var lastLoggedSubtitleTracks: String? = null

            override fun play() {
                InAppLogger.debug("MPV/Android", "control play positionMs=${latestSnapshot.positionMs}")
                setPaused(false)
            }

            override fun pause() {
                InAppLogger.debug("MPV/Android", "control pause positionMs=${latestSnapshot.positionMs}")
                onUserPause()
                setPaused(true)
            }

            override fun seekTo(positionMs: Long) {
                val targetMs = positionMs.coerceAtLeast(0L)
                InAppLogger.info("MPV/Android", "control seekTo targetMs=$targetMs")
                this@NuvioLibmpvView.seekToMs(targetMs)
            }

            override fun seekBy(offsetMs: Long) {
                InAppLogger.info("MPV/Android", "control seekBy offsetMs=$offsetMs")
                this@NuvioLibmpvView.seekByMs(offsetMs)
            }

            override suspend fun getChapters(): List<PlayerChapter> = this@NuvioLibmpvView.readChapters()

            override fun retry() {
                InAppLogger.info("MPV/Android", "control retry url=${InAppLogger.redactUrl(currentSourceUrl)}")
                onRetry()
                executeMpv {
                    val sourceUrl = currentSourceUrl
                    if (sourceUrl != null) {
                        val resolved = PlayerPlaybackNetworking.resolvePlaybackHeadersForUrl(
                            sourceUrl,
                            originalRequestHeaders,
                        )
                        currentRequestHeaders = resolved
                        startedWithCachedFallbackUa = resolved != originalRequestHeaders
                        fallbackUserAgentRetried = false
                    }
                    loadCurrentSourceNow(playWhenReady = true)
                }
            }

            override suspend fun getMediaInfo(): PlayerMediaInfo = mediaInfo()

            override fun setPlaybackSpeed(speed: Float) {
                val target = speed.coerceIn(0.25f, 4f)
                InAppLogger.info("MPV/Android", "control speed=$target")
                executeMpv { mpv.setPropertyDouble("speed", target.toDouble()) }
            }

            override fun setVideoZoom(scale: Float) {
                val clampedScale = scale.coerceIn(0.25f, 4f)
                val zoom = kotlin.math.ln(clampedScale.toDouble()) / kotlin.math.ln(2.0)
                executeMpv {
                    appliedVideoZoomScale = clampedScale
                    mpv.setPropertyDouble("video-zoom", zoom)
                    applyAssForceMarginsLocked()
                }
            }

            override fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {
                nowPlayingController?.updateMetadata(info)
            }

            override fun clearNowPlayingInfo() {
                nowPlayingController?.clear()
            }

            override fun setMuted(muted: Boolean) {
                InAppLogger.debug("MPV/Android", "control muted=$muted")
                executeMpv { mpv.setPropertyBoolean("mute", muted) }
            }

            override fun currentPlayerVolume(): PlayerAudioLevel = PlayerAudioLevel(
                fraction = libmpvVolumeLevel,
                isMuted = libmpvVolumeLevel <= 0.001f,
            )

            override fun setPlayerVolume(level: Float): PlayerAudioLevel {
                val target = level.coerceIn(0f, 2f)
                libmpvVolumeLevel = target
                if (target != lastAppliedVolume) {
                    lastAppliedVolume = target
                    val mpvVolume = (100.0 * playerBoostLinearGain(target).toDouble().pow(1.0 / 3.0))
                        .coerceIn(0.0, LIBMPV_VOLUME_MAX.toDouble())
                    executeMpv { mpv.setPropertyDouble("volume", mpvVolume) }
                }
                return PlayerAudioLevel(
                    fraction = target,
                    isMuted = target <= 0.001f,
                )
            }

            override fun getAudioTracks(): List<AudioTrack> {
                val tracks = latestAudioTracks.mapIndexed { index, track ->
                    AudioTrack(
                        index = index,
                        id = track.id.toString(),
                        label = track.label,
                        language = track.language,
                        isSelected = track.isSelected,
                    )
                }
                val tracksLog =
                    "getAudioTracks count=${tracks.size} selected=${tracks.firstOrNull { it.isSelected }?.index ?: -1}"
                if (tracksLog != lastLoggedAudioTracks) {
                    lastLoggedAudioTracks = tracksLog
                    InAppLogger.debug("MPV/Android", tracksLog)
                }
                return tracks
            }

            override fun getSubtitleTracks(): List<SubtitleTrack> {
                val tracks = latestSubtitleTracks.mapIndexed { index, track ->
                    SubtitleTrack(
                        index = index,
                        id = track.id.toString(),
                        label = track.label,
                        language = track.language,
                        isSelected = track.isSelected,
                        isForced = track.isForced,
                    )
                }
                val tracksLog =
                    "getSubtitleTracks count=${tracks.size} selected=${tracks.firstOrNull { it.isSelected }?.index ?: -1}"
                if (tracksLog != lastLoggedSubtitleTracks) {
                    lastLoggedSubtitleTracks = tracksLog
                    InAppLogger.debug("MPV/Android", tracksLog)
                }
                return tracks
            }

            override fun selectAudioTrack(index: Int) {
                InAppLogger.info("MPV/Android", "select audio track index=$index")
                if (index < 0) {
                    executeMpv { mpv.setPropertyString("aid", "no") }
                } else {
                    latestAudioTracks.getOrNull(index)?.let { track ->
                        InAppLogger.debug("MPV/Android", "select audio track mpvId=${track.id} label=${track.label}")
                        executeMpv { mpv.setPropertyInt("aid", track.id) }
                    }
                }
            }

            override fun applyAudioLanguagePreferences(languages: List<String>) {
                executeMpv {
                    mpv.setPropertyString("alang", languages.joinToString(","))
                    mpv.getPropertyString("aid")?.takeIf { it.toIntOrNull() != null }?.let { currentId ->
                        mpv.setPropertyString("aid", currentId)
                    }
                    mpv.setPropertyString("aid", "auto")
                }
            }

            override fun selectSubtitleTrack(index: Int) {
                InAppLogger.info("MPV/Android", "select subtitle track index=$index")
                if (index < 0) {
                    executeMpv { mpv.setPropertyString("sid", "no") }
                } else {
                    latestSubtitleTracks.getOrNull(index)?.let { track ->
                        InAppLogger.debug("MPV/Android", "select subtitle track mpvId=${track.id} label=${track.label}")
                        executeMpv { mpv.setPropertyInt("sid", track.id) }
                    }
                }
            }

            override fun setSubtitleUri(url: String) {
                InAppLogger.info("MPV/Android", "set external subtitle url=${InAppLogger.redactUrl(url)}")
                executeMpv { mpv.command("sub-add", url, "select") }
            }

            override fun clearExternalSubtitle() {
                InAppLogger.info("MPV/Android", "clear external subtitle")
                executeMpv { mpv.setPropertyString("sid", "no") }
            }

            override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
                InAppLogger.info("MPV/Android", "clear external subtitle and select builtInIndex=$trackIndex")
                selectSubtitleTrack(trackIndex)
            }

            override fun applySubtitlePreferences(
                preferredLanguage: String,
                secondaryPreferredLanguage: String?,
                useForcedSubtitles: Boolean,
                autoSelectionApplied: Boolean,
                hasActiveSubtitle: Boolean,
                useCustomSubtitles: Boolean,
            ) {
                if ((hasActiveSubtitle || useCustomSubtitles) && autoSelectionApplied) {
                    return
                }
                val languages = listOfNotNull(
                    preferredLanguage.takeIf { language ->
                        language.isNotBlank() &&
                            !language.equals(SubtitleLanguageOption.NONE, ignoreCase = true) &&
                            !language.equals(SubtitleLanguageOption.FORCED, ignoreCase = true)
                    },
                    secondaryPreferredLanguage?.takeIf { language ->
                        language.isNotBlank() &&
                            !language.equals(SubtitleLanguageOption.NONE, ignoreCase = true) &&
                            !language.equals(SubtitleLanguageOption.FORCED, ignoreCase = true)
                    },
                )
                executeMpv {
                    if (languages.isEmpty()) {
                        mpv.setPropertyString("sid", "no")
                    } else {
                        mpv.setPropertyString("slang", languages.joinToString(","))
                    }
                }
            }

            override fun applySubtitleStyle(style: SubtitleStyleState) {
                InAppLogger.debug(
                    "MPV/Android",
                    "apply subtitle style font=${style.fontSizeSp} bold=${style.bold} outline=${style.outlineEnabled}:${style.outlineWidth} bottom=${style.bottomOffset}",
                )
                executeMpv {
                    appliedSubtitleStyle = style
                    mpv.setPropertyString("sub-color", style.textColor.toMpvColor())
                    mpv.setPropertyString("sub-back-color", style.backgroundColor.toMpvColor())
                    val nativeOutlineColor = style.outlineColor.copy(
                        alpha = style.outlineColor.alpha * style.textColor.alpha *
                            subtitleOutlineBlurOpacity(style.mpvNativeOutlineBlurLevel),
                    )
                    mpv.setPropertyString("sub-outline-color", nativeOutlineColor.toMpvColor())
                    mpv.setPropertyString("sub-border-color", nativeOutlineColor.toMpvColor())
                    mpv.setPropertyString("sub-border-style", style.toMpvSubtitleBorderStyle())
                    mpv.setPropertyString("sub-bold", if (style.bold) "yes" else "no")
                    mpv.setPropertyInt("sub-font-size", style.toMpvSubtitleFontSize())
                    mpv.setPropertyInt("sub-outline-size", style.toMpvSubtitleOutlineSize())
                    mpv.setPropertyInt("sub-border-size", style.toMpvSubtitleOutlineSize())
                    // Boost low blur levels so they soften the border instead of only thickening it.
                    mpv.setPropertyString("sub-blur", style.mpvNativeOutlineBlurAmount.toString())
                    mpv.setPropertyBoolean("sub-filter-sdh", style.stripSdh)
                    mpv.setPropertyBoolean("sub-filter-sdh-harder", style.stripSdh)
                    updateStyledSubtitle()
                }
            }

            override fun setSubtitleDelayMs(delayMs: Int) {
                val targetMs = delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
                InAppLogger.info("MPV/Android", "set subtitle delay ms=$targetMs")
                executeMpv {
                    mpv.setPropertyDouble("sub-delay", targetMs / 1000.0)
                }
            }

            override val supportsAssStyleCustomization = true

            override val supportsAudioDelay = true

            override fun setAudioDelayMs(delayMs: Int) {
                executeMpv {
                    mpv.setPropertyDouble(
                        "audio-delay",
                        delayMs.coerceIn(AUDIO_DELAY_MIN_MS, AUDIO_DELAY_MAX_MS) / 1000.0,
                    )
                }
            }

            override val supportsAudioAmplification = true

            override fun setAudioAmplificationDb(db: Int) {
                executeMpv {
                    mpv.setPropertyDouble("volume", 100.0 * audioAmplificationGain(db))
                }
            }
        }

    /**
     * Loads the local subtitle file at [path] in place of the external track loaded from
     * [replacedUrl], under that track's label and language. Earlier AutoSync copies are dropped too.
     */
    fun replaceExternalSubtitle(replacedUrl: String, path: String) {
        executeMpv {
            fun externalSubtitleTracks() = mpv.getPropertyNode("track-list")?.asArray()?.toList().orEmpty()
                .filter { node -> node.nodeString("type") == "sub" && node.nodeBoolean("external") == true }

            val replacedSource = replacedUrl.toMpvSource()
            val earlierCopyPrefix = "${path.substringBeforeLast('/')}/$LIBMPV_AUTOSYNC_FILE_PREFIX"
            val replaced = externalSubtitleTracks()
                .lastOrNull { node -> node.nodeString("external-filename") == replacedSource }
            val title = replaced?.let { node ->
                node.nodeString("title") ?: node.nodeString("external-filename")?.substringAfterLast('/')
            }
            val language = replaced?.nodeString("lang")
            when {
                title != null && language != null -> mpv.command("sub-add", path, "cached", title, language)
                title != null -> mpv.command("sub-add", path, "cached", title)
                else -> mpv.command("sub-add", path, "cached")
            }
            externalSubtitleTracks()
                .filter { node ->
                    val filename = node.nodeString("external-filename") ?: return@filter false
                    filename != path &&
                        (filename == replacedSource || filename.startsWith(earlierCopyPrefix))
                }
                .mapNotNull { node -> node.nodeInt("id") }
                .forEach { id -> mpv.command("sub-remove", id.toString()) }
        }
    }

    fun refreshTracks(context: Context) {
        executeMpv {
            latestAudioTracks = extractLibmpvTracks(context, type = "audio")
            latestSubtitleTracks = extractLibmpvTracks(context, type = "sub")
        }
    }

    private fun setPausedNow(paused: Boolean) {
        runCatching { mpv.setPropertyBoolean("pause", paused) }
    }

    private fun applyRequestHeadersNow(headers: Map<String, String>) {
        val effectiveHeaders = PlayerPlaybackNetworking.resolvePlaybackHeadersForUrl(
            currentSourceUrl.orEmpty(),
            headers,
        )
        val (userAgent, otherHeaders) =
            PlayerPlaybackNetworking.extractMpvUserAgentAndHeaders(effectiveHeaders)
        mpv.setPropertyString("user-agent", userAgent)
        val serialized = otherHeaders
            .map { (key, value) -> "${key}: ${value.replace(",", "\\,")}" }
            .joinToString(",")
        if (effectiveHeaders.isNotEmpty()) {
            InAppLogger.debug(
                "MPV/Android",
                "Applying request header keys=${InAppLogger.headerKeys(effectiveHeaders)}",
            )
        }
        mpv.setPropertyString("http-header-fields", serialized)
    }

    private fun extractLibmpvTracks(context: Context, type: String): List<LibmpvTrack> {
        val nodes = mpv.getPropertyNode("track-list")?.asArray()?.toList().orEmpty()
        return nodes
            .filter { node -> node.nodeString("type") == type }
            .mapIndexedNotNull { index, node ->
                val id = node.nodeInt("id") ?: return@mapIndexedNotNull null
                val rawLabel = node.nodeString("title")
                    ?: node.nodeString("external-filename")?.substringAfterLast('/')
                    ?: node.nodeString("codec")
                val language = node.nodeString("lang") ?: normalizeLanguageCode(rawLabel)
                val label = resolvePlaybackTrackLabel(
                    preferred = rawLabel,
                    formatLabel = null,
                    language = language,
                    codec = node.nodeString("codec"),
                    id = id.toString(),
                    index = index,
                )
                LibmpvTrack(
                    id = id,
                    label = label,
                    language = language,
                    isSelected = node.nodeBoolean("selected") ?: false,
                    isForced = inferForcedSubtitleTrack(
                        label = label,
                        language = language,
                        trackId = id.toString(),
                        hasForcedSelectionFlag = node.nodeBoolean("forced") ?: false,
                    ),
                )
            }
    }
}

private data class LibmpvTrack(
    val id: Int,
    val label: String,
    val language: String?,
    val isSelected: Boolean,
    val isForced: Boolean,
)


private fun ExoPlayer.logSelectedPlaybackDetails(context: String) {
    val selectedVideo = selectedFormatFor(C.TRACK_TYPE_VIDEO)
    val selectedAudio = selectedFormatFor(C.TRACK_TYPE_AUDIO)
    val selectedText = selectedFormatFor(C.TRACK_TYPE_TEXT)

    InAppLogger.info(
        "ExoPlayer/Android",
        "selectedTracks context=$context " +
            "video=${selectedVideo?.toTrackLogSummary(C.TRACK_TYPE_VIDEO) ?: "none"} " +
            "audio=${selectedAudio?.toTrackLogSummary(C.TRACK_TYPE_AUDIO) ?: "none"} " +
            "subtitle=${selectedText?.toTrackLogSummary(C.TRACK_TYPE_TEXT) ?: "none"}",
    )
}

private fun ExoPlayer.selectedFormatFor(trackType: Int): Format? =
    currentTracks.groups.firstOrNull { group ->
        group.type == trackType && group.isSelected && group.mediaTrackGroup.length > 0
    }?.mediaTrackGroup?.getFormat(0)

private fun Format.toTrackLogSummary(trackType: Int): String =
    buildString {
        append("mime=")
        append(sampleMimeType ?: "unknown")
        append(" codec=")
        append(codecs ?: "unknown")
        if (!id.isNullOrBlank()) append(" id=$id")
        if (!label.isNullOrBlank()) append(" label=$label")
        if (!language.isNullOrBlank()) append(" lang=$language")
        when (trackType) {
            C.TRACK_TYPE_VIDEO -> {
                append(" resolution=")
                append(if (width > 0 && height > 0) "${width}x$height" else "unknown")
                if (frameRate > 0f) append(" fps=${frameRate.formatOneDecimal()}")
                if (bitrate > 0) append(" bitrate=${bitrate.toLong().formatBitrate()}")
                append(" dynamicRange=${dynamicRangeSummary()}")
            }
            C.TRACK_TYPE_AUDIO -> {
                if (channelCount > 0) append(" channels=$channelCount")
                if (sampleRate > 0) append(" sampleRate=${sampleRate}Hz")
                if (bitrate > 0) append(" bitrate=${bitrate.toLong().formatBitrate()}")
            }
        }
    }

private fun Format.dynamicRangeSummary(): String {
    val codecString = codecs.orEmpty().lowercase()
    if (sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || codecString.contains("dvhe") || codecString.contains("dvh1")) {
        return "DolbyVision"
    }
    val info = colorInfo ?: return "unknown"
    return when (info.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> {
            if (codecString.contains("hdr10+")) "HDR10+" else "HDR10/PQ"
        }
        C.COLOR_TRANSFER_HLG -> "HLG"
        C.COLOR_TRANSFER_SDR -> "SDR"
        else -> "transfer=${info.colorTransfer} space=${info.colorSpace} range=${info.colorRange}"
    }
}

private fun VideoSize.toLogSummary(): String =
    buildString {
        append(width)
        append('x')
        append(height)
        if (unappliedRotationDegrees != 0) append(" rotation=$unappliedRotationDegrees")
        if (pixelWidthHeightRatio != 1f) append(" pixelRatio=${pixelWidthHeightRatio.formatOneDecimal()}")
    }

private fun Int.decoderPriorityName(): String =
    when (this) {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF -> "OFF"
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON -> "ON"
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER -> "PREFER"
        else -> toString()
    }

private fun String.decoderAccelerationHint(): String {
    val value = lowercase()
    return when {
        value.contains("omx.google") || value.contains("c2.android") || value.contains("ffmpeg") || value.contains("software") -> "software"
        value.contains("omx.") || value.contains("c2.") || value.contains("mediacodec") -> "hardware"
        else -> "unknown"
    }
}

private fun Long.formatBitrate(): String =
    when {
        this <= 0L -> "unknown"
        this >= 1_000_000L -> "${(this / 1_000_000.0).formatOneDecimal()}Mbps"
        this >= 1_000L -> "${(this / 1_000.0).formatOneDecimal()}Kbps"
        else -> "${this}bps"
    }

private fun Long.formatBytes(): String =
    when {
        this >= 1024L * 1024L -> "${(this / (1024.0 * 1024.0)).formatOneDecimal()}MiB"
        this >= 1024L -> "${(this / 1024.0).formatOneDecimal()}KiB"
        else -> "${this}B"
    }

private fun Float.formatOneDecimal(): String =
    ((this * 10f).toInt() / 10f).toString()

private fun Double.formatOneDecimal(): String =
    ((this * 10.0).toInt() / 10.0).toString()

private fun MPVNode.toMpvNodeSummary(): String =
    runCatching { toString() }
        .getOrElse { "<unavailable>" }
        .let { if (it.length <= 240) it else it.take(240) + "…" }

private const val LIBMPV_MAX_VOLUME_PERCENT = 400

private fun libmpvCacheBytes(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) 64 * 1024 * 1024 else 32 * 1024 * 1024

private fun Int.logIfMpvError(option: String) {
    if (this < 0) {
        Log.w(TAG, "libmpv option failed: $option status=$this")
        InAppLogger.warn("MPV/Android", "libmpv option failed: $option status=$this")
    }
}

internal fun String.redactedPlaybackUrlForLogs(maxLength: Int = 180): String =
    InAppLogger.redactUrl(this, maxLength)

private fun Double?.toMillis(): Long =
    this?.takeIf { it.isFinite() && it > 0.0 }?.let { (it * 1000.0).toLong() } ?: 0L

private fun MPVNode.nodeString(key: String): String? =
    runCatching { this[key]?.asString() }.getOrNull()?.takeIf { it.isNotBlank() }

private fun MPVNode.nodeInt(key: String): Int? =
    runCatching { this[key]?.asInt()?.toInt() }.getOrNull()

private fun MPVNode.nodeBoolean(key: String): Boolean? =
    runCatching { this[key]?.asBoolean() }.getOrNull()

private fun androidx.compose.ui.graphics.Color.toMpvColor(): String {
    val argb = toArgb()
    val alpha = (argb ushr 24) and 0xff
    val red = (argb shr 16) and 0xff
    val green = (argb shr 8) and 0xff
    val blue = argb and 0xff
    return "#%02X%02X%02X%02X".format(alpha, red, green, blue)
}

private fun androidx.compose.ui.graphics.Color.alphaByte(): Int =
    (toArgb() ushr 24) and 0xff

internal fun SubtitleStyleState.toMpvSubtitleFontSize(): Int =
    (fontSizeSp * MPV_SUBTITLE_FONT_SIZE_SCALE).toInt().coerceIn(
        MPV_SUBTITLE_FONT_SIZE_MIN,
        MPV_SUBTITLE_FONT_SIZE_MAX,
    )

private fun SubtitleStyleState.toMpvSubtitleOutlineSize(): Int =
    if (!outlineEnabled) 0 else (outlineWidth * MPV_SUBTITLE_OUTLINE_SIZE_SCALE).toInt().coerceAtLeast(1)

private fun SubtitleStyleState.toMpvSubtitleBorderStyle(): String =
    if (outlineEnabled) {
        "outline-and-shadow"
    } else if (backgroundColor.alphaByte() > 0) {
        "opaque-box"
    } else {
        "outline-and-shadow"
    }

private const val MPV_SUBTITLE_FONT_SIZE_SCALE = 55.0 / 18.0
private const val MPV_SUBTITLE_FONT_SIZE_MIN = 36
private const val MPV_SUBTITLE_FONT_SIZE_MAX = 183
private const val MPV_SUBTITLE_OUTLINE_SIZE_SCALE = 1.5

private fun FfmpegAudioRenderer?.playbackInfoOutputSnapshot(
    telemetry: FfmpegAudioOutputTelemetry = FfmpegAudioOutputTelemetry(),
): ExoFfmpegAudioOutputSnapshot =
    telemetry.snapshot(this, this?.isAudioPathActive() == true)

private class ExoMediaInfoCache {
    private val ffmpegTelemetry = FfmpegAudioOutputTelemetry()
    private var tracks: androidx.media3.common.Tracks? = null
    private var mediaItem: MediaItem? = null
    private var videoFormat: androidx.media3.common.Format? = null
    private var audioFormat: androidx.media3.common.Format? = null
    private var videoDecoder: String? = null
    private var audioDecoder: String? = null
    private var droppedVideoFrameCount: Long = -1L
    private var ffmpegOutputSnapshot: ExoFfmpegAudioOutputSnapshot? = null
    private var json: String? = null

    fun get(
        player: ExoPlayer,
        videoDecoder: String?,
        audioDecoder: String?,
        droppedVideoFrameCount: Long,
        ffmpegAudioRenderer: FfmpegAudioRenderer?,
    ): String {
        val currentFfmpegOutput = ffmpegAudioRenderer.playbackInfoOutputSnapshot(ffmpegTelemetry)
        val currentTracks = player.currentTracks
        val currentMediaItem = player.currentMediaItem
        val currentVideoFormat = player.videoFormat
        val currentAudioFormat = player.audioFormat
        val cached = json
        if (
            cached != null &&
            currentTracks === tracks &&
            currentMediaItem === mediaItem &&
            currentVideoFormat === videoFormat &&
            currentAudioFormat === audioFormat &&
            videoDecoder == this.videoDecoder &&
            audioDecoder == this.audioDecoder &&
            droppedVideoFrameCount == this.droppedVideoFrameCount &&
            currentFfmpegOutput == ffmpegOutputSnapshot
        ) {
            return cached
        }
        val built = player.buildExoPlayerMediaInfoJson(
            videoDecoder,
            audioDecoder,
            droppedVideoFrameCount,
            currentFfmpegOutput,
        )
        tracks = currentTracks
        mediaItem = currentMediaItem
        videoFormat = currentVideoFormat
        audioFormat = currentAudioFormat
        this.videoDecoder = videoDecoder
        this.audioDecoder = audioDecoder
        this.droppedVideoFrameCount = droppedVideoFrameCount
        ffmpegOutputSnapshot = currentFfmpegOutput
        json = built
        return built
    }
}

internal fun PlayerSettingsUiState.animeShaderSelection(): AnimeShaderSelection = selectAnimeShaders(
    upscaleEnabled = androidAnimeUpscaleEnabled,
    lineSharpenEnabled = androidAnimeLineSharpenEnabled,
    sharpenMode = androidAnimeSharpenMode,
)

@Composable
private fun rememberAnimeSelection(): androidx.compose.runtime.State<AnimeShaderSelection> {
    val selections = remember {
        PlayerSettingsRepository.uiState
            .map { it.animeShaderSelection() }
            .distinctUntilChanged()
    }
    return selections.collectAsState(initial = PlayerSettingsRepository.uiState.value.animeShaderSelection())
}

private const val ANIME_EFFECTS_REBUILD_DEBOUNCE_MS = 700L

private class ExoVideoEffectsHolder {
    @Volatile
    var pipelineConfigured = false
        private set
    @Volatile
    var animeBuilt = false
        private set
    @Volatile
    private var selection = AnimeShaderSelection(false, null)

    fun update(
        pipelineConfigured: Boolean,
        animeBuilt: Boolean,
        selection: AnimeShaderSelection,
    ) {
        this.pipelineConfigured = pipelineConfigured
        this.animeBuilt = animeBuilt
        this.selection = selection
    }

    fun matches(selection: AnimeShaderSelection): Boolean = this.selection == selection

    fun libassRenderMode(configuredMode: String): String =
        if (animeBuilt) "VIDEO_EFFECT" else configuredMode
}

private fun androidx.media3.common.Tracks.hasSelectedAssWithoutDolbyVision(): Boolean {
    val hasSelectedAss = groups.any { group ->
        group.isSelected && group.type == C.TRACK_TYPE_TEXT &&
            (0 until group.length).any { i ->
                group.isTrackSelected(i) && group.getTrackFormat(i).isAssSubtitleFormat()
            }
    }
    val hasDvVideo = groups.any { group ->
        group.isSelected && group.type == C.TRACK_TYPE_VIDEO &&
            (0 until group.length).any { i ->
                group.getTrackFormat(i).sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
            }
    }
    return hasSelectedAss && !hasDvVideo
}

private fun androidx.media3.common.Tracks.selectedTextTrackOrdinal(): Int {
    var ordinal = 0
    var selected = -1
    for (group in groups) {
        if (group.type != C.TRACK_TYPE_TEXT) continue
        for (i in 0 until group.length) {
            if (group.isTrackSelected(i)) selected = ordinal
            ordinal++
        }
    }
    return selected
}

private fun ExoPlayer.snapshot(
    videoDecoder: String?,
    audioDecoder: String?,
    chapters: List<PlayerChapter> = emptyList(),
    mediaInfoCache: ExoMediaInfoCache? = null,
    droppedVideoFrameCount: Long = 0L,
    ffmpegAudioRenderer: FfmpegAudioRenderer? = null,
): PlayerPlaybackSnapshot {
    val (videoWidth, videoHeight) = videoDimensions()
    val isLoading = playbackState == Player.STATE_IDLE || playbackState == Player.STATE_BUFFERING
    return PlayerPlaybackSnapshot(
        isLoading = isLoading,
        // Tracks are known once the source is opened and its container read.
        isOpening = isLoading && currentTracks.isEmpty,
        isPlaying = isPlaying,
        isEnded = playbackState == Player.STATE_ENDED,
        durationMs = duration.coerceAtLeast(0L),
        positionMs = currentPosition.coerceAtLeast(0L),
        bufferedPositionMs = bufferedPosition.coerceAtLeast(0L),
        playbackSpeed = playbackParameters.speed,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        mediaInfoJson = mediaInfoCache?.get(
            this,
            videoDecoder,
            audioDecoder,
            droppedVideoFrameCount,
            ffmpegAudioRenderer,
        ) ?: buildExoPlayerMediaInfoJson(
            videoDecoder,
            audioDecoder,
            droppedVideoFrameCount,
            ffmpegAudioRenderer.playbackInfoOutputSnapshot(),
        ),
        chapters = chapters,
    )
}

private fun ExoPlayer.videoDimensions(): Pair<Int, Int> {
    val format = videoFormat ?: return videoSize.width to videoSize.height
    val hasCrop = format.decodedWidth != Format.NO_VALUE &&
        format.decodedHeight != Format.NO_VALUE &&
        (format.decodedWidth > format.width || format.decodedHeight > format.height)
    val baseWidth = if (hasCrop) format.width else (format.width.takeIf { it > 0 } ?: videoSize.width)
    val baseHeight = if (hasCrop) format.height else (format.height.takeIf { it > 0 } ?: videoSize.height)
    val ratio = format.pixelWidthHeightRatio
    return if (ratio != 1f) (baseWidth * ratio).roundToInt() to baseHeight else baseWidth to baseHeight
}


private fun ExoPlayer.buildExoPlayerMediaInfoJson(
    videoDecoder: String?,
    audioDecoder: String?,
    droppedVideoFrameCount: Long,
    ffmpegOutput: ExoFfmpegAudioOutputSnapshot,
): String {
    return try {
        val videoFormat = selectedPlaybackInfoFormat(C.TRACK_TYPE_VIDEO)
        val audioFormat = selectedPlaybackInfoFormat(C.TRACK_TYPE_AUDIO)
        val decodedVideoSize = videoSize
        val filename = currentMediaItem
            ?.localConfiguration
            ?.uri
            ?.toString()
            ?.substringBefore('?')
            ?.substringAfterLast('/')
            .orEmpty()

        buildString {
            append('{')
            appendJsonString("engine", "ExoPlayer")
            append(',')
            appendJsonString("filename", filename)
            append(',')
            append("\"outputFrameDrops\":")
                .append(if (videoFormat != null) droppedVideoFrameCount.coerceAtLeast(0L) else -1L)
                .append(',')

            if (videoFormat != null) {
                val videoCodec = videoFormat.codecs ?: videoFormat.sampleMimeType.orEmpty()
                appendJsonString("videoCodec", videoCodec)
                append(',')
                append("\"videoWidth\":").append(videoFormat.width.coerceAtLeast(0)).append(',')
                append("\"videoHeight\":").append(videoFormat.height.coerceAtLeast(0)).append(',')
                append("\"outputVideoWidth\":").append(decodedVideoSize.width.coerceAtLeast(0)).append(',')
                append("\"outputVideoHeight\":").append(decodedVideoSize.height.coerceAtLeast(0)).append(',')
                append("\"fps\":").append(if (videoFormat.frameRate > 0f) videoFormat.frameRate else 0f).append(',')
                append("\"videoBitrateKbps\":").append(if (videoFormat.bitrate > 0) videoFormat.bitrate / 1000 else 0).append(',')
                appendJsonString("videoDecoder", videoDecoder.orEmpty())
                append(',')
                appendJsonString("hwdecCurrent", videoDecoder?.decoderAccelerationHint().orEmpty())
                append(',')
                appendJsonString("hdrFormat", videoFormat.hdrFormatForPlaybackInfo())
                append(',')
                appendJsonString("dvProfile", videoFormat.dolbyVisionProfileForPlaybackInfo())
                append(',')
                appendJsonString("codecProfile", videoFormat.sampleMimeType.orEmpty())
                append(',')
                appendJsonString("gamma", videoFormat.transferFunctionForPlaybackInfo())
                append(',')
                appendJsonString("primaries", videoFormat.colorPrimariesForPlaybackInfo())
                append(',')
                appendJsonString("pixelFormat", "")
                append(',')
                append("\"bitDepth\":").append(videoFormat.exoBitDepth() ?: 0).append(',')
                appendJsonString("colorRange", videoFormat.colorRangeForPlaybackInfo())
                append(',')
            } else {
                appendJsonString("videoCodec", "")
                append(',')
                append("\"videoWidth\":0,\"videoHeight\":0,\"outputVideoWidth\":0,\"outputVideoHeight\":0,\"fps\":0,\"videoBitrateKbps\":0,")
                appendJsonString("videoDecoder", "")
                append(',')
                appendJsonString("hwdecCurrent", "")
                append(',')
                appendJsonString("hdrFormat", "")
                append(',')
                appendJsonString("dvProfile", "")
                append(',')
                appendJsonString("codecProfile", "")
                append(',')
                appendJsonString("gamma", "")
                append(',')
                appendJsonString("primaries", "")
                append(',')
                appendJsonString("pixelFormat", "")
                append(',')
                append("\"bitDepth\":0,")
                appendJsonString("colorRange", "")
                append(',')
            }

            if (audioFormat != null) {
                val audioCodec = audioFormat.codecs ?: audioFormat.sampleMimeType.orEmpty()
                val audioOutputFormat = playbackInfoAudioFormat(
                    sourceChannels = audioFormat.channelCount.takeIf { it > 0 },
                    sourceSampleRate = audioFormat.sampleRate.takeIf { it > 0 },
                    ffmpegDecoderActive = ffmpegOutput.active,
                    decodedChannels = ffmpegOutput.channelCount,
                    decodedSampleRate = ffmpegOutput.sampleRate,
                    decodedOutputTelemetryAvailable = ffmpegOutput.outputTelemetryAvailable,
                )
                appendJsonString("audioCodec", audioCodec)
                append(',')
                appendJsonString("audioDecoder", ffmpegOutput.decoderName ?: audioDecoder.orEmpty())
                append(',')
                // Existing Playback Info rows report the active decoded output format when
                // FFmpeg is active. Source metadata remains separately available for diagnostics.
                appendJsonString("audioChannels", audioOutputFormat.displayChannels?.toString().orEmpty())
                append(',')
                appendJsonString("audioSampleRate", audioOutputFormat.displaySampleRate?.toString().orEmpty())
                append(',')
                appendJsonString("audioSourceChannels", audioOutputFormat.sourceChannels?.toString().orEmpty())
                append(',')
                appendJsonString("audioSourceSampleRate", audioOutputFormat.sourceSampleRate?.toString().orEmpty())
                append(',')
                appendJsonString("audioOutputChannels", audioOutputFormat.decodedOutputChannels?.toString().orEmpty())
                append(',')
                appendJsonString("audioOutputSampleRate", audioOutputFormat.decodedOutputSampleRate?.toString().orEmpty())
                append(',')
                val pcmEncodingLabel = when (ffmpegOutput.pcmEncoding) {
                    C.ENCODING_PCM_FLOAT -> "float"
                    C.ENCODING_PCM_16BIT -> "pcm16"
                    else -> ""
                }
                appendJsonString("audioPcmEncoding", pcmEncodingLabel)
                append(',')
                appendJsonString("audioLang", audioFormat.language.orEmpty())
                append(',')
                append("\"audioBitrateKbps\":").append(if (audioFormat.bitrate > 0) audioFormat.bitrate / 1000 else 0)
            } else {
                appendJsonString("audioCodec", "")
                append(',')
                appendJsonString("audioDecoder", "")
                append(',')
                appendJsonString("audioChannels", "")
                append(',')
                appendJsonString("audioSampleRate", "")
                append(',')
                appendJsonString("audioSourceChannels", "")
                append(',')
                appendJsonString("audioSourceSampleRate", "")
                append(',')
                appendJsonString("audioOutputChannels", "")
                append(',')
                appendJsonString("audioOutputSampleRate", "")
                append(',')
                appendJsonString("audioPcmEncoding", "")
                append(',')
                appendJsonString("audioLang", "")
                append(',')
                append("\"audioBitrateKbps\":0")
            }
            append('}')
        }
    } catch (error: Throwable) {
        InAppLogger.warn("ExoPlayer/Android", "Failed to build playback info: ${diagnosticThrowableChain(error)}")
        "{}"
    }
}

private fun ExoPlayer.selectedPlaybackInfoFormat(trackType: Int): Format? {
    for (group in currentTracks.groups) {
        if (group.type != trackType || !group.isSelected) continue
        for (index in 0 until group.length) {
            if (group.isTrackSelected(index)) {
                return group.mediaTrackGroup.getFormat(index)
            }
        }
    }
    return null
}

internal fun exoPlaybackHdrBadges(
    sampleMimeType: String?,
    codecs: String?,
    colorTransfer: Int,
): List<String> = buildList {
    if (sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || isDolbyVisionCodecString(codecs)) {
        add("DV")
    }
    when (colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> add("HDR (PQ)")
        C.COLOR_TRANSFER_HLG -> add("HLG")
    }
}

internal fun exoPlaybackHdrFormat(
    sampleMimeType: String?,
    codecs: String?,
    colorTransfer: Int,
): String {
    val badges = exoPlaybackHdrBadges(sampleMimeType, codecs, colorTransfer)
    return when {
        "DV" in badges -> "dolby_vision"
        "HDR (PQ)" in badges -> "hdr"
        "HLG" in badges -> "hlg"
        colorTransfer == C.COLOR_TRANSFER_SDR -> "sdr"
        else -> ""
    }
}

private fun isDolbyVisionCodecString(codecs: String?): Boolean =
    codecs.orEmpty().split(',').any { codec ->
        val normalized = codec.trim().lowercase()
        listOf("dvhe", "dvh1", "dvav", "dva1", "dav1")
            .any { normalized.startsWith("$it.") }
    }

internal fun exoDolbyVisionProfile(codecs: String?): String {
    val codec = codecs.orEmpty().split(',').firstOrNull { candidate ->
        isDolbyVisionCodecString(candidate)
    }?.trim()?.lowercase() ?: return ""
    val prefix = listOf("dvhe", "dvh1", "dvav", "dva1", "dav1")
        .firstOrNull { codec.startsWith("$it.") }
        ?: return ""
    val profile = codec.substringAfter("$prefix.", missingDelimiterValue = "")
        .substringBefore('.')
        .takeIf { it.isNotBlank() }
    return profile?.toIntOrNull()?.let { "Profile $it" } ?: profile.orEmpty()
}

internal fun exoPlaybackColorRange(colorRange: Int): String = when (colorRange) {
    C.COLOR_RANGE_FULL -> "Full"
    C.COLOR_RANGE_LIMITED -> "Limited"
    else -> ""
}

private fun Format.hdrFormatForPlaybackInfo(): String =
    exoPlaybackHdrFormat(
        sampleMimeType = sampleMimeType,
        codecs = codecs,
        colorTransfer = colorInfo?.colorTransfer ?: Format.NO_VALUE,
    )

private fun Format.dolbyVisionProfileForPlaybackInfo(): String =
    exoDolbyVisionProfile(codecs)

private fun Format.colorRangeForPlaybackInfo(): String =
    exoPlaybackColorRange(colorInfo?.colorRange ?: Format.NO_VALUE)

private fun Format.transferFunctionForPlaybackInfo(): String =
    when (colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "pq"
        C.COLOR_TRANSFER_HLG -> "hlg"
        C.COLOR_TRANSFER_SDR -> "sdr"
        else -> ""
    }

private fun Format.colorPrimariesForPlaybackInfo(): String =
    when (colorInfo?.colorSpace) {
        C.COLOR_SPACE_BT2020 -> "bt.2020"
        C.COLOR_SPACE_BT709 -> "bt.709"
        C.COLOR_SPACE_BT601 -> "bt.601"
        else -> ""
    }

private fun StringBuilder.appendJsonString(key: String, value: String) {
    append('"').append(key).append("\":\"").append(value.escapeJson()).append('"')
}

private fun String.escapeJson(): String =
    replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")

private fun ExoPlayer.shouldKeepPlayerScreenOn(): Boolean =
    playerError == null &&
        playWhenReady &&
        playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY)

private data class PendingAudioTrackSelection(
    val selection: TrackSelectionSnapshot,
    val explicitSelection: Boolean,
    val descriptionPreferred: Boolean,
)

private data class TrackSelectionSnapshot(
    val trackType: Int,
    val index: Int,
    val id: String?,
    val language: String?,
    val label: String?,
    val sampleMimeType: String?,
    val codecs: String?,
    val channelCount: Int,
    val roleFlags: Int,
)

private fun ExoPlayer.captureSelectedTrack(trackType: Int): TrackSelectionSnapshot? {
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != trackType) continue
        if (group.isSelected) {
            val format = group.mediaTrackGroup.getFormat(0)
            return TrackSelectionSnapshot(
                trackType = trackType,
                index = idx,
                id = format.id,
                language = format.language,
                label = format.label,
                sampleMimeType = format.sampleMimeType,
                codecs = format.codecs,
                channelCount = format.channelCount,
                roleFlags = format.roleFlags,
            )
        }
        idx++
    }
    return null
}

private fun ExoPlayer.restoreTrackSelection(selection: TrackSelectionSnapshot): Boolean {
    selection.id?.takeIf { it.isNotBlank() }?.let { id ->
        val restored = selectTrackByPredicate(selection.trackType, "id=$id") { _, format ->
            format.id == id
        }
        if (restored) {
            return true
        }
    }

    selection.label?.takeIf { it.isNotBlank() }?.let { label ->
        val restored = selectTrackByPredicate(selection.trackType, "label=$label") { _, format ->
            format.label.equals(label, ignoreCase = true) &&
                (selection.language.isNullOrBlank() ||
                    format.language.equals(selection.language, ignoreCase = true))
        }
        if (restored) {
            return true
        }
    }

    val technicalMatchIndexes = mutableListOf<Int>()
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != selection.trackType) continue
        val format = group.mediaTrackGroup.getFormat(0)
        if (
            !selection.language.isNullOrBlank() &&
            format.language.equals(selection.language, ignoreCase = true) &&
            format.sampleMimeType == selection.sampleMimeType &&
            format.codecs == selection.codecs &&
            format.channelCount == selection.channelCount &&
            format.roleFlags == selection.roleFlags
        ) {
            technicalMatchIndexes.add(idx)
        }
        idx++
    }
    if (technicalMatchIndexes.size == 1) {
        return selectTrackByIndex(selection.trackType, technicalMatchIndexes.first())
    }

    return selectTrackByIndex(selection.trackType, selection.index)
}

private val LIVE_PROBE_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
)

private fun PlaybackException.isDecoderFailure(): Boolean =
    errorCode in setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    )

private fun PlayerResizeMode.toExoResizeMode(): Int =
    when (this) {
        PlayerResizeMode.Fit -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        PlayerResizeMode.Fill -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        PlayerResizeMode.Zoom -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }

private fun PlayerView.syncLibassOverlay(
    player: ExoPlayer,
    enabled: Boolean,
    renderMode: String = "VIDEO_EFFECT",
    tunnelingEnabled: Boolean = false,
) {
    // Atlas pipeline always draws through AssSubtitleSurfaceView in the top-level overlay container.
    val containerId = R.id.libass_overlay_container_gl
    val overlayContainer = findViewById<android.widget.FrameLayout>(containerId) ?: return
    // Overlay is needed only in OVERLAY render mode or tunneled playback.
    // VIDEO_EFFECT draws subtitles directly onto each video frame - no overlay needed.
    val needsOverlay = enabled && (renderMode == "OVERLAY" || tunnelingEnabled)
    val boundPlayer = getTag(R.id.libass_overlay_bound_player) as? ExoPlayer
    val hasOverlayChild = overlayContainer.hasAssOverlayChild()

    if (!needsOverlay) {
        if (hasOverlayChild) {
            overlayContainer.removeAssOverlayChildren()
        }
        if (boundPlayer != null) {
            boundPlayer.getAssHandlerCompat()?.videoFrameCallback = null
            setTag(R.id.libass_overlay_bound_player, null)
        }
        return
    }

    val assHandler = player.getAssHandlerCompat() ?: return
    if (boundPlayer === player && hasOverlayChild) {
        return
    }

    overlayContainer.removeAssOverlayChildren()
    val assSubtitleView = AssSubtitleSurfaceView(overlayContainer.context, assHandler)
    // Wire video frame callback to drive subtitle rendering.
    // The primary path (VideoFrameMetadataListener) provides vsync-pinned timing.
    // When it doesn't fire (tunneled playback), AssPositionRenderer in the
    // RenderersFactory provides position-based fallback on every render loop.
    assHandler.videoFrameCallback = { presentationTimeUs, releaseTimeNs ->
        assSubtitleView.requestRender(presentationTimeUs, releaseTimeNs)
    }
    overlayContainer.addView(
        assSubtitleView,
        android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
    )
    setTag(R.id.libass_overlay_bound_player, player)
    ensureLibassOverlayLayoutSync()
    post { syncLibassOverlayGeometry() }
}

private fun PlayerView.ensureLibassOverlayLayoutSync() {
    if (getTag(R.id.libass_overlay_layout_listener) != null) return
    val listener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
            syncLibassOverlayGeometry()
        }
    }
    findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)?.addOnLayoutChangeListener(listener)
    findViewById<android.widget.FrameLayout>(R.id.libass_overlay_container_gl)?.addOnLayoutChangeListener(listener)
    setTag(R.id.libass_overlay_layout_listener, listener)
}
private fun android.widget.FrameLayout.hasAssOverlayChild(): Boolean {
    for (index in 0 until childCount) {
        if (getChildAt(index) is AssSubtitleSurfaceView) {
            return true
        }
    }
    return false
}

private fun android.widget.FrameLayout.removeAssOverlayChildren() {
    for (index in childCount - 1 downTo 0) {
        if (getChildAt(index) is AssSubtitleSurfaceView) {
            removeViewAt(index)
        }
    }
}

private fun PlayerView.releaseLibassOverlay() {
    findViewById<android.widget.FrameLayout>(R.id.libass_overlay_container_gl)
        ?.removeAssOverlayChildren()
    setTag(R.id.libass_overlay_bound_player, null)
}

private const val PIP_FALLBACK_SUBTITLE_SCALE = 0.4f

/**
 * Remembers the last subtitle style applied to a [PlayerView] so the style is not set again on
 * every snapshot.
 */
private class SubtitleStyleGuard {
    private var view: PlayerView? = null
    private var style: SubtitleStyleState? = null
    private var pipVideoHeightPx: Float? = null

    fun shouldApply(view: PlayerView, style: SubtitleStyleState, pipVideoHeightPx: Float?): Boolean {
        if (this.view === view && this.style == style && this.pipVideoHeightPx == pipVideoHeightPx) {
            return false
        }
        this.view = view
        this.style = style
        this.pipVideoHeightPx = pipVideoHeightPx
        return true
    }
}

/**
 * [pipVideoHeightPx] is null outside PiP. In PiP it is the video height outside PiP (0 if unknown),
 * so subtitles shrink and grow with the video exactly as it is shown full screen.
 */

private fun transformedChildBoundsInParent(child: View): android.graphics.RectF? {
    if (child.width <= 0 || child.height <= 0) return null
    return android.graphics.RectF(0f, 0f, child.width.toFloat(), child.height.toFloat()).also { bounds ->
        child.matrix.mapRect(bounds)
        bounds.offset(child.left.toFloat(), child.top.toFloat())
    }
}

internal data class LibassOverlayMargins(
    val top: Int,
    val bottom: Int,
    val left: Int,
    val right: Int
)

internal fun libassOverlayMargins(
    overlayWidth: Int,
    overlayHeight: Int,
    videoLeft: Float,
    videoTop: Float,
    videoRight: Float,
    videoBottom: Float,
): LibassOverlayMargins? {
    if (
        overlayWidth <= 0 || overlayHeight <= 0 ||
        !videoLeft.isFinite() || !videoTop.isFinite() ||
        !videoRight.isFinite() || !videoBottom.isFinite() ||
        videoRight <= videoLeft || videoBottom <= videoTop
    ) {
        return null
    }

    // The full-screen ASS SurfaceView is a sibling of exo_content_frame. Pinch zoom can
    // move the video beyond that viewport, so margins must be derived from the intersection
    // of the transformed content bounds and the visible overlay—not the unbounded frame.
    val visibleLeft = videoLeft.coerceIn(0f, overlayWidth.toFloat())
    val visibleTop = videoTop.coerceIn(0f, overlayHeight.toFloat())
    val visibleRight = videoRight.coerceIn(0f, overlayWidth.toFloat())
    val visibleBottom = videoBottom.coerceIn(0f, overlayHeight.toFloat())
    if (visibleRight <= visibleLeft || visibleBottom <= visibleTop) return null

    return LibassOverlayMargins(
        top = visibleTop.roundToInt(),
        bottom = (overlayHeight - visibleBottom).roundToInt(),
        left = visibleLeft.roundToInt(),
        right = (overlayWidth - visibleRight).roundToInt(),
    )
}

/**
 * Computes the distance from the libass overlay frame to the visible video rectangle
 * using the actual transformed bounds of exo_content_frame, then applies them to
 * AssHandler. Only runs when the overlay SurfaceView exists (OVERLAY render mode).
 */
private fun PlayerView.syncLibassOverlayGeometry() {
    val overlay = findViewById<android.widget.FrameLayout>(R.id.libass_overlay_container_gl)
    val assOverlayView = overlay?.findAssOverlayChild()
    val contentFrame = findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
    val exoPlayer = player as? ExoPlayer
    val assHandler = exoPlayer?.getAssHandlerCompat()

    if (assOverlayView == null) return
    if (assHandler == null || contentFrame == null) {
        assOverlayView.visibility = android.view.View.INVISIBLE
        return
    }

    val overlayWidth = overlay?.width ?: 0
    val overlayHeight = overlay?.height ?: 0
    val videoBounds = transformedChildBoundsInParent(contentFrame)
    val margins = videoBounds?.let {
        libassOverlayMargins(
            overlayWidth = overlayWidth,
            overlayHeight = overlayHeight,
            videoLeft = it.left,
            videoTop = it.top,
            videoRight = it.right,
            videoBottom = it.bottom,
        )
    }
    if (margins == null) {
        // Do not leave the previous ASS overlay visible with stale margins after the video
        // has moved completely outside the viewport or while layout geometry is unavailable.
        assOverlayView.visibility = android.view.View.INVISIBLE
        return
    }

    assHandler.setMargins(margins.top, margins.bottom, margins.left, margins.right)
    assHandler.setUseMargins(false)
    assOverlayView.visibility = android.view.View.VISIBLE
    assOverlayView.invalidateSubtitles()
}

private fun android.widget.FrameLayout.findAssOverlayChild(): AssSubtitleSurfaceView? {
    for (index in 0 until childCount) {
        val child = getChildAt(index)
        if (child is AssSubtitleSurfaceView) {
            return child
        }
    }
    return null
}

/**
 * [pipVideoHeightPx] is null outside PiP. In PiP it is the video height outside PiP (0 if unknown),
 * so subtitles shrink and grow with the video exactly as it is shown full screen.
 */
private fun PlayerView.applySubtitleStyle(style: SubtitleStyleState, pipVideoHeightPx: Float? = null) {
    val assFontScaleChanged = (player as? ExoPlayer)
        ?.getAssHandlerCompat()
        ?.applyAssFontScaleCompat(style.assScale.toFloat()) == true
    if (assFontScaleChanged) {
        findViewById<android.widget.FrameLayout>(R.id.libass_overlay_container_gl)
            ?.findAssOverlayChild()
            ?.invalidateSubtitles()
    }
    subtitleView?.apply {
        val baseBottomPaddingFraction = SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION * 2f / 3f
        val offsetFraction = (style.bottomOffset / 1000f).coerceIn(0f, 0.2f)
        val bottomPaddingFraction = (baseBottomPaddingFraction + offsetFraction).coerceIn(0f, 0.4f)

        setApplyEmbeddedStyles(false)
        setApplyEmbeddedFontSizes(false)
        setBottomPaddingFraction(bottomPaddingFraction)
        setStyle(
            CaptionStyleCompat(
                style.textColor.toArgb(),
                style.backgroundColor.toArgb(),
                android.graphics.Color.TRANSPARENT,
                if (style.outlineEnabled) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
                style.outlineColor.toArgb(),
                if (style.bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT,
            )
        )
        val fontSizeSp = style.fontSizeSp.toFloat()
        when {
            pipVideoHeightPx == null -> setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
            // The PiP window matches the video, so a fraction of its height follows window resizes.
            pipVideoHeightPx > 0f -> setFractionalTextSize(
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSizeSp, resources.displayMetrics) /
                    pipVideoHeightPx,
            )
            // Full-screen size unknown: fall back to a fixed PiP scale.
            else -> setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp * PIP_FALLBACK_SUBTITLE_SCALE)
        }
    }
}

/**
 * Media3 treats `file:` and `content:` playback URIs as on-device sources. Keep the app's
 * smaller local-file buffer policy aligned with that scheme classification, including DownloadsProvider.
 */
internal fun MediaItem.isLocalFileSource(): Boolean {
    val uri = localConfiguration?.uri ?: return false
    // Media3 treats an empty URI scheme as local too; the scheme list covers named local schemes.
    return uri.scheme.isNullOrEmpty() || DefaultLoadControl.LOCAL_PLAYBACK_SCHEMES.contains(uri.scheme)
}

/**
 * Cheap fingerprint of the player's audio groups and their selection. The full track list is
 * only rebuilt when this signature changes, so the runtime tick does not allocate a new list.
 */
/**
 * Media3 publishes an immutable Tracks snapshot from its current TrackSelectorResult.
 * Keep a weak identity fence so unchanged polling does not scan or allocate a string,
 * and an obsolete video/subtitle metadata graph is not retained by this audio cache.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class AudioTrackCache {
    private var snapshot: java.lang.ref.WeakReference<Tracks>? = null
    private var resourceLocales: LocaleList? = null
    private var displayLocale: java.util.Locale? = null
    private var tracks: List<AudioTrack> = emptyList()

    fun tracks(player: ExoPlayer, context: Context): List<AudioTrack> {
        val observed = player.currentTracks
        val currentResourceLocales = context.resources.configuration.locales
        val currentDisplayLocale = Util.getDefaultDisplayLocale()
        if (snapshot?.get() === observed &&
            resourceLocales == currentResourceLocales &&
            displayLocale == currentDisplayLocale
        ) return tracks

        // Parse the same captured snapshot once. Any changed Format field can
        // change its displayed label; a video/subtitle-only update should not
        // replace an equal derived audio list or trigger preference reapplication.
        val next = observed.extractAudioTracks(context)
        snapshot = java.lang.ref.WeakReference(observed)
        resourceLocales = currentResourceLocales
        displayLocale = currentDisplayLocale
        if (next != tracks) tracks = next
        return tracks
    }
}

internal fun resolvePlaybackTrackLabel(
    preferred: String?,
    formatLabel: String?,
    language: String?,
    codec: String?,
    id: String?,
    index: Int,
): String =
    preferred?.takeIf { it.isNotBlank() }
        ?: formatLabel?.takeIf { it.isNotBlank() }
        ?: language?.takeIf { it.isNotBlank() }
        ?: codec?.takeIf { it.isNotBlank() }
        ?: id?.takeIf { it.isNotBlank() }
        ?: (index.coerceAtLeast(0) + 1).toString()

internal fun shouldUseSoftMatchDolbyVisionDecoder(
    sampleMimeType: String?,
    displaySupportsDolbyVision: () -> Boolean,
): Boolean =
    sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && displaySupportsDolbyVision()

internal fun isDolbyVisionProfile8PqFormat(
    sampleMimeType: String?,
    codecs: String?,
    colorTransfer: Int?,
): Boolean {
    if (
        sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION ||
        colorTransfer != C.COLOR_TRANSFER_ST2084
    ) return false

    return codecs.orEmpty()
        .split(',')
        .asSequence()
        .map { it.trim().lowercase() }
        .any { it.startsWith("dvhe.08.") || it.startsWith("dvh1.08.") }
}

internal fun shouldPromoteDolbyVisionProfile8Support(
    sampleMimeType: String?,
    codecs: String?,
    colorTransfer: Int?,
    displaySupportsDolbyVision: Boolean,
): Boolean = displaySupportsDolbyVision &&
    isDolbyVisionProfile8PqFormat(sampleMimeType, codecs, colorTransfer)

/**
 * Promotes only the format-support bit. Adaptive, tunnelling, hardware and decoder preference
 * capabilities continue to come from Media3's original renderer calculation.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun promoteDolbyVisionSoftMatchCapabilities(
    baseCapabilities: Int,
    hasNativeDolbyVisionDecoder: Boolean,
): Int {
    val formatSupport = RendererCapabilities.getFormatSupport(baseCapabilities)
    if (
        !hasNativeDolbyVisionDecoder ||
        (formatSupport != C.FORMAT_UNSUPPORTED_SUBTYPE &&
            formatSupport != C.FORMAT_EXCEEDS_CAPABILITIES)
    ) return baseCapabilities

    return RendererCapabilities.create(
        C.FORMAT_HANDLED,
        RendererCapabilities.getAdaptiveSupport(baseCapabilities),
        RendererCapabilities.getTunnelingSupport(baseCapabilities),
        RendererCapabilities.getHardwareAccelerationSupport(baseCapabilities),
        RendererCapabilities.getDecoderSupport(baseCapabilities),
    )
}

/**
 * A native Dolby Vision decoder must support the stream profile, but an under-reported level
 * must not disqualify it. Media3's functional-support check intentionally ignores performance
 * limits while still validating the profile; HEVC fallback decoders are not native DV decoders.
 */
internal fun isFunctionallySupportedNativeDolbyVisionDecoder(
    codecMimeType: String,
    functionallySupportsFormat: Boolean,
): Boolean = codecMimeType == MimeTypes.VIDEO_DOLBY_VISION && functionallySupportsFormat

private fun displaySupportsDolbyVision(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    val displayManager = context.getSystemService(Context.DISPLAY_SERVICE)
        as? android.hardware.display.DisplayManager ?: return false
    val display = displayManager.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return false
    if (!display.isHdr) return false
    val hdrCapabilities = display.hdrCapabilities ?: return false
    return hdrCapabilities.supportedHdrTypes.contains(
        android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION,
    )
}

private fun Tracks.extractAudioTracks(context: Context): List<AudioTrack> {
    val tracks = mutableListOf<AudioTrack>()
    val trackNameProvider = CustomDefaultTrackNameProvider(context.resources)
    var idx = 0
    for (group in groups) {
        if (group.type != C.TRACK_TYPE_AUDIO) continue
        val format = group.mediaTrackGroup.getFormat(0)
        val label = resolvePlaybackTrackLabel(
            preferred = trackNameProvider.getTrackName(format),
            formatLabel = format.label,
            language = format.language,
            codec = format.codecs,
            id = format.id,
            index = idx,
        )
        tracks.add(
            AudioTrack(
                index = idx,
                id = format.id ?: idx.toString(),
                label = label,
                language = format.language,
                isSelected = group.isSelected,
                isAudioDescription = (format.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0,
            )
        )
        idx++
    }
    return tracks
}

private fun ExoPlayer.applySubtitleTrackPreferences(
    preferredLanguage: String,
    useForcedSubtitles: Boolean,
    autoSelectionApplied: Boolean,
    hasActiveSubtitle: Boolean,
    useCustomSubtitles: Boolean,
) {
    if ((hasActiveSubtitle || useCustomSubtitles) && autoSelectionApplied) {
        return
    }

    val builder = trackSelectionParameters.buildUpon()
    val resolvedPreferred = exoPreferredTextLanguage(preferredLanguage)

    if (resolvedPreferred == null) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        builder.setPreferredTextLanguage(null)
    } else {
        val userDisabledSubtitles = autoSelectionApplied && !hasActiveSubtitle
        val shouldSuppressExoAutoSelect = useForcedSubtitles && !autoSelectionApplied
        if (!userDisabledSubtitles && !shouldSuppressExoAutoSelect) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        }
        if (!shouldSuppressExoAutoSelect) {
            builder.setPreferredTextLanguage(resolvedPreferred)
        }
    }

    val currentFlags = trackSelectionParameters.ignoredTextSelectionFlags
    val newFlags = if (!useForcedSubtitles) {
        currentFlags or C.SELECTION_FLAG_FORCED
    } else {
        currentFlags and C.SELECTION_FLAG_FORCED.inv()
    }
    builder.setIgnoredTextSelectionFlags(newFlags)
    trackSelectionParameters = builder.build()
}

private fun exoPreferredTextLanguage(preferredLanguage: String): String? {
    val normalized = normalizeLanguageCode(preferredLanguage) ?: return null
    return when (normalized) {
        SubtitleLanguageOption.NONE,
        SubtitleLanguageOption.FORCED,
        -> null
        SubtitleLanguageOption.DEVICE ->
            DeviceLanguagePreferences.preferredLanguageCodes().firstOrNull()
        else -> normalized
    }
}

private fun ExoPlayer.extractSubtitleTracks(context: Context): List<SubtitleTrack> {
    val tracks = mutableListOf<SubtitleTrack>()
    val trackNameProvider = CustomDefaultTrackNameProvider(context.resources)
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != C.TRACK_TYPE_TEXT) continue
        val format = group.mediaTrackGroup.getFormat(0)
        val hasForcedSelectionFlag = (format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0
        tracks.add(
            SubtitleTrack(
                index = idx,
                id = format.id ?: idx.toString(),
                label = resolvePlaybackTrackLabel(
                    preferred = trackNameProvider.getTrackName(format),
                    formatLabel = format.label,
                    language = format.language,
                    codec = format.codecs,
                    id = format.id,
                    index = idx,
                ),
                language = format.language,
                isSelected = group.isSelected,
                isForced = inferForcedSubtitleTrack(
                    label = format.label,
                    language = format.language,
                    trackId = format.id,
                    hasForcedSelectionFlag = hasForcedSelectionFlag,
                ),
            )
        )
        idx++
    }
    return tracks
}

private fun ExoPlayer.selectTrackByIndex(trackType: Int, targetIndex: Int): Boolean {
    return selectTrackByPredicate(trackType, "index=$targetIndex") { idx, _ ->
        idx == targetIndex
    }
}

private fun ExoPlayer.selectTrackByPredicate(
    trackType: Int,
    targetDescription: String,
    predicate: (index: Int, format: Format) -> Boolean,
): Boolean {
    val typeName = if (trackType == C.TRACK_TYPE_AUDIO) "AUDIO" else "TEXT"
    Log.d(TAG, "selectTrack: type=$typeName target=$targetDescription")
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != trackType) continue
        val format = group.mediaTrackGroup.getFormat(0)
        if (!predicate(idx, format)) {
            idx++
            continue
        }
        Log.d(TAG, "selectTrack: found group at idx=$idx, format.id=${format.id}, lang=${format.language}, label=${format.label}")
        val overrideIndices = if (trackType == C.TRACK_TYPE_AUDIO) {
            explicitAudioTrackGroupOverrideIndices(group)
        } else {
            listOf(0)
        }
        trackSelectionParameters = trackSelectionParameters
            .buildUpon()
            .setOverrideForType(
                TrackSelectionOverride(group.mediaTrackGroup, overrideIndices)
            )
            .build()
        Log.d(TAG, "selectTrack: override applied")
        return true
    }
    Log.w(TAG, "selectTrack: no group found for type=$typeName target=$targetDescription (total groups scanned=$idx)")
    return false
}

private val lastInAppTrackDump = java.util.WeakHashMap<ExoPlayer, String>()

private fun ExoPlayer.logCurrentTracks(context: String) {
    Log.d(TAG, "--- logCurrentTracks ($context) ---")
    val textDisabled = trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    Log.d(TAG, "  textDisabled=$textDisabled")

    val groupLines = mutableListOf<Pair<Boolean, String>>()
    for (group in currentTracks.groups) {
        val typeName = when (group.type) {
            C.TRACK_TYPE_AUDIO -> "AUDIO"
            C.TRACK_TYPE_TEXT -> "TEXT"
            C.TRACK_TYPE_VIDEO -> "VIDEO"
            else -> "OTHER(${group.type})"
        }
        if (group.mediaTrackGroup.length <= 0) continue
        val format = group.mediaTrackGroup.getFormat(0)
        val message = "group type=$typeName selected=${group.isSelected} supported=${group.isSupported} " +
            format.toTrackLogSummary(group.type)
        Log.d(TAG, "  $message")
        if (group.type == C.TRACK_TYPE_VIDEO || group.type == C.TRACK_TYPE_AUDIO || group.type == C.TRACK_TYPE_TEXT) {
            groupLines += group.isSelected to message
        }
    }
    Log.d(TAG, "--- end logCurrentTracks ---")

    val dump = "textDisabled=$textDisabled\n" + groupLines.joinToString("\n") { it.second }
    val unchanged = synchronized(lastInAppTrackDump) {
        (lastInAppTrackDump[this] == dump).also { if (!it) lastInAppTrackDump[this] = dump }
    }
    if (unchanged) {
        InAppLogger.debug("ExoPlayer/Android", "tracks context=$context unchanged")
        return
    }
    InAppLogger.debug("ExoPlayer/Android", "tracks context=$context textDisabled=$textDisabled groups=${currentTracks.groups.size}")
    for ((selected, message) in groupLines) {
        if (selected) {
            InAppLogger.info("ExoPlayer/Android", message)
        } else {
            InAppLogger.debug("ExoPlayer/Android", message)
        }
    }
}

internal fun shouldStereoDownmixPcm(
    audioPassthroughEnabled: Boolean,
    appDownmixEnabled: Boolean,
    outputChannels: AudioOutputChannels,
): Boolean = !audioPassthroughEnabled &&
    (!appDownmixEnabled || outputChannels == AudioOutputChannels.CHANNELS_2_0)

@androidx.annotation.OptIn(UnstableApi::class)
internal fun playerBoostLinearGain(level: Float): Float {
    val clamped = level.coerceIn(0f, 2f)
    if (clamped <= 1f) return clamped
    return 10f.pow((clamped - 1f) * PLAYER_MAX_BOOST_DB / 20f)
}

private const val PLAYER_MAX_BOOST_DB = 12f
private const val LIBMPV_VOLUME_MAX = 200

private class PlayerOutputAudioProcessor(
    private val stereoDownmixEnabled: Boolean,
) : BaseAudioProcessor() {
    @Volatile
    var level: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 2f)
        }

    @Volatile
    var nightMode: NightMode = NightMode.OFF

    private var downmix = false
    private var limiterGain = 1f
    private var releaseCoefficient = 0f
    private val frame = FloatArray(MAX_CHANNELS)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        val channels = inputAudioFormat.channelCount
        if (channels <= 0 || channels > MAX_CHANNELS) return AudioProcessor.AudioFormat.NOT_SET
        downmix = stereoDownmixEnabled && (channels == 6 || channels == 8)
        releaseCoefficient = 1f - exp(-1f / (LIMITER_RELEASE_SECONDS * inputAudioFormat.sampleRate))
        return if (downmix) {
            AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
        } else {
            inputAudioFormat
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val inputChannels = inputAudioFormat.channelCount
        val outputChannels = outputAudioFormat.channelCount
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val frames = input.remaining() / (2 * inputChannels)
        val output = replaceOutputBuffer(frames * outputChannels * 2).order(ByteOrder.nativeOrder())
        val gain = playerBoostLinearGain(level)

        if (!downmix && gain == 1f && limiterGain >= 1f) {
            val bytes = frames * inputChannels * 2
            val slice = input.duplicate()
            slice.limit(slice.position() + bytes)
            output.put(slice)
        } else {
            repeat(frames) {
                if (downmix) {
                    readFrame(input, inputChannels)
                    downmixToStereo(inputChannels)
                } else {
                    readFrame(input, inputChannels)
                }
                val frameGain = gain
                var peak = 0f
                for (channel in 0 until outputChannels) {
                    val boosted = frame[channel] * frameGain
                    frame[channel] = boosted
                    val magnitude = abs(boosted)
                    if (magnitude > peak) peak = magnitude
                }
                if (peak * limiterGain > LIMITER_CEILING) {
                    limiterGain = LIMITER_CEILING / peak
                } else {
                    limiterGain += (1f - limiterGain) * releaseCoefficient
                    if (limiterGain > 0.9999f) limiterGain = 1f
                }
                for (channel in 0 until outputChannels) {
                    val sample = (frame[channel] * limiterGain * Short.MAX_VALUE)
                        .roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    output.putShort(sample.toShort())
                }
            }
        }

        input.position(input.limit())
        output.flip()
    }

    private fun readFrame(input: ByteBuffer, channels: Int) {
        for (channel in 0 until channels) {
            frame[channel] = input.short / SHORT_SCALE
        }
    }

    private fun downmixToStereo(channels: Int) {
        val frontLeft = frame[0]
        val frontRight = frame[1]
        val center = frame[2]
        var surroundLeft = frame[4]
        var surroundRight = frame[5]
        if (channels == 8) {
            surroundLeft += frame[6]
            surroundRight += frame[7]
        }
        frame[0] = DOWNMIX_SCALE * (frontLeft + center + SURROUND_COEFFICIENT * surroundLeft)
        frame[1] = DOWNMIX_SCALE * (frontRight + center + SURROUND_COEFFICIENT * surroundRight)
    }

    override fun onFlush() {
        limiterGain = 1f
    }

    override fun onReset() {
        limiterGain = 1f
        downmix = false
    }

    private companion object {
        const val MAX_CHANNELS = 24
        const val SHORT_SCALE = 32768f
        const val LIMITER_CEILING = 0.94f
        const val LIMITER_RELEASE_SECONDS = 0.15f
        const val SURROUND_COEFFICIENT = 0.707f
        const val DOWNMIX_SCALE = 0.8f
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class PcmOnlyAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) return AudioSink.SINK_FORMAT_UNSUPPORTED
        return super.getFormatSupport(format)
    }
}

private fun PlayerView.videoBoundsFraction(
    aspectRatio: Float,
    resizeMode: PlayerResizeMode,
): RectF? {
    val subtitleView = this.subtitleView ?: return null
    val viewWidth = subtitleView.width.toFloat()
    val viewHeight = subtitleView.height.toFloat()
    if (viewWidth <= 0f || viewHeight <= 0f) return null

    videoDisplayBoundsFraction(viewWidth, viewHeight, aspectRatio, resizeMode)?.let { return it }

    val contentFrame = getTag(androidx.media3.ui.R.id.exo_content_frame) as? AspectRatioFrameLayout
        ?: findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
            ?.also { setTag(androidx.media3.ui.R.id.exo_content_frame, it) }
        ?: return null
    val frameWidth = contentFrame.width.toFloat()
    val frameHeight = contentFrame.height.toFloat()
    if (frameWidth <= 0f || frameHeight <= 0f) return null
    if (frameWidth > viewWidth || frameHeight > viewHeight) return null
    val left = contentFrame.x / viewWidth
    val top = contentFrame.y / viewHeight
    return RectF(
        left,
        top,
        left + frameWidth / viewWidth,
        top + frameHeight / viewHeight,
    )
}

/**
 * Layout the app's FFmpeg audio decoder mixes surround audio down to. [normalize] lowers the mix
 * so it cannot clip, at the cost of overall volume.
 */
private data class FfmpegAudioDownmix(
    val channels: AudioOutputChannels,
    val normalize: Boolean,
)

/** One gate per concrete player; accepted audio rebuilds consume late duplicate errors
 * from the old player, but a newly built player's first error is still real. */
internal class AudioDecoderRecoveryGate {
    private var recoveryScheduled = false

    fun markScheduled(trackType: Int) {
        if (trackType == C.TRACK_TYPE_AUDIO) recoveryScheduled = true
    }

    fun shouldIgnore(trackType: Int, isDecoderFailure: Boolean): Boolean =
        recoveryScheduled && trackType == C.TRACK_TYPE_AUDIO && isDecoderFailure
}

internal data class AudioRendererSelection(
    val bluetoothOutput: Boolean,
    val configuredPriority: Int,
    val activePriority: Int,
)

internal fun selectAudioRendererPriority(
    bluetoothOutput: Boolean,
    configuredDecoderPriority: Int,
    overridePriority: Int?,
): AudioRendererSelection {
    val configured = if (bluetoothOutput) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        else configuredDecoderPriority
    return AudioRendererSelection(bluetoothOutput, configured, overridePriority ?: configured)
}

internal data class RendererDecoderPriorityFallback(
    val trackType: Int,
    val priority: Int,
)

internal fun decoderPriorityFallbackForRendererFailure(
    failedRendererType: Int,
    configuredVideoPriority: Int,
    activeVideoPriority: Int,
    audioSelection: AudioRendererSelection,
    audioFallbackAlreadyAttempted: Boolean,
    isDecoderFailure: Boolean,
): RendererDecoderPriorityFallback? {
    val configuredPriority: Int
    val activePriority: Int
    when (failedRendererType) {
        C.TRACK_TYPE_VIDEO -> {
            configuredPriority = configuredVideoPriority
            activePriority = activeVideoPriority
        }
        C.TRACK_TYPE_AUDIO -> {
            if (audioFallbackAlreadyAttempted) return null
            configuredPriority = audioSelection.configuredPriority
            activePriority = audioSelection.activePriority
        }
        else -> return null
    }
    val fallbackPriority = decoderPriorityFallbackAfterFailure(
        configuredPriority = configuredPriority,
        activePriority = activePriority,
        isDecoderFailure = isDecoderFailure,
    ) ?: return null
    return RendererDecoderPriorityFallback(failedRendererType, fallbackPriority)
}

internal fun decoderPriorityFallbackAfterFailure(
    configuredPriority: Int,
    activePriority: Int,
    isDecoderFailure: Boolean,
): Int? {
    if (!isDecoderFailure || activePriority != configuredPriority) return null
    return when (configuredPriority) {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON ->
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER ->
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        else -> null
    }
}

internal fun shouldApplyPendingSubtitleTrackSelection(
    pendingTrackIndex: Int,
    hasTrackGroups: Boolean,
    hasTextTracks: Boolean,
): Boolean = hasTrackGroups && (pendingTrackIndex < 0 || hasTextTracks)

internal fun subtitleTrackIndexForReload(
    selectedTrackIndex: Int,
    hasTextTracks: Boolean,
    textTrackTypeDisabled: Boolean,
): Int? = when {
    !hasTextTracks -> null
    selectedTrackIndex >= 0 -> selectedTrackIndex
    textTrackTypeDisabled -> -1
    else -> null
}

internal fun playbackSpeedToRestoreAfterRebuild(speed: Float): Float? =
    speed.takeIf { it.isFinite() && it > 0f && it != 1f }

internal fun softwareVideoRendererInsertionIndex(
    extensionRendererMode: Int,
    rendererCount: Int,
): Int? = when (extensionRendererMode) {
    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF -> null
    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON -> rendererCount
    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER -> 0
    else -> null
}

@androidx.annotation.OptIn(UnstableApi::class)
private class FrameMonitoringPlayerView(
    context: Context,
    onFrameMetadata: (Long, Long, Float) -> Unit,
) : PlayerView(context) {
    @Volatile
    private var frameMetadataCallback = onFrameMetadata

    private var monitoredPlayer: ExoPlayer? = null
    private var attachedFrameMetadataListener: VideoFrameMetadataListener? = null

    fun updateFrameMetadataCallback(callback: (Long, Long, Float) -> Unit) {
        frameMetadataCallback = callback
    }

    override fun setPlayer(player: Player?) {
        val nextPlayer = player as? ExoPlayer
        val previousPlayer = monitoredPlayer
        if (previousPlayer !== nextPlayer) {
            if (previousPlayer != null) {
                attachedFrameMetadataListener?.let(previousPlayer::clearVideoFrameMetadataListener)
            }
            attachedFrameMetadataListener = null
            super.setPlayer(player)
            monitoredPlayer = nextPlayer
            if (nextPlayer != null) {
                // Capture the player in this listener instance. A delayed callback from a detached
                // player must never be attributed to the replacement player.
                val listener = VideoFrameMetadataListener { presentationTimeUs, _, format, _ ->
                    // Media3 invokes this listener on its playback thread. Do not read Player
                    // properties here; the callback only forwards renderer-provided metadata.
                    frameMetadataCallback(
                        presentationTimeUs,
                        SystemClock.elapsedRealtime(),
                        format.frameRate,
                    )
                }
                attachedFrameMetadataListener = listener
                // PlayerView owns the output surface, so it is also the correct owner for this
                // Media3 listener. Both MediaCodecVideoRenderer and DecoderVideoRenderer (Nuvio's
                // FFmpeg software renderer) handle the metadata-listener renderer message.
                nextPlayer.setVideoFrameMetadataListener(listener)
            }
        } else {
            super.setPlayer(player)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class SubtitleOffsetRenderersFactory(
    context: Context,
    private val subtitleDelayUsProvider: () -> Long,
    private val audioDelayUsProvider: () -> Long,
    private val audioAmplificationDbProvider: () -> Int,
    private val audioDownmix: FfmpegAudioDownmix?,
    private val forceSoftwareVideoDecoding: Boolean,
    private val audioExtensionRendererMode: Int,
    private val centerMixLevelDbProvider: () -> Int,
    private val onFfmpegAudioRenderer: (FfmpegAudioRenderer?) -> Unit,
    private val shouldNormalizeCuePositionProvider: () -> Boolean,
    private val shouldStripSdhProvider: () -> Boolean,
    private val volumeBoostAudioProcessor: PlayerOutputAudioProcessor,
    private val audioPassthroughEnabled: Boolean,
    private val audioSyncSourceKey: Any,
    private val fixRtlCueText: (Cue) -> Cue,
    private val presentCues: (List<Cue>) -> List<Cue>,
    private val videoBoundsFractionProvider: () -> RectF?,
    private val excludedVideoMediaCodecs: Set<FailedMediaCodecIdentity>,
    private val excludedAudioMediaCodecs: Set<FailedMediaCodecIdentity>,
    private val mapDV7ToHevc: Boolean,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        // Fork: 16-bit output (PlayerOutputAudioProcessor works on PCM16) and the PCM-only sink
        // unless passthrough is on. Upstream's amplification runs first, the fork's processor
        // (downmix, volume boost, peak limiter) last so its limiter also catches the gain.
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(
                arrayOf(
                    GainAudioProcessor(audioAmplificationDbProvider),
                    volumeBoostAudioProcessor,
                    NightModeAudioProcessor {
                        volumeBoostAudioProcessor.nightMode
                    },
                ),
            )
            .build()
        val configuredSink = if (audioPassthroughEnabled) sink else PcmOnlyAudioSink(sink)
        // The tap checks an active fallback before inspecting or copying decoded buffers.
        return AudioSyncTaps.wrapAudioSink(configuredSink, audioSyncSourceKey)
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        val failureAwareCodecSelector = FailedMediaCodecSelector(
            delegate = mediaCodecSelector,
            excludedCodecs = excludedVideoMediaCodecs,
        )
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            failureAwareCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            out,
        )
        // Preserve the platform renderer's position and the factory's codec configuration.
        // Only decoder lookup is specialized; software/extension renderer priority is unchanged.
        val platformRendererIndex = out.indexOfFirst {
            it.javaClass == MediaCodecVideoRenderer::class.java
        }
        if (platformRendererIndex >= 0) {
            val videoRendererBuilder = MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(getCodecAdapterFactory())
                .setMediaCodecSelector(failureAwareCodecSelector)
                .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                .setEnableDecoderFallback(enableDecoderFallback)
                .setEventHandler(eventHandler)
                .setEventListener(eventListener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
            out[platformRendererIndex] = DolbyVisionSoftMatchVideoRenderer(
                context = context,
                builder = videoRendererBuilder,
                mapDV7ToHevc = mapDV7ToHevc,
            )
        }
        val softwareRendererIndex = softwareVideoRendererInsertionIndex(extensionRendererMode, out.size)
            ?: return
        out.add(
            softwareRendererIndex,
            SoftwareVideoRenderer(
                allowedVideoJoiningTimeMs,
                eventHandler,
                eventListener,
                MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
                forceSoftwareVideoDecoding,
            ),
        )
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val startIndex = out.size
        val failureAwareCodecSelector = FailedMediaCodecSelector(
            delegate = mediaCodecSelector,
            excludedCodecs = excludedAudioMediaCodecs,
        )
        super.buildAudioRenderers(
            context,
            audioExtensionRendererMode,
            DolbyFreeMediaCodecSelector(failureAwareCodecSelector),
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        val ffmpegRenderer = out.subList(startIndex, out.size).filterIsInstance<FfmpegAudioRenderer>().firstOrNull()
        ffmpegRenderer?.run {
            if (audioDownmix != null) {
                setAudioOutputChannels(audioDownmix.channels.ffmpegLayoutName, audioDownmix.channels.channelCount)
                setDownmixNormalizationEnabled(audioDownmix.normalize)
            } else {
                setAudioOutputChannels(null, 0)
                setDownmixNormalizationEnabled(false)
            }
            setCenterMixLevelDb(centerMixLevelDbProvider())
        }
        onFfmpegAudioRenderer(ffmpegRenderer)
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: android.os.Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val normalizingOutput = CueNormalizingTextOutput(
            delegate = output,
            shouldNormalizeCuePositionProvider = shouldNormalizeCuePositionProvider,
            shouldStripSdhProvider = shouldStripSdhProvider,
            fixRtlCueText = fixRtlCueText,
            presentCues = presentCues,
            videoBoundsFractionProvider = videoBoundsFractionProvider,
        )
        val startIndex = out.size
        super.buildTextRenderers(context, normalizingOutput, outputLooper, extensionRendererMode, out)
        for (index in startIndex until out.size) {
            out[index] = SubtitleOffsetRenderer(
                baseRenderer = out[index],
                subtitleDelayUsProvider = subtitleDelayUsProvider,
                audioDelayUsProvider = audioDelayUsProvider,
            )
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class DolbyVisionSoftMatchVideoRenderer(
    private val context: Context,
    builder: MediaCodecVideoRenderer.Builder,
    private val mapDV7ToHevc: Boolean,
) : MediaCodecVideoRenderer(builder) {
    private var requiresTunnelingDecoder: Boolean = false

    override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
        requiresTunnelingDecoder = getConfiguration().tunneling
        super.onEnabled(joining, mayRenderStartOfStream)
    }

    override fun onDisabled() {
        try {
            super.onDisabled()
        } finally {
            requiresTunnelingDecoder = false
        }
    }

    override fun supportsFormat(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
    ): Int {
        val baseCapabilities = super.supportsFormat(mediaCodecSelector, format)
        // Avoid a DisplayManager query for ordinary SDR, HDR10, HLG and non-DV tracks.
        if (
            !isDolbyVisionProfile8PqFormat(
                sampleMimeType = format.sampleMimeType,
                codecs = format.codecs,
                colorTransfer = format.colorInfo?.colorTransfer,
            ) ||
            !displaySupportsDolbyVision(context)
        ) {
            return baseCapabilities
        }

        // Media3's static supportsFormat lookup filters soft-matched decoders by the device's
        // advertised profile/level. The runtime renderer lookup above deliberately retains them.
        // Keep the two paths coherent for Profile 8 PQ when a native DV decoder is present.
        val hasNativeDolbyVisionDecoder = MediaCodecUtil.getDecoderInfosSoftMatch(
            mediaCodecSelector,
            format,
            format.drmInitData != null,
            /* requiresTunnelingDecoder= */ false,
        ).any {
                isFunctionallySupportedNativeDolbyVisionDecoder(
                    codecMimeType = it.codecMimeType,
                    functionallySupportsFormat = it.isFormatFunctionallySupported(context, format),
                )
            }
        return promoteDolbyVisionSoftMatchCapabilities(
            baseCapabilities,
            hasNativeDolbyVisionDecoder,
        )
    }

    override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> {
        if (!shouldUseSoftMatchDolbyVisionDecoder(format.sampleMimeType) {
                displaySupportsDolbyVision(context)
            }
        ) {
            return super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
        }

        // Media3 1.11.1 now includes backward-compatible DV Profile 7 -> HEVC
        // fallback in its standard soft-match lookup. Keep Nuvio's existing opt-in setting:
        // when disabled, query only native Dolby Vision decoders for Profile 7.
        val isProfile7 = exoDolbyVisionProfile(format.codecs) == "Profile 7"
        val sampleMimeType = format.sampleMimeType
            ?: return super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
        val decoderInfos = if (isProfile7 && !mapDV7ToHevc) {
            mediaCodecSelector.getDecoderInfos(
                sampleMimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder,
            )
        } else {
            MediaCodecUtil.getDecoderInfosSoftMatch(
                mediaCodecSelector,
                format,
                requiresSecureDecoder,
                requiresTunnelingDecoder,
            )
        }
        return if (decoderInfos.isEmpty()) {
            super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
        } else {
            MediaCodecUtil.getDecoderInfosSortedByFormatSupport(context, decoderInfos, format)
        }
    }
}

/**
 * Hides the crashing platform Dolby decoders (e.g. `c2.dolby.eac3.decoder.eac3`) from the
 * MediaCodec audio renderer so the bundled ffmpeg extension renderer handles AC-3/E-AC-3
 * (including E-AC-3 JOC) from the very first prepare attempt instead of failing once and retrying.
 */
@androidx.annotation.OptIn(UnstableApi::class)
private class DolbyFreeMediaCodecSelector(
    private val delegate: MediaCodecSelector,
) : MediaCodecSelector {
    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val decoderInfos = delegate.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder,
        )
        if (mimeType != MimeTypes.AUDIO_AC3 &&
            mimeType != MimeTypes.AUDIO_E_AC3 &&
            mimeType != MimeTypes.AUDIO_E_AC3_JOC
        ) {
            return decoderInfos
        }
        return decoderInfos.filterNot { it.name.contains("dolby", ignoreCase = true) }
    }
}

internal class CueNormalizingTextOutput(
    private val delegate: TextOutput,
    private val shouldNormalizeCuePositionProvider: () -> Boolean,
    private val shouldStripSdhProvider: () -> Boolean,
    private val fixRtlCueText: (Cue) -> Cue,
    private val presentCues: (List<Cue>) -> List<Cue>,
    private val videoBoundsFractionProvider: () -> RectF?,
) : TextOutput {
    override fun onCues(cueGroup: CueGroup) {
        val processed = cueGroup.cues.mapNotNull(::processCue)
        delegate.onCues(CueGroup(presentCues(processed), cueGroup.presentationTimeUs))
    }

    @Deprecated("Uses the deprecated Media3 callback for text outputs.")
    override fun onCues(cues: List<Cue>) {
        delegate.onCues(presentCues(cues.mapNotNull(::processCue)))
    }

    private fun processCue(cue: Cue): Cue? {
        var processed = fixRtlCueText(cue)
        if (shouldStripSdhProvider()) {
            val text = processed.text?.toString() ?: return processed
            val filtered = SubtitleSdhFilter.filter(text) ?: return null
            if (filtered != text) {
                processed = processed.buildUpon().setText(filtered).build()
            }
        }
        if (shouldNormalizeCuePositionProvider()) {
            processed = normalizeCuePosition(processed)
        }
        if (processed.bitmap != null) {
            val bounds = videoBoundsFractionProvider()
            if (bounds != null && bounds.width() > 0f && bounds.height() > 0f) {
                val isIdentity = bounds.left == 0f && bounds.top == 0f
                    && bounds.width() == 1f && bounds.height() == 1f
                if (!isIdentity) {
                    processed = remapBitmapCueToVideoBounds(processed, bounds)
                }
            }
        }
        return processed
    }

    private fun normalizeCuePosition(cue: Cue): Cue {
        if (cue.bitmap != null || cue.verticalType != Cue.TYPE_UNSET || cue.line == Cue.DIMEN_UNSET) {
            return cue
        }
        return cue.buildUpon()
            .setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
            .setLineAnchor(Cue.TYPE_UNSET)
            .build()
    }

}

@androidx.annotation.OptIn(UnstableApi::class)
private class SubtitleOffsetRenderer(
    baseRenderer: Renderer,
    private val subtitleDelayUsProvider: () -> Long,
    private val audioDelayUsProvider: () -> Long,
) : ForwardingRenderer(baseRenderer) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        // The audio delay moves video ahead of the audio clock; subtitles follow the video.
        val adjustedPositionUs = (positionUs + audioDelayUsProvider() - subtitleDelayUsProvider()).coerceAtLeast(0L)
        super.render(adjustedPositionUs, elapsedRealtimeUs)
    }
}

private fun diagnosticElapsedSince(startedAtMs: Long): Long =
    if (startedAtMs <= 0L) -1L else (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)

private fun diagnosticPlaybackSource(value: String): String = runCatching {
    val uri = Uri.parse(value)
    val host = uri.host.orEmpty()
    val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
    "scheme=${uri.scheme ?: "none"},host=${host.ifBlank { "none" }},port=${uri.port},loopback=$isLoopback"
}.getOrDefault("unparseable")

private fun isLoopbackPlaybackSource(value: String): Boolean = runCatching {
    when (Uri.parse(value).host.orEmpty().lowercase()) {
        "127.0.0.1", "localhost", "::1", "[::1]" -> true
        else -> false
    }
}.getOrDefault(false)

private fun diagnosticPlayerMessage(value: String?): String =
    sanitizeMpvErrorText(value) ?: "none"

private fun diagnosticThrowableChain(value: Throwable): String =
    generateSequence(value) { it.cause }
        .take(6)
        .joinToString(" -> ") { error ->
            "${error.javaClass.simpleName}:${diagnosticPlayerMessage(error.message)}"
        }
        .let(::diagnosticPlayerMessage)

internal fun diagnosticThrowableStackTrace(value: Throwable): String =
    generateSequence(value) { it.cause }
        .take(4)
        .joinToString(" <- ") { error ->
            val errorType = error.javaClass.simpleName
                .takeIf(String::isNotBlank)
                ?: error.javaClass.superclass?.simpleName?.takeIf(String::isNotBlank)
                ?: error.javaClass.name.substringAfterLast('.')
            val frames = try {
                error.stackTrace.take(18).joinToString(",") { frame ->
                    "${frame.className}.${frame.methodName}:${frame.lineNumber}"
                }.ifBlank { "empty" }
            } catch (diagnosticFailure: Throwable) {
                "unavailable:${diagnosticFailure.javaClass.simpleName}"
            }
            "$errorType[$frames]"
        }

internal fun shouldUseExplicitStartPosition(startPositionMs: Long?): Boolean =
    startPositionMs != null && startPositionMs > 0L


/** Renderer/source classification from Media3, without relying on unstable stack-trace text. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun PlaybackException.playbackFailureDiagnosticContext(): String {
    val exoError = this as? ExoPlaybackException ?: return "type=non-exoplayer"
    val typeName = when (exoError.type) {
        ExoPlaybackException.TYPE_SOURCE -> "source"
        ExoPlaybackException.TYPE_RENDERER -> "renderer"
        ExoPlaybackException.TYPE_UNEXPECTED -> "unexpected"
        ExoPlaybackException.TYPE_REMOTE -> "remote"
        else -> "unknown"
    }
    val format = exoError.rendererFormat
    val trackType = when {
        format?.sampleMimeType?.startsWith("video/") == true -> C.TRACK_TYPE_VIDEO
        format?.sampleMimeType?.startsWith("audio/") == true -> C.TRACK_TYPE_AUDIO
        else -> C.TRACK_TYPE_UNKNOWN
    }
    val trackName = when (trackType) {
        C.TRACK_TYPE_VIDEO -> "video"
        C.TRACK_TYPE_AUDIO -> "audio"
        else -> "unknown"
    }
    return "type=$typeName track=$trackName renderer=${exoError.rendererName ?: "none"} " +
        "rendererIndex=${exoError.rendererIndex} " +
        "mime=${format?.sampleMimeType ?: "none"} codecs=${format?.codecs ?: "none"} " +
        "format=${format?.toTrackLogSummary(trackType) ?: "none"} " +
        "formatSupport=${exoError.rendererFormatSupport}"
}

internal class SubtitleRequestHeaderDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val externalSubtitlesProvider: () -> List<com.nuvio.app.features.streams.StreamSubtitle>,
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        SubtitleRequestHeaderDataSource(
            upstream = upstreamFactory.createDataSource(),
            externalSubtitlesProvider = externalSubtitlesProvider,
        )
}

internal class SubtitleRequestHeaderDataSource(
    private val upstream: DataSource,
    private val externalSubtitlesProvider: () -> List<com.nuvio.app.features.streams.StreamSubtitle>,
) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        // The player and its MediaSourceFactory can outlive a stream's refreshed subtitle
        // metadata. Read the current list for each request instead of capturing a stale snapshot.
        val subtitle = externalSubtitlesProvider().find { it.url == url }
        val headers = subtitle?.headers
        
        return if (headers.isNullOrEmpty()) {
            upstream.open(dataSpec)
        } else {
            val mergedHeaders = dataSpec.httpRequestHeaders.toMutableMap()
            headers.forEach { (key, value) ->
                mergedHeaders[key] = value
            }
            upstream.open(dataSpec.buildUpon().setHttpRequestHeaders(mergedHeaders).build())
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        upstream.close()
    }
}

private fun exoVideoCodec(video: Format?): String? {
    if (video == null) return null
    val mime = video.sampleMimeType
    // For Dolby Vision the mime is always video/dolby-vision regardless of the base codec.
    // Resolve the actual base codec from the codecs string prefix.
    if (mime == MimeTypes.VIDEO_DOLBY_VISION) {
        val c = video.codecs.orEmpty().lowercase()
        return when {
            c.startsWith("dvhe") || c.startsWith("dvh1") -> "HEVC"
            c.startsWith("dvav") || c.startsWith("dva1") -> "AVC"
            c.startsWith("dav1") -> "AV1"
            else -> "HEVC" // safe default for unknown DV profiles
        }
    }
    return CustomDefaultTrackNameProvider.resolveCodecName(mime, video.codecs)
}

private fun Format.hdrFormats(): List<String> =
    exoPlaybackHdrBadges(
        sampleMimeType = sampleMimeType,
        codecs = codecs,
        colorTransfer = colorInfo?.colorTransfer ?: Format.NO_VALUE,
    )

private val DTS_HD_MA_LABEL = Regex("""\b(ma|master audio)\b""")

private fun exoAudioProfiles(audio: Format?): List<String> {
    if (audio == null) return emptyList()
    val mime = audio.sampleMimeType.orEmpty().lowercase()
    val codecs = audio.codecs.orEmpty().lowercase()
    val label = audio.label.orEmpty().lowercase()
    val combined = "$codecs $label"
    return buildList {
        if (combined.contains("atmos")) add("Atmos")
        if (combined.contains("dts:x") || combined.contains("dtsx")
            || mime == MimeTypes.AUDIO_DTS_X) add("DTS:X")
        val isDtsHd = combined.contains("dts-hd") || combined.contains("dtshd")
            || codecs.startsWith("dtsh") || codecs.startsWith("dtsl")
        if (codecs.startsWith("dtsl") || (isDtsHd && DTS_HD_MA_LABEL.containsMatchIn(combined))) add("DTS-HD MA")
        else if (isDtsHd) add("DTS-HD")
    }
}

private fun Format.exoBitDepth(): Int? {
    colorInfo?.lumaBitdepth?.takeIf { it > 0 }?.let { return it }
    val c = codecs.orEmpty().lowercase()
    return when {
        c.startsWith("hev1.2.") || c.startsWith("hvc1.2.") -> 10
        c.contains("dvhe") || c.contains("dvh1") -> 10 // DV profile 5/7/8: 10-bit HEVC
        c.startsWith("dav1") -> 10 // DV profile 10: 10-bit AV1
        // dvav/dva1 (DV profile 9) is 8-bit AVC — no fallback needed
        else -> null
    }
}

internal fun resolveMpvAssForceMargins(
    resizeMode: PlayerResizeMode,
    videoZoomScale: Float,
): Boolean = resizeMode == PlayerResizeMode.Zoom || videoZoomScale > 1.001f
