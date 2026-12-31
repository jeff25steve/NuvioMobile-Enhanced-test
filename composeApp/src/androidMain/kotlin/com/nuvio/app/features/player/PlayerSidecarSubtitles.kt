@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.SubtitleView
import com.nuvio.app.R
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.autosync.AutoSyncSyncedSubtitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

private const val SIDECAR_TAG = "NuvioSidecar"
private val sidecarParserFactory = DefaultSubtitleParserFactory()
private val mainHandler = Handler(Looper.getMainLooper())
private const val SIDECAR_RENDER_INTERVAL_MS = 100L
private const val SIDECAR_MIN_BOUNDARY_INTERVAL_MS = 10L
private const val EMPTY_CUE_SIGNATURE = 0x4E5556494FL // "NUVIO"

internal class SidecarSubtitleController(
    private val scope: CoroutineScope,
    private val getPlayer: () -> Player?,
    private val getSubtitleDelayMs: () -> Int = { 0 },
    private val getAudioDelayUs: () -> Long = { 0L },
    private val presentCues: (List<Cue>) -> List<Cue> = { it },
    private val admitRemoteSubtitle: () -> Boolean = { true },
    private val remoteSubtitleReader: suspend (String, Map<String, String>, () -> Boolean) -> String =
        PlayerRemoteSubtitleTransport::readText,
) {
    private var sidecarSubtitleJob: Job? = null
    private var libassSubtitleJob: Job? = null
    private var sidecarGenerationCounter = 0L
    private var activeSidecarGeneration = 0L
    @Volatile private var activeSidecarRequiresRemoteOwner = false
    var activeSidecarSubtitleKey: String? = null
        private set
    var sidecarTimedCues: List<CuesWithTiming> = emptyList()
        private set
    var subtitleMimeType: String? = null
        private set
    private var lastSidecarCueSignature: Long? = null
    private var lastSidecarCueBinding: SidecarViewBinding.Token<SubtitleView>? = null
    private var lastSidecarCueGeneration = 0L
    private val subtitleViewBinding = SidecarViewBinding<SubtitleView>()

    // Moving cursor over the (chronologically sorted) cue list so the 10 Hz render loop only
    // touches the cues around the current position instead of rescanning the whole list.
    private val sidecarCursorLock = Any()
    private var sidecarCursorCues: List<CuesWithTiming>? = null
    private var sidecarCursorSorted = true
    private var sidecarCursorNextIndex = 0
    private var sidecarCursorPositionUs = -1L
    private val sidecarCursorActive = ArrayList<CuesWithTiming>(4)

    fun isSidecarActive(): Boolean = activeSidecarSubtitleKey != null

    /** Identifies one attachment of [url]; changes whenever the sidecar restarts or stops. */
    internal fun currentGenerationFor(url: String): Long? =
        activeSidecarGeneration.takeIf { activeSidecarSubtitleKey == url && it != 0L }

    fun canAttachAddonSubtitleViaSidecar(url: String, useLibass: Boolean): Boolean {
        val mime = PlayerSubtitleUtils.mimeTypeFromUrl(url)
        if (mime == MimeTypes.TEXT_SSA && useLibass) {
            return false
        }
        val format = Format.Builder().setSampleMimeType(mime).build()
        return sidecarParserFactory.supportsFormat(format)
    }

    fun canAttachAddonSubtitleViaLibass(url: String, useLibass: Boolean): Boolean {
        if (!useLibass) return false
        if (PlayerSubtitleUtils.mimeTypeFromUrl(url) != MimeTypes.TEXT_SSA) return false
        return (getPlayer() as? ExoPlayer)?.getAssHandlerCompat() != null
    }

    fun startLibassAddonSubtitle(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        val assHandler = (getPlayer() as? ExoPlayer)?.getAssHandlerCompat() ?: return false
        libassSubtitleJob?.cancel()
        libassSubtitleJob = scope.launch(Dispatchers.Main.immediate) {
            try {
                val rawBody = withContext(Dispatchers.IO) {
                    httpGetTextWithHeaders(url = url, headers = headers)
                }
                val bytes = rawBody.toByteArray(Charsets.UTF_8)
                withContext(Dispatchers.Default) {
                    synchronized(assHandler) {
                        if (isActive) assHandler.setExternalTrack(bytes)
                    }
                }
                Log.d(SIDECAR_TAG, "Libass addon subtitle ready bytes=${bytes.size} (buffer preserved)")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(SIDECAR_TAG, "Libass addon subtitle failed: ${e.message} (buffer preserved; no media reload)")
            }
        }
        return true
    }

    fun stopLibassAddonSubtitle() {
        libassSubtitleJob?.cancel()
        libassSubtitleJob = null
        (getPlayer() as? ExoPlayer)?.getAssHandlerCompat()?.clearExternalTrack()
    }

    fun bindSubtitleView(subtitleView: SubtitleView?) {
        val changed = subtitleViewBinding.bind(subtitleView)
        if (subtitleView == null) return
        val currentKey = activeSidecarSubtitleKey ?: return
        val generation = activeSidecarGeneration.takeIf { it != 0L } ?: return
        if (!remoteOwnerForGenerationIsCurrent(currentKey, generation)) return
        if (changed) {
            // The new view has not received this attachment's generation or cues yet.
            // Cue projection dedup below is scoped to the exact view binding.
            postToSubtitleView { view ->
                if (remoteOwnerForGenerationIsCurrent(currentKey, generation)) {
                    view.setTag(R.id.player_view_sidecar_generation_tag, generation)
                    view.setCues(presentCues(emptyList()))
                }
            }
        }
        if (sidecarTimedCues.isNotEmpty()) renderSidecarCuesAtCurrentPosition()
    }

    fun stopSidecarAddonSubtitle(clearView: Boolean = true) {
        sidecarSubtitleJob?.cancel()
        sidecarSubtitleJob = null
        stopLibassAddonSubtitle()
        activeSidecarSubtitleKey = null
        subtitleMimeType = null
        activeSidecarGeneration = 0L
        activeSidecarRequiresRemoteOwner = false
        AutoSyncSyncedSubtitle.clear() // AutoSync hook
        sidecarTimedCues = emptyList()
        resetSidecarCursor()
        if (clearView) {
            postToSubtitleView { view ->
                if (activeSidecarGeneration == 0L && activeSidecarSubtitleKey == null) {
                    view.setTag(R.id.player_view_sidecar_generation_tag, null)
                    view.setCues(presentCues(emptyList()))
                }
            }
        }
    }

    fun startSidecarAddonSubtitle(
        url: String,
        headers: Map<String, String> = emptyMap(),
        useLibass: Boolean = false,
        rawBodyLoader: (suspend () -> String)? = null,
    ): Boolean {
        if (!canAttachAddonSubtitleViaSidecar(url, useLibass)) return false
        if (rawBodyLoader == null && !admitRemoteSubtitle()) return false

        val subtitleKey = url
        val urlMimeHint = PlayerSubtitleUtils.mimeTypeFromUrl(url)
        subtitleMimeType = urlMimeHint

        sidecarSubtitleJob?.cancel()
        val generation = ++sidecarGenerationCounter
        activeSidecarGeneration = generation
        AutoSyncSyncedSubtitle.clear() // AutoSync hook
        activeSidecarSubtitleKey = subtitleKey
        activeSidecarRequiresRemoteOwner = rawBodyLoader == null
        sidecarTimedCues = emptyList()
        resetSidecarCursor()
        fun isCurrent() =
            activeSidecarSubtitleKey == subtitleKey && activeSidecarGeneration == generation &&
                (rawBodyLoader != null || admitRemoteSubtitle())
        postToSubtitleView { view ->
            if (isCurrent() && remoteOwnerForGenerationIsCurrent(subtitleKey, generation)) {
                view.setTag(R.id.player_view_sidecar_generation_tag, generation)
                view.setCues(presentCues(emptyList()))
            }
        }

        sidecarSubtitleJob = scope.launch(Dispatchers.Main.immediate) {
            try {
                val rawBody = rawBodyLoader?.invoke() ?: remoteSubtitleReader(url, headers, admitRemoteSubtitle)
                if (!isCurrent()) return@launch

                val parseResult = withContext(Dispatchers.Default) {
                    parseSidecarTimedCuesRobust(rawBody, url)
                }
                if (!isCurrent()) return@launch

                if (parseResult.cues.isEmpty()) {
                    Log.w(
                        SIDECAR_TAG,
                        "Sidecar subtitle parse empty urlMime=$urlMimeHint sniffed=${parseResult.effectiveMime} (buffer preserved; no media reload)"
                    )
                    activeSidecarSubtitleKey = null
                    activeSidecarGeneration = 0L
                    activeSidecarRequiresRemoteOwner = false
                    sidecarTimedCues = emptyList()
                    postToSubtitleView { view ->
                        if (activeSidecarGeneration == 0L && activeSidecarSubtitleKey == null) {
                            view.setTag(R.id.player_view_sidecar_generation_tag, null)
                            view.setCues(presentCues(emptyList()))
                        }
                    }
                    return@launch
                }

                sidecarTimedCues = parseResult.cues
                subtitleMimeType = parseResult.effectiveMime
                Log.d(
                    SIDECAR_TAG,
                    "Sidecar subtitle ready cues=${parseResult.cues.size} mime=${parseResult.effectiveMime} source=${parseResult.source} (buffer preserved)"
                )

                while (isActive && isCurrent()) {
                    delay(renderSidecarCues(scheduleNext = true))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent()) return@launch
                Log.w(
                    SIDECAR_TAG,
                    "Sidecar subtitle failed (${e.javaClass.simpleName}) (buffer preserved; no media reload)"
                )
                activeSidecarSubtitleKey = null
                activeSidecarGeneration = 0L
                activeSidecarRequiresRemoteOwner = false
                sidecarTimedCues = emptyList()
                postToSubtitleView { view ->
                    if (activeSidecarGeneration == 0L && activeSidecarSubtitleKey == null) {
                        view.setTag(R.id.player_view_sidecar_generation_tag, null)
                        view.setCues(presentCues(emptyList()))
                    }
                }
            } finally {
                if (rawBodyLoader == null && activeSidecarGeneration == generation &&
                    activeSidecarSubtitleKey == subtitleKey && !admitRemoteSubtitle()
                ) {
                    stopSidecarAddonSubtitle()
                }
            }
        }
        return true
    }

    fun renderSidecarCuesAtCurrentPosition() {
        renderSidecarCues(scheduleNext = false)
    }

    /**
     * A remote cue generation cannot project after source/account revocation,
     * including explicit render/bind or a previously posted view callback.
     * Externally prepared rawBodyLoader generations retain their caller's
     * established ownership contract. Never clear a newer generation.
     */
    private fun remoteOwnerForGenerationIsCurrent(key: String, generation: Long): Boolean {
        if (activeSidecarSubtitleKey != key || activeSidecarGeneration != generation) return false
        if (!activeSidecarRequiresRemoteOwner || admitRemoteSubtitle()) return true
        val retire: () -> Unit = {
            if (activeSidecarSubtitleKey == key && activeSidecarGeneration == generation &&
                activeSidecarRequiresRemoteOwner && !admitRemoteSubtitle()
            ) stopSidecarAddonSubtitle()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) retire()
        else mainHandler.post { retire() }
        return false
    }

    private fun renderSidecarCues(scheduleNext: Boolean): Long {
        val currentKey = activeSidecarSubtitleKey ?: return SIDECAR_RENDER_INTERVAL_MS
        val currentGeneration = activeSidecarGeneration.takeIf { it != 0L } ?: return SIDECAR_RENDER_INTERVAL_MS
        if (!remoteOwnerForGenerationIsCurrent(currentKey, currentGeneration)) return SIDECAR_RENDER_INTERVAL_MS
        val binding = subtitleViewBinding.current() ?: return SIDECAR_RENDER_INTERVAL_MS
        val cues = sidecarTimedCues
        if (cues.isEmpty()) return SIDECAR_RENDER_INTERVAL_MS
        val player = getPlayer() ?: return SIDECAR_RENDER_INTERVAL_MS
        val delayUs = getSubtitleDelayMs().toLong() * 1_000L
        val positionUs = (player.currentPosition.coerceAtLeast(0L) * 1_000L + getAudioDelayUs() - delayUs)
            .coerceAtLeast(0L)
        // Null means "the active cue set did not change": nothing to allocate, nothing to post.
        val active = activeSidecarCuesOrNull(cues, positionUs, binding, currentGeneration)
        if (active != null) {
            postToSubtitleView(binding) { view ->
                if (
                    remoteOwnerForGenerationIsCurrent(currentKey, currentGeneration) &&
                    view.getTag(R.id.player_view_sidecar_generation_tag) == currentGeneration
                ) {
                    view.setCues(presentCues(active))
                }
            }
        }
        if (!scheduleNext || !player.isPlaying) return SIDECAR_RENDER_INTERVAL_MS
        val speed = player.playbackParameters.speed
        return synchronized(sidecarCursorLock) {
            val cursorCurrent = subtitleViewBinding.isCurrent(binding) &&
                activeSidecarGeneration == currentGeneration &&
                sidecarTimedCues === cues && sidecarCursorCues === cues &&
                sidecarCursorSorted && sidecarCursorPositionUs == positionUs
            sidecarCuePollDelayMs(
                positionUs = positionUs,
                playbackSpeed = speed,
                isPlaying = true,
                cursorCurrent = cursorCurrent,
                nextCueStartUs = if (cursorCurrent) cues.getOrNull(sidecarCursorNextIndex)?.startTimeUs else null,
                activeCueEndUs = if (cursorCurrent) sidecarCursorActive.minOfOrNull(::sidecarEntryEndUs) else null,
            )
        }
    }

    /**
     * Resolves the cues that are active at [positionUs] using a moving cursor over the cue list,
     * so the render loop cost stays constant instead of growing with the number of cues.
     *
     * Returns the cue list to post, or null when the active cue set is unchanged since the last
     * call (no allocation, no post). The returned list is only built when it actually changes.
     */
    private fun activeSidecarCuesOrNull(
        cues: List<CuesWithTiming>,
        positionUs: Long,
        binding: SidecarViewBinding.Token<SubtitleView>,
        generation: Long,
    ): List<Cue>? {
        synchronized(sidecarCursorLock) {
            if (!subtitleViewBinding.isCurrent(binding) || activeSidecarGeneration != generation ||
                sidecarTimedCues !== cues
            ) return null
            if (sidecarCursorCues !== cues) {
                sidecarCursorCues = cues
                sidecarCursorSorted = isChronologicallySorted(cues)
                sidecarCursorNextIndex = 0
                sidecarCursorPositionUs = -1L
                sidecarCursorActive.clear()
            }
            val activeEntries = if (sidecarCursorSorted) {
                advanceSidecarCursor(cues, positionUs)
            } else {
                legacyActiveSidecarEntries(cues, positionUs)
            }
            val signature = activeCueSignature(activeEntries)
            if (signature == lastSidecarCueSignature &&
                lastSidecarCueBinding === binding && lastSidecarCueGeneration == generation
            ) return null
            lastSidecarCueSignature = signature
            lastSidecarCueBinding = binding
            lastSidecarCueGeneration = generation
            return flattenSidecarCues(activeEntries)
        }
    }

    /**
     * Moves the cursor to [positionUs]: starts every cue that already began, forgets every cue
     * that already ended. A position that moved backwards (seek, subtitle delay change) restarts
     * the scan from the beginning.
     */
    private fun advanceSidecarCursor(
        cues: List<CuesWithTiming>,
        positionUs: Long,
    ): List<CuesWithTiming> {
        if (positionUs < sidecarCursorPositionUs) {
            sidecarCursorNextIndex = 0
            sidecarCursorActive.clear()
        }
        sidecarCursorPositionUs = positionUs

        sidecarCursorNextIndex = advanceSortedSidecarEntries(
            cues = cues,
            activeEntries = sidecarCursorActive,
            nextIndex = sidecarCursorNextIndex,
            positionUs = positionUs,
        )
        return sidecarCursorActive
    }

    /** Drops the cursor state so the next render rescans the cue list from the start. */
    private fun resetSidecarCursor() {
        synchronized(sidecarCursorLock) {
            sidecarCursorCues = null
            sidecarCursorNextIndex = 0
            sidecarCursorPositionUs = -1L
            sidecarCursorActive.clear()
            lastSidecarCueSignature = null
            lastSidecarCueBinding = null
            lastSidecarCueGeneration = 0L
        }
    }

    /**
     * Replaces the cues of the attached subtitle with already-parsed [cues], switching the
     * attachment to [newUrl], only if [expectedCurrentUrl] (and [expectedGeneration]) is still
     * the active attachment. Keeps the buffer and avoids re-downloading or re-parsing.
     */
    internal fun commitPreparedSidecarSubtitle(
        expectedCurrentUrl: String,
        newUrl: String,
        cues: List<CuesWithTiming>,
        expectedGeneration: Long? = null,
    ): Boolean {
        if (cues.isEmpty() || activeSidecarSubtitleKey != expectedCurrentUrl) return false
        if (expectedGeneration != null && activeSidecarGeneration != expectedGeneration) return false
        if (!remoteOwnerForGenerationIsCurrent(expectedCurrentUrl, activeSidecarGeneration)) return false

        val urlChanged = newUrl != expectedCurrentUrl
        if (urlChanged) {
            sidecarSubtitleJob?.cancel()
            activeSidecarSubtitleKey = newUrl
            activeSidecarGeneration = ++sidecarGenerationCounter
        }

        val committedGeneration = activeSidecarGeneration
        sidecarTimedCues = cues
        resetSidecarCursor()
        postToSubtitleView { view ->
            if (remoteOwnerForGenerationIsCurrent(newUrl, committedGeneration)) {
                view.setTag(R.id.player_view_sidecar_generation_tag, committedGeneration)
            }
        }
        renderSidecarCuesAtCurrentPosition()

        if (urlChanged) {
            sidecarSubtitleJob = scope.launch(Dispatchers.Main.immediate) {
                while (
                    isActive &&
                    activeSidecarSubtitleKey == newUrl &&
                    activeSidecarGeneration == committedGeneration
                ) {
                    delay(renderSidecarCues(scheduleNext = true))
                }
            }
        }
        return true
    }

    private fun postToSubtitleView(
        binding: SidecarViewBinding.Token<SubtitleView>? = subtitleViewBinding.current(),
        block: (SubtitleView) -> Unit,
    ) {
        val captured = binding ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            subtitleViewBinding.runIfCurrent(captured, block)
        } else {
            mainHandler.post {
                subtitleViewBinding.runIfCurrent(captured, block)
            }
        }
    }
}

