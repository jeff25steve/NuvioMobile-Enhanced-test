@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.MappingTrackSelector
import com.nuvio.app.core.logging.InAppLogger

/**
 * Keeps ExoPlayer's automatic video selection aligned with the HDR formats the default display
 * currently reports it can present. Unsupported HDR is excluded only when a supported SDR
 * alternative exists, so HDR-only streams remain playable.
 */
internal class DisplayAwareDefaultTrackSelector(context: Context) : DefaultTrackSelector(context) {
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val displayListenerHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var supportedHdrTypes: Set<Int>? = null

    private var displayListenerRegistered = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) refreshDisplayHdrTypes()
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) refreshDisplayHdrTypes()
        }

        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) refreshDisplayHdrTypes()
        }
    }

    init {
        displayListenerRegistered = displayManager?.let { manager ->
            runCatching {
                manager.registerDisplayListener(displayListener, displayListenerHandler)
            }.isSuccess
        } ?: false
        supportedHdrTypes = readDisplayHdrTypes()
    }

    override fun selectAllTracks(
        definitions: Array<ExoTrackSelection.Definition?>,
        mappedTrackInfo: MappingTrackSelector.MappedTrackInfo,
        rendererFormatSupports: Array<Array<IntArray>>,
        rendererMixedMimeTypeAdaptationSupports: IntArray,
        params: DefaultTrackSelector.Parameters,
    ) {
        val displayHdrTypes = supportedHdrTypes
        if (!shouldApplyDisplayHdrFiltering(displayHdrTypes, params.forceLowestBitrate)) {
            super.selectAllTracks(
                definitions,
                mappedTrackInfo,
                rendererFormatSupports,
                rendererMixedMimeTypeAdaptationSupports,
                params,
            )
            return
        }

        // Work on a copy: renderer capabilities are owned by Media3 and must not be mutated.
        val adjustedSupports = Array(rendererFormatSupports.size) { rendererIndex ->
            val sourceGroups: Array<IntArray>? = rendererFormatSupports.getOrNull(rendererIndex)
            val mappedGroups = if (rendererIndex < mappedTrackInfo.rendererCount) {
                mappedTrackInfo.getTrackGroups(rendererIndex)
            } else {
                null
            }
            val groupCount = maxOf(sourceGroups?.size ?: 0, mappedGroups?.length ?: 0)
            Array(groupCount) { groupIndex ->
                val sourceSupport: IntArray? = sourceGroups?.getOrNull(groupIndex)
                val mappedTrackCount = mappedGroups?.let { groups ->
                    if (groupIndex < groups.length) groups[groupIndex].length else null
                }
                val expectedTrackCount = mappedTrackCount ?: sourceSupport?.size ?: 0
                if (sourceSupport == null && expectedTrackCount > 0) {
                    InAppLogger.warn(
                        "ExoPlayer/TrackSelector",
                        "missing renderer capabilities renderer=$rendererIndex group=$groupIndex tracks=$expectedTrackCount",
                    )
                }
                copyRendererFormatSupport(sourceSupport, expectedTrackCount)
            }
        }

        for (rendererIndex in 0 until mappedTrackInfo.rendererCount) {
            if (mappedTrackInfo.getRendererType(rendererIndex) != C.TRACK_TYPE_VIDEO) continue

            val groups = mappedTrackInfo.getTrackGroups(rendererIndex)
            for (groupIndex in 0 until groups.length) {
                val group = groups[groupIndex]
                val groupSupports = adjustedSupports[rendererIndex][groupIndex]
                // TrackGroup contains alternative formats for the same content. An SDR track in
                // a different group may be a different camera angle/feed, not a valid fallback.
                val hasSdrFallback = hasSupportedSdrTrack(group, groupSupports)
                val hasSupportedHdrFallback = hasSupportedDisplayHdrTrack(
                    group,
                    groupSupports,
                    displayHdrTypes,
                )
                if (!hasSdrFallback && !hasSupportedHdrFallback) continue

                for (trackIndex in 0 until group.length) {
                    val supportFlags = groupSupports[trackIndex]
                    val format = group.getFormat(trackIndex)
                    val shouldMask = if (isSdrFallbackFormat(format)) {
                        shouldMaskSdrFormatForDisplay(
                            format = format,
                            rendererSupportFlags = supportFlags,
                            hasSupportedHdrFallback = hasSupportedHdrFallback,
                        )
                    } else {
                        shouldMaskHdrFormatForDisplay(
                            format = format,
                            rendererSupportFlags = supportFlags,
                            supportedHdrTypes = displayHdrTypes,
                            hasSdrFallback = hasSdrFallback,
                            hasSupportedHdrFallback = hasSupportedHdrFallback,
                        )
                    }
                    if (shouldMask) {
                        adjustedSupports[rendererIndex][groupIndex][trackIndex] = C.FORMAT_UNSUPPORTED_TYPE
                    }
                }
            }
        }

        super.selectAllTracks(
            definitions,
            mappedTrackInfo,
            adjustedSupports,
            rendererMixedMimeTypeAdaptationSupports,
            params,
        )
    }

    override fun release() {
        if (displayListenerRegistered) {
            displayManager?.unregisterDisplayListener(displayListener)
            displayListenerRegistered = false
        }
        super.release()
    }

    private fun refreshDisplayHdrTypes() {
        val updated = readDisplayHdrTypes()
        if (updated != supportedHdrTypes) {
            supportedHdrTypes = updated
            // Re-submit the current parameters to trigger a fresh selection after display capability changes.
            setParameters(getParameters())
        }
    }

    private fun readDisplayHdrTypes(): Set<Int>? {
        return try {
            val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
            val modeTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                display.mode?.supportedHdrTypes?.toSet() ?: return null
            } else {
                displayHdrTypesFromCapabilities(display.hdrCapabilities?.supportedHdrTypes)
                    ?: return null
            }
            // Display.Mode reports the capabilities of that specific mode. The effective
            // HdrCapabilities query can additionally reflect user-disabled HDR output types.
            // Intersect both sets on API 34+; never infer support from mode capability alone.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val effectiveTypes = displayHdrTypesFromCapabilities(
                    display.hdrCapabilities?.supportedHdrTypes,
                ) ?: return null
                modeTypes intersect effectiveTypes
            } else {
                modeTypes
            }
        } catch (_: RuntimeException) {
            // Unknown display state must not be treated as proof that HDR is unsupported.
            null
        }
    }
}

