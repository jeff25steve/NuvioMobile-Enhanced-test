package com.nuvio.app.features.player.aiostreams

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.C
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the video sits on the stage, and the page's `sub-*` options for ASS. */
internal data class AssLayout(
    val stageWidth: Int = 0,
    val stageHeight: Int = 0,
    val video: Rect = Rect(),
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val scale: Double = 1.0,
    /** mpv's `sub-pos`. */
    val position: Double = 100.0,
    val forceMargins: Boolean = false,
    val style: AssStyle = AssStyle(),
)

/** mpv's `sub-ass-override`, and the look it forces on dialogue. Colours are ASS's RGBA. */
internal data class AssStyle(
    val override: Int = SCALE,
    val color: Int = 0xFFFFFF00.toInt(),
    val outlineColor: Int = 0x00000000,
    val backColor: Int = 0x00000050,
    val outlineSize: Double = 1.65,
    val borderStyle: Int = 1,
    val bold: Boolean = false,
    val shadowSize: Double = 0.0,
    /** Drawn in place of the bundled font where the style is forced; null keeps it. */
    val fontFile: String? = null,
) {
    companion object {
        const val NONE = 0
        const val SCALE = 1
        const val FORCE = 2
    }
}

/**
 * libass, drawing ASS into a surface of its own between the video and the
 * page, which the compositor lays over the video without the app drawing. One
 * thread owns libass; the file's reader only queues what it finds for it.
 */
internal class AssSurface(context: Context, font: () -> File) : SurfaceHolder.Callback {
    val view = SurfaceView(context).apply {
        // Marks this as an overlay so the player's liquid-glass frame grabber never samples it.
        tag = com.nuvio.app.features.player.PlayerOverlaySurfaceTag
        setZOrderMediaOverlay(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this@AssSurface)
    }

    private val thread = HandlerThread("ass").apply { start() }
    private val worker = Handler(thread.looper)
    private val queued = ConcurrentLinkedQueue<Runnable>()
    private val waiting = AtomicInteger()
    private val scheduled = AtomicBoolean(false)
    private val frames = AtomicLong()
    private val late = AtomicLong()
    private val renders = Timings()
    private val blends = Timings()

    /** Counts files, so a file's reader can't reach the next one's tracks. */
    @Volatile
    private var file = 0

    private val frameTimeline = AssFrameTimeline()

    // Touched on the worker only.
    private var native = 0L
    private val tracks = HashMap<String, Long>()
    private val scripts = HashSet<String>()
    private var shown: String? = null

    /** Each file track's latest lines, which libass gets once the track shows; it holds only the shown one's. */
    private val recent = HashMap<String, ArrayDeque<Line>>()

    /** The file's fonts, those libass has, and the names each track's styles and lines ask for. */
    private var fonts: List<FontFile> = emptyList()
    private val given = HashSet<File>()
    private val wanted = HashMap<String, MutableSet<String>>()
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var layout = AssLayout()
    private var drawn = 0L
    private var previousBlendNs = 0L

    init {
        worker.post {
            native = nativeCreate(font().path)
            if (native == 0L) Log.e(TAG, "libass is missing from libmpv")
        }
    }

    /** The reader's way in for the file opening now. */
    fun sink(): AssSink {
        val opened = file
        return object : AssSink {
            override fun fonts(fonts: List<FontFile>) = queue(opened) {
                this@AssSurface.fonts = fonts
                giveFonts()
            }

            override fun header(track: String, header: ByteArray) = queue(opened) {
                tracks.getOrPut(track) { nativeNewTrack(native, header) }
                wanted.getOrPut(track) { HashSet() } += styleFonts(header)
                if (track == shown) giveFonts()
            }

            override fun line(track: String, startMs: Long, durationMs: Long, line: ByteArray) = queue(opened) {
                val lines = recent.getOrPut(track) { ArrayDeque() }
                lines += Line(startMs, durationMs, line)
                val keepAfterMs = frameTimeline.scriptTimeUsOrZero() / 1000 - KEPT_MS
                while (lines.isNotEmpty() && lines.first().endMs < keepAfterMs) lines.removeFirst()
                if (track == shown) tracks[track]?.let { nativeAddLine(it, line, startMs, durationMs) }
                if (overrideFonts(line, wanted.getOrPut(track) { HashSet() }) && track == shown) giveFonts()
            }
        }
    }

    /** Lets go of the last file's tracks and fonts, before the next file's reader queues its own. */
    fun reset() {
        frameTimeline.resetSource()
        file++
        queue {
            freeTracks()
            nativeClearFonts(native)
            recent.clear()
            fonts = emptyList()
            given.clear()
            wanted.clear()
            applyLayout()
            shown = null
            redraw()
        }
    }