internal data class SidecarParseResult(
    val cues: List<CuesWithTiming>,
    val effectiveMime: String,
    val source: String
)

internal fun parseSidecarTimedCuesRobust(rawText: String, sourceUrl: String): SidecarParseResult {
    val cleaned = rawText.replace("\uFEFF", "")
    val candidates = PlayerSubtitleUtils.sidecarMimeCandidates(cleaned, sourceUrl)
    for (mime in candidates) {
        val parsed = parseSidecarTimedCuesWithMime(cleaned, mime)
        if (parsed.isNotEmpty()) {
            val fixed = PlayerSubtitleRtlFix.fixTimedCues(parsed)
            val normalized = if (mime == MimeTypes.TEXT_VTT) normalizeTimedCuePositions(fixed) else fixed
            return SidecarParseResult(
                normalized,
                mime,
                source = "media3"
            )
        }
    }

    val sniffedMime = candidates.first()
    val lenient = if (sniffedMime == MimeTypes.TEXT_SSA || sniffedMime == MimeTypes.APPLICATION_TTML) {
        emptyList()
    } else {
        parseSidecarTimedCuesLenient(cleaned, sourceUrl)
    }
    if (lenient.isNotEmpty()) {
        val fixed = PlayerSubtitleRtlFix.fixTimedCues(lenient)
        val normalized = if (sniffedMime == MimeTypes.TEXT_VTT) normalizeTimedCuePositions(fixed) else fixed
        return SidecarParseResult(
            normalized,
            sniffedMime,
            source = "lenient"
        )
    }

    return SidecarParseResult(
        cues = emptyList(),
        effectiveMime = sniffedMime,
        source = "none"
    )
}

