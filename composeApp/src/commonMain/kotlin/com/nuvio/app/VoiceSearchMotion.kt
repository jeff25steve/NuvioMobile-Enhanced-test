package com.nuvio.app

/**
 * Motion policy for the voice-search chooser.
 *
 * Normal motion uses short fades and spring placement to preserve spatial continuity.
 * Reduce Motion removes spatial movement and scrolling while retaining brief fades so
 * result changes remain perceivable.
 */
internal data class VoiceSearchMotionProfile(
    val itemFadeInMillis: Int,
    val itemFadeOutMillis: Int,
    val contentFadeMillis: Int,
    val itemPlacementEnabled: Boolean,
    val animateFilterScroll: Boolean,
)

internal fun voiceSearchMotionProfile(reduceMotion: Boolean): VoiceSearchMotionProfile =
    if (reduceMotion) {
        VoiceSearchMotionProfile(
            itemFadeInMillis = 110,
            itemFadeOutMillis = 90,
            contentFadeMillis = 120,
            itemPlacementEnabled = false,
            animateFilterScroll = false,
        )
    } else {
        VoiceSearchMotionProfile(
            itemFadeInMillis = 170,
            itemFadeOutMillis = 130,
            contentFadeMillis = 190,
            itemPlacementEnabled = true,
            animateFilterScroll = true,
        )
    }