    /** A script supplied by the existing extractor/parser path. */
    fun addScript(key: String, script: ByteArray) = queue {
        addScriptNow(key, script)
    }

    /** Remote external selection: unlike parser input, this requires a live admission. */
    fun addExternalScript(key: String, script: ByteArray, admit: () -> Boolean) {
        val opened = file
        queue(opened) {
            // The request may have been retired while waiting behind native work.
            // Never parse a queued script for a different file/selection/owner.
            if (admit()) addScriptNow(key, script)
        }
    }

    private fun addScriptNow(key: String, script: ByteArray) {
        tracks.remove(key)?.let(::nativeFreeTrack)
        tracks[key] = nativeReadScript(native, script)
        scripts += key
    }

    fun removeScript(key: String) = queue {
        if (shown == key) shown = null
        tracks.remove(key)?.let(::nativeFreeTrack)
        scripts -= key
        redraw()
    }

    /** Shows the file's track or the script with `key`, or nothing. */
    fun select(key: String?) = queue {
        if (key != shown) {
            shown?.takeIf { it !in scripts }?.let(tracks::get)?.let(::nativeFlushTrack)
            tracks[key]?.let { track -> recent[key]?.forEach { nativeAddLine(track, it.bytes, it.startMs, it.durationMs) } }
        }
        shown = key
        giveFonts()
        redraw()
    }

    /** Megabytes of drawn subtitles libass keeps, 0 for its own limit. */
    fun setCacheLimit(mb: Int) = queue { nativeSetCacheLimit(native, mb) }

    fun beginFrameOwner(): Any = frameTimeline.beginOwner()

    fun retireFrameOwner(owner: Any) {
        if (frameTimeline.retireOwner(owner)) invalidate()
    }

    fun needsFrameFallback(owner: Any, nowNs: Long, timeoutNs: Long): Boolean =
        frameTimeline.needsFallback(owner, nowNs, timeoutNs)

    fun setSubtitleDelayUs(delayUs: Long) {
        if (frameTimeline.setDelayUs(delayUs)) invalidate()
    }

    /** Keep raw presentation time so a delay change can redraw even without a new video frame. */
    fun render(
        owner: Any,
        presentationTimeUs: Long,
        atNanos: Long,
        metadataArrivalNs: Long = C.TIME_UNSET,
    ) {
        if (frameTimeline.publish(owner, presentationTimeUs, atNanos, metadataArrivalNs)) scheduleDraw()
    }

    fun renderFallback(owner: Any, presentationTimeUs: Long, atNanos: Long, nowNs: Long, timeoutNs: Long) {
        if (frameTimeline.publishFallback(owner, presentationTimeUs, atNanos, nowNs, timeoutNs)) scheduleDraw()
    }

    private fun scheduleDraw() {
        frames.incrementAndGet()
        if (scheduled.compareAndSet(false, true)) worker.post(draw)
    }

    /** Draws the last moment again, as something other than time changed. */
    fun invalidate() = redraw()

    fun setLayout(layout: AssLayout) = worker.post {
        this.layout = layout
        applyLayout()
        draw(force = true)
    }

    fun stats() = buildJsonObject {
        put("subtitleFrames", frames.get())
        put("latePosts", late.get())
        for ((key, value) in renders.stats()) put(key, value)
        for ((key, value) in blends.stats()) put("blend" + key.replaceFirstChar(Char::uppercase), value)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The compositor scales a smaller buffer up for free.
        val scale = sqrt(MAX_PIXELS.toDouble() / (width.toLong() * height)).coerceAtMost(1.0)
        worker.post {
            if (native == 0L) return@post
            surface = holder.surface
            this.width = (width * scale).roundToInt()
            this.height = (height * scale).roundToInt()
            nativeSetWindow(native, surface, this.width, this.height)
            applyLayout()
            draw(force = true)
        }
    }

    // The surface is gone once this returns, so the window has to be let go of first.
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        val done = CountDownLatch(1)
        worker.post {
            surface = null
            if (native != 0L) nativeSetWindow(native, null, 0, 0)
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
    }

    fun release(): Boolean {
        frameTimeline.resetSource()
        return worker.post {
            freeTracks()
            nativeRelease(native)
            native = 0L
            thread.quitSafely()
        }
    }

    private fun queue(opened: Int, change: () -> Unit) = queue { if (opened == file) change() }