private fun normalizeTimedCuePositions(cues: List<CuesWithTiming>): List<CuesWithTiming> {
    return cues.map { entry ->
        val normalized = entry.cues.map { normalizeSidecarCuePosition(it) }
        val durationUs = when {
            entry.durationUs != C.TIME_UNSET -> entry.durationUs
            entry.endTimeUs != C.TIME_UNSET && entry.startTimeUs != C.TIME_UNSET ->
                (entry.endTimeUs - entry.startTimeUs).coerceAtLeast(1L)
            else -> C.TIME_UNSET
        }
        CuesWithTiming(normalized, entry.startTimeUs, durationUs)
    }
}

private fun parseSidecarTimedCuesWithMime(rawText: String, mimeType: String): List<CuesWithTiming> {
    val format = Format.Builder().setSampleMimeType(mimeType).build()
    if (!sidecarParserFactory.supportsFormat(format)) return emptyList()
    return try {
        val parser = sidecarParserFactory.create(format)
        val data = rawText.toByteArray(Charsets.UTF_8)
        val out = ArrayList<CuesWithTiming>(256)
        parser.parse(data, SubtitleParser.OutputOptions.allCues()) { cueGroup ->
            if (cueGroup.startTimeUs != C.TIME_UNSET) {
                out.add(cueGroup)
            }
        }
        out.sortBy { it.startTimeUs }
        out
    } catch (e: Exception) {
        Log.d(
            SIDECAR_TAG,
            "Sidecar Media3 parse failed mime=$mimeType (${e.javaClass.simpleName})"
        )
        emptyList()
    }
}