internal fun effectiveDisplayHdrTypes(
    activeModeHdrTypes: Set<Int>?,
    effectiveHdrTypes: Set<Int>?,
): Set<Int>? {
    if (activeModeHdrTypes == null || effectiveHdrTypes == null) return null
    return activeModeHdrTypes intersect effectiveHdrTypes
}


internal fun copyRendererFormatSupport(
    rendererSupportFlags: IntArray?,
    expectedTrackCount: Int,
): IntArray {
    require(expectedTrackCount >= 0)
    return IntArray(expectedTrackCount) { trackIndex ->
        rendererSupportFlags?.getOrNull(trackIndex) ?: C.FORMAT_UNSUPPORTED_TYPE
    }
}

internal fun shouldMaskHdrFormatForDisplay(
    format: Format,
    rendererSupportFlags: Int,
    supportedHdrTypes: Set<Int>?,
    hasSdrFallback: Boolean,
    hasSupportedHdrFallback: Boolean = false,
): Boolean {
    if (
        (!hasSdrFallback && !hasSupportedHdrFallback) ||
        supportedHdrTypes == null ||
        !isRendererFormatSupported(rendererSupportFlags)
    ) return false

    val requiredHdrType = requiredDisplayHdrType(format, rendererSupportFlags) ?: return false
    return !isDisplayHdrTypeSupported(requiredHdrType, supportedHdrTypes)
}

/**
 * HDR10+ is an extension of the HDR10/PQ base format. An HDR10+-capable display can accept
 * HDR10 content without dynamic metadata, so its capability also satisfies the PQ base layer.
 * This only informs display compatibility; it does not prove that the decoder preserved
 * HDR10+ dynamic metadata for the active stream.
 */
internal fun isDisplayHdrTypeSupported(
    requiredHdrType: Int,
    supportedHdrTypes: Set<Int>,
): Boolean = when (requiredHdrType) {
    Display.HdrCapabilities.HDR_TYPE_HDR10 ->
        Display.HdrCapabilities.HDR_TYPE_HDR10 in supportedHdrTypes ||
            Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in supportedHdrTypes
    else -> requiredHdrType in supportedHdrTypes
}