    private fun queue(change: Runnable) {
        queued += change
        if (waiting.getAndIncrement() == 0) worker.post(::apply)
    }

    private fun freeTracks() {
        tracks.values.forEach(::nativeFreeTrack)
        tracks.clear()
        scripts.clear()
    }

    /** Hands libass the fonts the shown track asks for. */
    private fun giveFonts() {
        val names = shown?.let(wanted::get) ?: return
        val giving = fonts.filter { font -> font.file !in given && font.names?.any(names::contains) != false }
        if (giving.isEmpty()) return
        for (font in giving) {
            runCatching { nativeAddFont(native, font.file.name, font.file.readBytes()) }
                .onFailure { Log.w(TAG, "couldn't read ${font.file.name}", it) }
            given += font.file
        }
        nativeReloadFonts(native)
        applyLayout()
    }

    private fun apply() {
        if (native == 0L) return
        while (true) {
            val change = queued.poll() ?: return
            waiting.decrementAndGet()
            change.run()
        }
    }

    private val draw = Runnable {
        scheduled.set(false)
        draw(force = false)
    }

    private fun redraw() {
        worker.post { draw(force = true) }
    }

    private fun draw(force: Boolean) {
        apply()
        if (native == 0L || surface == null) return
        val frame = frameTimeline.snapshot()
        val track = if (frame.hasFrame) shown?.let(tracks::get) ?: 0L else 0L
        if (!frameTimeline.admitsPublication(frame.revision)) return
        val start = System.nanoTime()
        val changed = nativeRender(native, track, frame.scriptTimeUs / 1000, force || track != drawn)
        if (!changed) return
        val rendered = System.nanoTime()
        // Explicit redraws are immediate: keep the current raw frame but not its old deadline.
        val atNanos = if (force) 0L else frame.releaseTimeNs
        val wait = assFrameWaitNs(atNanos, rendered, previousBlendNs)
        if (wait > 0) SystemClock.sleep(wait / 1_000_000)
        // Do not acquire or hold a native window lock across deadline wait or stale revision.
        if (!frameTimeline.admitsPublication(frame.revision)) return
        val blendStart = System.nanoTime()
        if (!nativeDraw(native)) return

        // nativeDraw acquired the window buffer. Every path must unlockAndPost exactly once.
        // If ownership/delay retired during blend, post a cleared buffer, never the stale images.
        var admitted = false
        var blended = blendStart
        try {
            blended = System.nanoTime()
            admitted = frameTimeline.admitsPublication(frame.revision)
        } finally {
            nativePost(native, discard = !admitted)
            drawn = if (admitted) track else 0L
        }
        previousBlendNs = (blended - blendStart).coerceAtLeast(0L)
        if (admitted) {
            renders.add(rendered - start)
            blends.add(previousBlendNs)
            if (assFrameIsLate(atNanos, blended)) late.incrementAndGet()
        }
    }

    // mpv's configure_ass(): its own options reach ASS only as far as the override allows.
    private fun applyLayout() {
        val stage = layout
        if (native == 0L || stage.stageWidth == 0 || width == 0) return
        val sx = width.toDouble() / stage.stageWidth
        val sy = height.toDouble() / stage.stageHeight
        val style = stage.style
        val force = style.override == AssStyle.FORCE
        val useMargins = force || stage.forceMargins
        var fontScale = if (style.override == AssStyle.NONE) 1.0 else stage.scale
        if (force) {
            // Sized to the screen rather than the video, as mpv's sub-scale-with-window does.
            val videoWidth = stage.video.width() * sx
            val videoHeight = stage.video.height() * sy
            if (videoWidth >= 1) fontScale *= height / minOf(height.toDouble(), width / videoWidth * videoHeight)
        }
        nativeSetLayout(
            native, stage.videoWidth, stage.videoHeight,
            (stage.video.top * sy).roundToInt(), ((stage.stageHeight - stage.video.bottom) * sy).roundToInt(),
            (stage.video.left * sx).roundToInt(), ((stage.stageWidth - stage.video.right) * sx).roundToInt(),
            useMargins, fontScale.toFloat(), if (style.override == AssStyle.NONE) 0.0 else 100 - stage.position,
        )
        nativeSetStyle(
            native, style.override, style.color, style.outlineColor, style.backColor,
            style.outlineSize, style.borderStyle, style.bold, style.shadowSize,
            style.fontFile.takeIf { force },
        )
    }