internal fun parseSidecarTimedCuesLenient(rawText: String, sourceUrl: String): List<CuesWithTiming> {
    val syncCues = try {
        PlayerSubtitleCueParser.parseFromText(rawText, sourceUrl)
            .filter { it.text.isNotBlank() && it.startTimeMs >= 0L }
    } catch (_: Exception) {
        emptyList()
    }
    if (syncCues.isEmpty()) return emptyList()

    val out = ArrayList<CuesWithTiming>(syncCues.size)
    for (i in syncCues.indices) {
        val startUs = syncCues[i].startTimeMs * 1_000L
        val endUs = (syncCues[i].endTimeMs * 1_000L).coerceAtLeast(startUs + 1L)
        val durationUs = (endUs - startUs).coerceAtLeast(1L)
        val cue = Cue.Builder().setText(syncCues[i].text).build()
        out.add(CuesWithTiming(listOf(cue), startUs, durationUs))
    }
    return out
}

internal fun legacyActiveSidecarEntries(
    cues: List<CuesWithTiming>,
    positionUs: Long
): List<CuesWithTiming> {
    val active = ArrayList<CuesWithTiming>(4)
    for (entry in cues) {
        if (entry.startTimeUs > positionUs) continue
        if (positionUs < sidecarEntryEndUs(entry)) {
            active.add(entry)
        }
    }
    active.sortBy { it.startTimeUs }
    return active
}

