package com.nuvio.app.features.streams

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.os.Build
import android.view.Display

internal object SmartStreamDeviceContext {
    var context: Context? = null
}

private const val MIME_H264 = "video/avc"
private const val MIME_HEVC = "video/hevc"
private const val MIME_AV1 = "video/av01"
private const val MIME_DOLBY_VISION = "video/dolby-vision"

internal actual fun readSmartScreenInfo(): SmartScreenInfo {
    val context = SmartStreamDeviceContext.context
    val displayManager = context?.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    val mode = display?.mode
    val metrics = Resources.getSystem().displayMetrics
    val width = mode?.physicalWidth ?: metrics.widthPixels
    val height = mode?.physicalHeight ?: metrics.heightPixels
    val longSide = maxOf(width, height)
    val shortSide = minOf(width, height)
    val configuration = context?.resources?.configuration
    val smallestWidthDp = configuration?.smallestScreenWidthDp ?: (shortSide / metrics.density).toInt()
    val externalDisplay = (displayManager?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.size ?: 0) > 0
    val hdrTypes = displayHdrTypes(display, mode)
    val decoders = hardwareVideoDecoders()
    val h264Decoders = decoders.filter { it.supports(MIME_H264) }
    val hevcDecoders = decoders.filter { it.supports(MIME_HEVC) }
    val av1Decoders = decoders.filter { it.supports(MIME_AV1) }
    val h2644k = h264Decoders.any {
        it.decodes4k(
            MIME_H264,
            CodecProfileLevel.AVCProfileMain,
            CodecProfileLevel.AVCProfileHigh,
            CodecProfileLevel.AVCProfileHigh10,
        )
    }
    val hevc4k = hevcDecoders.any { it.decodes4k(MIME_HEVC, CodecProfileLevel.HEVCProfileMain10) }
    val av1_4k = av1Decoders.any { it.decodes4k(MIME_AV1, CodecProfileLevel.AV1ProfileMain10) }
    val decodes4k = h2644k || hevc4k || av1_4k
    return SmartScreenInfo(
        longSidePx = longSide,
        shortSidePx = shortSide,
        hdrFormats = smartHdrFormatsFromDisplayTypes(hdrTypes?.toSet()).formats.let { formats ->
            if (decoders.any { it.supports(MIME_DOLBY_VISION) }) formats else formats - SmartHdr.DOLBY_VISION
        },
        hevcHardware = hevcDecoders.isNotEmpty(),
        av1Hardware = av1Decoders.isNotEmpty(),
        decodes4k = decodes4k,
        hevc4k = hevc4k,
        av1_4k = av1_4k,
        h2644k = h2644k,
        displayHdrCapabilitiesKnown = hdrTypes != null,
        externalDisplay = externalDisplay,
        isTablet = smallestWidthDp >= 600 ||
            ((configuration?.screenLayout ?: 0) and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE,
    )
}

@Suppress("DEPRECATION")
private fun displayHdrTypes(display: Display?, mode: Display.Mode?): IntArray? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        mode?.supportedHdrTypes
    } else {
        display?.hdrCapabilities?.supportedHdrTypes
    }
}.getOrNull()

private fun hardwareVideoDecoders(): List<MediaCodecInfo> = runCatching {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
        !info.isEncoder && info.isHardwareDecoder()
    }
}.getOrDefault(emptyList())

private fun MediaCodecInfo.isHardwareDecoder(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        isHardwareAccelerated
    } else {
        val lower = name.lowercase()
        !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.") && !lower.contains(".sw.")
    }

private fun MediaCodecInfo.supports(mime: String): Boolean =
    supportedTypes.any { it.equals(mime, ignoreCase = true) }

private fun MediaCodecInfo.decodes4k(mime: String, vararg supportedProfiles: Int): Boolean = runCatching {
    val type = supportedTypes.first { it.equals(mime, ignoreCase = true) }
    val capabilities = getCapabilitiesForType(type)
    val video = capabilities.videoCapabilities ?: return@runCatching false
    // Keep resolution, frame-rate and codec-profile checks paired. A decoder supporting one size
    // and another size's frame rate is not proof it can decode either combination.
    val supportsUhd23_976 = video.areSizeAndRateSupported(3840, 2160, 23.976)
    val supportsCinemaUhd23_976 = video.areSizeAndRateSupported(3840, 1600, 23.976)
    val hasRequiredProfile = capabilities.profileLevels.any { it.profile in supportedProfiles }
    (supportsUhd23_976 || supportsCinemaUhd23_976) && hasRequiredProfile
}.getOrDefault(false)