internal fun hasSupportedDisplayHdrTrack(
    group: TrackGroup,
    groupSupports: IntArray,
    supportedHdrTypes: Set<Int>?,
): Boolean {
    if (supportedHdrTypes == null) return false
    for (trackIndex in 0 until minOf(group.length, groupSupports.size)) {
        val supportFlags = groupSupports[trackIndex]
        if (!isRendererFormatSupported(supportFlags)) continue
        val requiredHdrType = requiredDisplayHdrType(group.getFormat(trackIndex), supportFlags)
            ?: continue
        if (isDisplayHdrTypeSupported(requiredHdrType, supportedHdrTypes)) return true
    }
    return false
}

internal fun shouldMaskSdrFormatForDisplay(
    format: Format,
    rendererSupportFlags: Int,
    hasSupportedHdrFallback: Boolean,
): Boolean =
    hasSupportedHdrFallback &&
        isRendererFormatSupported(rendererSupportFlags) &&
        isSdrFallbackFormat(format)

private fun requiredDisplayHdrType(format: Format, rendererSupportFlags: Int): Int? {
    val transfer = format.colorInfo?.colorTransfer
    return when {
        isDolbyVisionFormat(format) &&
            RendererCapabilities.getDecoderSupport(rendererSupportFlags) !=
            RendererCapabilities.DECODER_SUPPORT_FALLBACK_MIMETYPE ->
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION

        transfer == C.COLOR_TRANSFER_ST2084 -> Display.HdrCapabilities.HDR_TYPE_HDR10
        transfer == C.COLOR_TRANSFER_HLG -> Display.HdrCapabilities.HDR_TYPE_HLG
        else -> null
    }
}

internal fun hasSupportedSdrTrack(
    group: TrackGroup,
    groupSupports: IntArray,
): Boolean {
    for (trackIndex in 0 until group.length) {
        if (isSupportedSdrFallback(group.getFormat(trackIndex), groupSupports[trackIndex])) {
            return true
        }
    }
    return false
}

internal fun isRendererFormatSupported(rendererSupportFlags: Int): Boolean =
    // FORMAT_EXCEEDS_CAPABILITIES is only a last-resort fallback, not a reliable SDR option.
    RendererCapabilities.isFormatSupported(rendererSupportFlags, false)

internal fun isSupportedSdrFallback(format: Format, rendererSupportFlags: Int): Boolean =
    isRendererFormatSupported(rendererSupportFlags) && isSdrFallbackFormat(format)

private fun isSdrFallbackFormat(format: Format): Boolean {
    if (isDolbyVisionFormat(format)) return false
    val colorInfo = format.colorInfo
    val transfer = colorInfo?.colorTransfer
    val explicitlySdrTransfer =
        colorInfo?.hdrStaticInfo == null &&
            (transfer == C.COLOR_TRANSFER_SDR ||
                transfer == C.COLOR_TRANSFER_GAMMA_2_2 ||
                transfer == C.COLOR_TRANSFER_SRGB)
    // isTransferHdr(false) is not proof of SDR: BT.2020/10-bit content with an unset
    // transfer characteristic is ambiguous. Use Media3's stricter assumed-SDR predicate.
    return ColorInfo.isEquivalentToAssumedSdrDefault(colorInfo) || explicitlySdrTransfer
}

private fun isDolbyVisionFormat(format: Format): Boolean {
    if (format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) return true
    return format.codecs.orEmpty()
        .split(',')
        .asSequence()
        .map { it.trim() }
        .any { codec ->
            codec.startsWith("dvhe.") ||
                codec.startsWith("dvh1.") ||
                codec.startsWith("dvav.") ||
                codec.startsWith("dva1.") ||
                codec.startsWith("dav1.")
        }
}


internal fun shouldApplyDisplayHdrFiltering(
    supportedHdrTypes: Set<Int>?,
    forceLowestBitrate: Boolean,
): Boolean = supportedHdrTypes != null && !forceLowestBitrate


internal fun displayHdrTypesFromCapabilities(supportedHdrTypes: IntArray?): Set<Int>? =
    supportedHdrTypes?.toSet()