/**
 * Keep the existing 100 ms maximum poll gap (including pauses, seeks and uncertain state).
 * While playback advances, an imminent known cue boundary can shorten the next wall-clock
 * wait, so a short cue at a higher playback speed is less likely to fall between polls.
 */
internal fun sidecarCuePollDelayMs(
    positionUs: Long,
    playbackSpeed: Float,
    isPlaying: Boolean,
    cursorCurrent: Boolean,
    nextCueStartUs: Long?,
    activeCueEndUs: Long?,
): Long {
    if (!isPlaying || !cursorCurrent || positionUs < 0L ||
        !playbackSpeed.isFinite() || playbackSpeed <= 0f
    ) return SIDECAR_RENDER_INTERVAL_MS

    val start = nextCueStartUs?.takeIf { it > positionUs } ?: Long.MAX_VALUE
    val end = activeCueEndUs?.takeIf { it > positionUs } ?: Long.MAX_VALUE
    val boundary = minOf(start, end)
    if (boundary == Long.MAX_VALUE) return SIDECAR_RENDER_INTERVAL_MS
    val wallDelayMs = ceil((boundary - positionUs).toDouble() / (playbackSpeed.toDouble() * 1_000.0))
    return wallDelayMs.coerceIn(
        SIDECAR_MIN_BOUNDARY_INTERVAL_MS.toDouble(),
        SIDECAR_RENDER_INTERVAL_MS.toDouble(),
    ).toLong()
}