    private companion object {
        init {
            System.loadLibrary("aiostreams_ass")
        }

        const val TAG = "ass"

        /** A 1080p picture: subtitles drawn larger only cost more to blend. */
        const val MAX_PIXELS = 1920 * 1080

        /** Lines a track keeps from before the playhead, for one it shows later; signs can stay up a while. */
        const val KEPT_MS = 30_000L

        @JvmStatic
        external fun nativeCreate(font: String): Long

        @JvmStatic
        external fun nativeAddFont(handle: Long, name: String, data: ByteArray)

        @JvmStatic
        external fun nativeClearFonts(handle: Long)

        @JvmStatic
        external fun nativeReloadFonts(handle: Long)

        @JvmStatic
        external fun nativeNewTrack(handle: Long, header: ByteArray): Long

        @JvmStatic
        external fun nativeReadScript(handle: Long, script: ByteArray): Long

        @JvmStatic
        external fun nativeAddLine(track: Long, line: ByteArray, startMs: Long, durationMs: Long)

        @JvmStatic
        external fun nativeFreeTrack(track: Long)

        @JvmStatic
        external fun nativeFlushTrack(track: Long)

        @JvmStatic
        external fun nativeSetCacheLimit(handle: Long, mb: Int)

        @JvmStatic
        external fun nativeSetWindow(handle: Long, surface: Surface?, width: Int, height: Int)

        @JvmStatic
        external fun nativeSetLayout(
            handle: Long, videoWidth: Int, videoHeight: Int, top: Int, bottom: Int, left: Int, right: Int,
            useMargins: Boolean, fontScale: Float, linePosition: Double,
        )

        @JvmStatic
        external fun nativeSetStyle(
            handle: Long, override: Int, color: Int, outlineColor: Int, backColor: Int,
            outlineSize: Double, borderStyle: Int, bold: Boolean, shadowSize: Double, fontFile: String?,
        )

        @JvmStatic
        external fun nativeRender(handle: Long, track: Long, timeMs: Long, force: Boolean): Boolean

        @JvmStatic
        external fun nativeDraw(handle: Long): Boolean

        @JvmStatic
        external fun nativePost(handle: Long, discard: Boolean)

        @JvmStatic
        external fun nativeRelease(handle: Long)
    }
}

private class Line(val startMs: Long, val durationMs: Long, val bytes: ByteArray) {
    val endMs get() = startMs + durationMs
}

private fun styleFonts(header: ByteArray): Set<String> {
    val names = HashSet<String>()
    var styles = false
    var column = 1
    for (raw in String(header, Charsets.UTF_8).lineSequence()) {
        val line = raw.trim()
        when {
            line.startsWith("[") -> styles = line.contains("Styles", ignoreCase = true)
            !styles -> {}
            line.startsWith("Format:") -> column = line.substringAfter(':').split(',').indexOfFirst { it.trim().equals("Fontname", ignoreCase = true) }.coerceAtLeast(0)
            line.startsWith("Style:") -> line.substringAfter(':').split(',').getOrNull(column)?.let(::fontKey)?.takeIf { it.isNotEmpty() }?.let(names::add)
        }
    }
    return names
}

/** Adds the fonts a line's `\fn` tags name; true when one was new. */
private fun overrideFonts(line: ByteArray, names: MutableSet<String>): Boolean {
    var added = false
    var i = 0
    while (i + 3 <= line.size) {
        if (line[i] != BACKSLASH || line[i + 1] != 'f'.code.toByte() || line[i + 2] != 'n'.code.toByte()) {
            i++
            continue
        }
        var end = i + 3
        while (end < line.size && line[end] != BACKSLASH && line[end] != '}'.code.toByte()) end++
        val name = fontKey(String(line, i + 3, end - i - 3, Charsets.UTF_8))
        if (name.isNotEmpty() && names.add(name)) added = true
        i = end
    }
    return added
}

private const val BACKSLASH = '\\'.code.toByte()

/** How long renders took, kept for the last few thousand. */
internal class Timings {
    private val samples = LongArray(4096)
    private var count = 0

    @Synchronized
    fun add(nanos: Long) {
        samples[count % samples.size] = nanos
        count++
    }

    @Synchronized
    fun stats(): JsonObject {
        val kept = samples.copyOf(minOf(count, samples.size)).sorted()
        fun ms(nanos: Long) = nanos / 1e6
        return buildJsonObject {
            put("renders", count)
            if (kept.isNotEmpty()) {
                put("renderMedianMs", ms(kept[kept.size / 2]))
                put("renderP95Ms", ms(kept[(kept.size * 95 / 100).coerceAtMost(kept.size - 1)]))
                put("renderMaxMs", ms(kept.last()))
                put("renderMeanMs", ms(kept.sum() / kept.size))
            }
        }
    }
}
