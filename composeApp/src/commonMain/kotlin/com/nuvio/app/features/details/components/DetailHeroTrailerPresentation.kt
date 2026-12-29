package com.nuvio.app.features.details.components

import com.nuvio.app.features.trailer.TrailerPlaybackSource

/** One resolved Details trailer presentation, including identical subsequent URLs. */
internal class DetailHeroTrailerPresentation(val source: TrailerPlaybackSource)

/** A distinct actual surface mount, even when tablet/phone or Mini Player keeps the same URL. */
internal class DetailHeroTrailerMount(val presentation: DetailHeroTrailerPresentation) {
    fun publishReady(
        current: DetailHeroTrailerMount?,
        currentPresentation: DetailHeroTrailerPresentation?,
        ready: Boolean,
        publish: (Boolean) -> Unit,
    ): Boolean {
        if (current !== this || currentPresentation !== presentation) return false
        publish(ready)
        return true
    }
}

/** Mute controls follow the current rendered output, not merely a resolved URL. */
internal fun detailHeroTrailerControlsReady(
    outputReady: Boolean,
    sourcePresent: Boolean,
    playbackAllowed: Boolean,
    miniPlayerActive: Boolean,
): Boolean = outputReady && sourcePresent && playbackAllowed && !miniPlayerActive