/**
 * Retain only cues that can be displayed at the target. A seek may cross thousands of
 * finished entries; do not grow the long-lived active list just to remove them again.
 */
internal fun advanceSortedSidecarEntries(
    cues: List<CuesWithTiming>,
    activeEntries: MutableList<CuesWithTiming>,
    nextIndex: Int,
    positionUs: Long,
): Int {
    var write = 0
    for (read in activeEntries.indices) {
        val entry = activeEntries[read]
        if (sidecarEntryEndUs(entry) > positionUs) {
            activeEntries[write] = entry
            write++
        }
    }
    while (activeEntries.size > write) {
        activeEntries.removeAt(activeEntries.size - 1)
    }

    var index = nextIndex
    while (index < cues.size && cues[index].startTimeUs <= positionUs) {
        val entry = cues[index]
        if (sidecarEntryEndUs(entry) > positionUs) activeEntries.add(entry)
        index++
    }
    return index
}

private fun sidecarEntryEndUs(entry: CuesWithTiming): Long = when {
    entry.endTimeUs != C.TIME_UNSET -> entry.endTimeUs
    entry.durationUs != C.TIME_UNSET -> entry.startTimeUs + entry.durationUs
    else -> Long.MAX_VALUE
}

private fun isChronologicallySorted(cues: List<CuesWithTiming>): Boolean {
    var previous = Long.MIN_VALUE
    for (entry in cues) {
        if (entry.startTimeUs < previous) return false
        previous = entry.startTimeUs
    }
    return true
}

private fun flattenSidecarCues(entries: List<CuesWithTiming>): List<Cue> {
    var total = 0
    for (entry in entries) {
        total += entry.cues.size
    }
    if (total == 0) return emptyList()
    val out = ArrayList<Cue>(total)
    for (entry in entries) {
        out.addAll(entry.cues)
    }
    return out
}

/**
 * Identity based signature of the selected cues: cue objects are immutable, so the same objects
 * always mean the same on-screen result. Comparing identities keeps the per tick cost
 * independent of the cue text length.
 */
private fun activeCueSignature(entries: List<CuesWithTiming>): Long {
    var hash = 0L
    var count = 0
    for (entry in entries) {
        for (cue in entry.cues) {
            hash = 31L * hash + System.identityHashCode(cue)
            count++
        }
    }
    if (count == 0) return EMPTY_CUE_SIGNATURE
    return 31L * hash + count.toLong()
}

private fun normalizeSidecarCuePosition(cue: Cue): Cue {
    if (cue.bitmap != null || cue.verticalType != Cue.TYPE_UNSET || cue.line == Cue.DIMEN_UNSET) {
        return cue
    }
    return cue.buildUpon()
        .setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
        .setLineAnchor(Cue.TYPE_UNSET)
        .build()
}
