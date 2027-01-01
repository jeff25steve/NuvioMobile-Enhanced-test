package com.nuvio.app.features.player.aiostreams

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.PlayerView
import com.nuvio.app.features.player.SubtitleStyleState
import com.nuvio.app.features.player.replaceInnermostExtractor
import `is`.xyz.mpv.Utils
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext

internal object Extractors {
    const val ANY_TRACK = "*"
}

internal object AiostreamsAss {
    val isAvailable: Boolean by lazy {
        runCatching {
            System.loadLibrary("mpv")
            System.loadLibrary("aiostreams_ass")
            true
        }.onFailure { Log.w(TAG, "libmpv's libass is unavailable", it) }.getOrDefault(false)
    }

    const val TAG = "AiostreamsAss"
}

@OptIn(UnstableApi::class)
internal class AiostreamsAssEngine(
    context: Context,
    private val tunneling: Boolean,
) : Player.Listener, ComponentCallbacks2 {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val fontsDir = File(this.context.cacheDir, "attached-fonts")
    private val ass = AssSurface(context) { fallbackFont(this.context) }
    private val noText = object : TextSink {
        override fun track(track: String, parser: SampleParser) = Unit

        override fun sample(track: String, timeUs: Long, data: ByteArray) = Unit
    }
    private val events = object : MatroskaEvents {
        override fun skipping(uri: Uri, position: Long, length: Long) = Unit

        override fun attachments(uri: Uri, position: Long, length: Long?) {
            main.post { loadFonts(uri, position, length) }
        }
    }

    @Volatile
    private var readBack: String? = Extractors.ANY_TRACK

    @Volatile
    private var shown = false

    private var fontSource: DataSource.Factory? = null
    private var fonts: AttachedFonts? = null
    private var player: ExoPlayer? = null
    private var frameOwner: Any? = null
    private var frameMetadataListener: VideoFrameMetadataListener? = null
    private var stage: PlayerView? = null
    private var embeddedKey: String? = null
    private var externalKey: String? = null
    private val externalGeneration = NativeAssExternalGeneration()
    private var layout = AssLayout()
    private var sentLayout: AssLayout? = null
    private var style = SubtitleStyleState.DEFAULT
    private var released = false

    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        stage?.let(::measureStage)
        true
    }

    private val clock = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val player = player ?: return
            val owner = frameOwner ?: return
            if (!tunneling || !player.isPlaying) return
            if (ass.needsFrameFallback(owner, System.nanoTime(), FRAMES_STOPPED_NS)) {
                assPresentationUsFromPositionMs(player.currentPosition)?.let {
                    ass.renderFallback(owner, it, frameTimeNanos, System.nanoTime(), FRAMES_STOPPED_NS)
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        fontsDir.deleteRecursively()
        if (smallDevice(this.context)) ass.setCacheLimit(SMALL_ASS_CACHE_MB)
        this.context.registerComponentCallbacks(this)
    }

    fun reset(fontSource: DataSource.Factory) {
        externalGeneration.invalidate()
        frameOwner?.let(ass::retireFrameOwner)
        this.fontSource = fontSource
        closeFonts()
        readBack = Extractors.ANY_TRACK
        shown = false
        embeddedKey = null
        externalKey = null
        ass.reset()
    }

    fun extractors(base: ExtractorsFactory): ExtractorsFactory = object : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> = wrapped(base.createExtractors(), null)

        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
            wrapped(base.createExtractors(uri, responseHeaders), uri)

        private fun wrapped(extractors: Array<Extractor>, uri: Uri?): Array<Extractor> {
            extractors.forEachIndexed { index, extractor ->
                if (extractor.underlyingImplementation is MatroskaExtractor) {
                    extractors[index] = extractor.replaceInnermostExtractor(
                        MatroskaReader(SubtitleSink(ass.sink(), noText), { readBack }, uri, events),
                    )
                }
            }
            return extractors
        }
    }

    fun scripts(): SubtitleParser.Factory = object : SubtitleParser.Factory {
        private val parsers = DefaultSubtitleParserFactory()

        override fun supportsFormat(format: Format) = isAss(format) || parsers.supportsFormat(format)

        override fun getCueReplacementBehavior(format: Format) =
            if (isAss(format)) Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE else parsers.getCueReplacementBehavior(format)

        override fun create(format: Format): SubtitleParser {
            if (!isAss(format)) return parsers.create(format)
            val key = configKey(format)
            return object : SubtitleParser {
                override fun parse(
                    data: ByteArray,
                    offset: Int,
                    length: Int,
                    outputOptions: SubtitleParser.OutputOptions,
                    output: Consumer<CuesWithTiming>,
                ) {
                    if (length > 0) ass.addScript(key, data.copyOfRange(offset, offset + length))
                }

                override fun getCueReplacementBehavior() = Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE
            }
        }
    }

    fun bind(player: ExoPlayer) {
        if (released) return
        this.player?.let(::unbind)
        this.player = player
        val owner = ass.beginFrameOwner()
        frameOwner = owner
        val metadataListener = VideoFrameMetadataListener { presentationTimeUs, releaseTimeNs, _, _ ->
            ass.render(owner, presentationTimeUs, releaseTimeNs, metadataArrivalNs = System.nanoTime())
        }
        frameMetadataListener = metadataListener
        player.setVideoFrameMetadataListener(metadataListener)
        player.addListener(this)
        onVideoSizeChanged(player.videoSize)
        onTracksChanged(player.currentTracks)
        updateClock()
    }

    fun unbind(player: ExoPlayer) {
        if (this.player !== player) return
        frameOwner?.let(ass::retireFrameOwner)
        frameOwner = null
        Choreographer.getInstance().removeFrameCallback(clock)
        frameMetadataListener?.let(player::clearVideoFrameMetadataListener)
        frameMetadataListener = null
        player.removeListener(this)
        this.player = null
    }

    fun attach(view: PlayerView) {
        if (released) return
        if (stage !== view) {
            stage?.viewTreeObserver?.removeOnPreDrawListener(preDraw)
            stage = view
            view.viewTreeObserver.addOnPreDrawListener(preDraw)
        }
        val overlay = ass.view
        if (overlay.parent !== view) {
            (overlay.parent as? ViewGroup)?.removeView(overlay)
            val index = view.subtitleView?.let(view::indexOfChild)?.takeIf { it >= 0 } ?: view.childCount
            view.addView(overlay, index, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        measureStage(view)
    }

    fun setStyle(style: SubtitleStyleState) {
        if (this.style == style) return
        this.style = style
        updateLayout()
    }

    fun setSubtitleDelayMs(delayMs: Int) {
        ass.setSubtitleDelayUs(delayMs * 1000L)
    }

    suspend fun showExternal(
        url: String,
        headers: Map<String, String>,
        admit: () -> Boolean,
    ): Boolean {
        if (released || !admit()) return false
        val ticket = externalGeneration.begin()
        val job = currentCoroutineContext()[Job]
        val current = externalGeneration.admission(ticket, job, admit)
        val script = try {
            prepareNativeExternalAssScript(url, headers, current)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Log.w(AiostreamsAss.TAG, "couldn't load the external subtitle")
            return false
        } ?: return false
        if (released || !current()) return false
        // This is the existing enqueue contract, not confirmation of native parse.
        // The worker checks this same selection and file generation before parsing.
        ass.addExternalScript(EXTERNAL_KEY, script, current)
        externalKey = EXTERNAL_KEY
        readBack = null
        show()
        return true
    }

    fun clearExternal() {
        externalGeneration.invalidate()
        if (externalKey == null) return
        externalKey = null
        ass.removeScript(EXTERNAL_KEY)
        show()
    }

    fun release() {
        externalGeneration.invalidate()
        if (released) return
        player?.let(::unbind)
        stage?.viewTreeObserver?.removeOnPreDrawListener(preDraw)
        stage = null
        (ass.view.parent as? ViewGroup)?.removeView(ass.view)
        released = true
        context.unregisterComponentCallbacks(this)
        closeFonts()
        ass.release()
    }

    override fun onRenderedFirstFrame() {
        shown = true
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        updateClock()
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        // Player rebuilds can initially report VideoSize.UNKNOWN. Clear the old source geometry
        // instead of showing a new ASS track against the previous video's subtitle coordinate space.
        val dimensions = assVideoDimensionsFromSize(videoSize)
        layout = layout.copy(
            videoWidth = dimensions?.width ?: 0,
            videoHeight = dimensions?.height ?: 0,
        )
        updateLayout()
        // Re-select only after valid dimensions arrive; never render against the previous source.
        show()
    }

    override fun onTracksChanged(tracks: Tracks) {
        val format = tracks.groups.firstNotNullOfOrNull { group ->
            if (group.type != C.TRACK_TYPE_TEXT || !group.isSelected) return@firstNotNullOfOrNull null
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
        }
        val id = format?.id?.substringAfter(':')
        embeddedKey = when {
            format == null || !isAss(format) -> null
            id.isNullOrEmpty() -> configKey(format)
            else -> id
        }
        if (!tracks.isEmpty) readBack = id?.takeIf { it.isNotEmpty() && externalKey == null }
        show()
    }

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) ass.setCacheLimit(SHORT_ASS_CACHE_MB)
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        ass.setCacheLimit(SHORT_ASS_CACHE_MB)
    }

    private fun show() {
        val key = (externalKey ?: embeddedKey).takeIf {
            hasUsableAssVideoGeometry(layout.videoWidth, layout.videoHeight)
        }
        ass.select(key)
    }

    private fun updateClock() {
        Choreographer.getInstance().removeFrameCallback(clock)
        if (tunneling && player?.isPlaying == true) Choreographer.getInstance().postFrameCallback(clock)
    }

    private fun loadFonts(uri: Uri, position: Long, length: Long?) {
        if (released || fonts != null) return
        val source = fontSource ?: return
        val dir = File(fontsDir, System.nanoTime().toString())
        fonts = AttachedFonts(source, uri, position, length, ass.sink(), dir, ::fontsMayLoad).also { it.start() }
    }

    private fun closeFonts() {
        fonts?.close()
        fonts = null
        fontsDir.deleteRecursively()
    }

    private fun fontsMayLoad(bytes: Long) = bytes <= SMALL_FONTS_BYTES || shown

    private fun measureStage(view: PlayerView) {
        val frame = view.findViewById<View>(androidx.media3.ui.R.id.exo_content_frame) ?: return
        if (view.width <= 0 || view.height <= 0 || frame.width <= 0 || frame.height <= 0) return
        val left = frame.left + frame.translationX + frame.pivotX * (1 - frame.scaleX)
        val top = frame.top + frame.translationY + frame.pivotY * (1 - frame.scaleY)
        val video = Rect(
            left.roundToInt(),
            top.roundToInt(),
            (left + frame.width * frame.scaleX).roundToInt(),
            (top + frame.height * frame.scaleY).roundToInt(),
        )
        if (layout.stageWidth == view.width && layout.stageHeight == view.height && layout.video == video) return
        layout = layout.copy(stageWidth = view.width, stageHeight = view.height, video = video)
        updateLayout()
    }

    private fun updateLayout() {
        val next = layout.copy(
            scale = style.fontSizeSp / DEFAULT_FONT_SIZE_SP,
            position = (100.0 - (style.bottomOffset - DEFAULT_BOTTOM_OFFSET) / 10.0).coerceIn(0.0, 150.0),
            forceMargins = false,
            style = assStyle(style),
        )
        layout = next
        if (next == sentLayout) return
        sentLayout = next
        ass.setLayout(next)
    }

    private companion object {
        const val EXTERNAL_KEY = "+external"
        const val FRAMES_STOPPED_NS = 100_000_000L
        const val SMALL_FONTS_BYTES = 8L shl 20
        const val SMALL_ASS_CACHE_MB = 32
        const val SHORT_ASS_CACHE_MB = 8
        const val SMALL_DEVICE_BYTES = 3_400_000_000L
        const val DEFAULT_FONT_SIZE_SP = 18.0
        const val DEFAULT_BOTTOM_OFFSET = 20
        const val ASS_SHADOW_ARGB = 0xB3000000.toInt()

        fun configKey(format: Format) = "cfg:" + (format.label ?: format.language ?: "")

        fun fallbackFont(context: Context): File {
            runCatching { Utils.copyAssets(context) }
            return File(context.filesDir, "subfont.ttf").takeIf { it.isFile } ?: File("/system/fonts/Roboto-Regular.ttf")
        }

        fun smallDevice(context: Context): Boolean {
            val activities = context.getSystemService(ActivityManager::class.java) ?: return false
            val memory = ActivityManager.MemoryInfo().also(activities::getMemoryInfo)
            return activities.isLowRamDevice || memory.totalMem < SMALL_DEVICE_BYTES
        }

        fun assStyle(style: SubtitleStyleState): AssStyle {
            val box = style.backgroundColor.alpha > 0f
            return AssStyle(
                override = AssStyle.SCALE,
                color = assColor(style.textColor.toArgb()),
                outlineColor = assColor(style.outlineColor.toArgb()),
                backColor = assColor(
                    when {
                        box -> style.backgroundColor.toArgb()
                        style.appearance.shadowEnabled -> ASS_SHADOW_ARGB
                        else -> style.outlineColor.toArgb()
                    },
                ),
                outlineSize = if (style.outlineEnabled) style.outlineWidth.toDouble() else 0.0,
                borderStyle = if (box) 4 else 1,
                bold = style.bold,
                shadowSize = if (style.appearance.shadowEnabled) style.appearance.shadowSize.toDouble() else 0.0,
                fontFile = customSubtitleFontPath(style.appearance.fontId),
            )
        }

        fun assColor(argb: Int) =
            (android.graphics.Color.red(argb) shl 24) or
                (android.graphics.Color.green(argb) shl 16) or
                (android.graphics.Color.blue(argb) shl 8) or
                (255 - android.graphics.Color.alpha(argb))
    }
}

/** Path of an imported subtitle font (SubtitleFontStorage keeps them in filesDir/subtitle-fonts). */
private fun customSubtitleFontPath(fontId: String): String? {
    if (!fontId.startsWith("custom-")) return null
    val context = com.nuvio.app.features.player.PlayerSettingsStorage.applicationContext() ?: return null
    return java.io.File(context.filesDir, "subtitle-fonts").resolve(fontId).takeIf { it.isFile }?.path
}
