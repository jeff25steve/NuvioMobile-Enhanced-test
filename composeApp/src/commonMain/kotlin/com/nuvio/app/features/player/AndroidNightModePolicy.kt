package com.nuvio.app.features.player

enum class NightMode { OFF, LIGHT, MEDIUM, STRONG }

/** Invalid or pre-strength preferences use the legacy Medium behavior. */
internal fun normalizeAndroidNightModeStrength(stored: String?): NightMode =
    NightMode.entries.firstOrNull { it != NightMode.OFF && it.name == stored } ?: NightMode.MEDIUM

internal fun rememberAndroidNightModeStrength(remembered: NightMode, selected: NightMode): NightMode =
    if (selected == NightMode.OFF) remembered.takeUnless { it == NightMode.OFF } ?: NightMode.MEDIUM else selected

internal fun effectiveAndroidNightMode(
    buttonEnabled: Boolean,
    enabled: Boolean,
    rememberedStrength: NightMode,
): NightMode = if (buttonEnabled && enabled) rememberedStrength.takeUnless { it == NightMode.OFF } ?: NightMode.MEDIUM else NightMode.OFF

internal object PlayerNightMode {
    const val MPV_FILTER_LABEL = "@nuvio_night"
    // Preserve the existing Medium filter byte-for-byte, including the limiter.
    const val MPV_FILTER =
        "$MPV_FILTER_LABEL:lavfi=[aresample=ochl=stereo:clev=1.0:slev=0.707,acompressor=threshold=0.089:ratio=4:attack=20:release=250:makeup=3.98,alimiter=limit=0.95]"

    private val lightFilter = MPV_FILTER.replace("makeup=3.98", "makeup=2.0")
    private val strongFilter = MPV_FILTER.replace("makeup=3.98", "makeup=5.62")

    /** Android MPV strength changes retain the same compressor, downmix and limiter. */
    fun androidMpvFilter(mode: NightMode): String? = when (mode) {
        NightMode.OFF -> null
        NightMode.LIGHT -> lightFilter
        NightMode.MEDIUM -> MPV_FILTER
        NightMode.STRONG -> strongFilter
    }
}
