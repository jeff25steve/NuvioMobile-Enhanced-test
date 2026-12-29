package com.nuvio.app.features.home.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.app.features.trailer.TrailerPlaybackSource

/** One actual player composition, even when the presentation and URLs do not change. */
internal class HomeHeroTrailerMount {
    internal var outputReady by mutableStateOf(false)
}

/** One resolved trailer presentation, even when subsequent requests resolve to identical URLs. */
internal class HomeHeroTrailerPresentation(val source: TrailerPlaybackSource) {
    var currentMount by mutableStateOf<HomeHeroTrailerMount?>(null)
        private set

    val outputReady: Boolean get() = currentMount?.outputReady == true

    fun attach(mount: HomeHeroTrailerMount) {
        if (currentMount === mount) return
        currentMount?.outputReady = false
        mount.outputReady = false
        currentMount = mount
    }

    fun detach(mount: HomeHeroTrailerMount) {
        mount.outputReady = false
        if (currentMount === mount) currentMount = null
    }

    fun isCurrentMount(current: HomeHeroTrailerPresentation?, mount: HomeHeroTrailerMount): Boolean =
        current === this && currentMount === mount

    fun publishReady(current: HomeHeroTrailerPresentation?, mount: HomeHeroTrailerMount, ready: Boolean): Boolean {
        if (!isCurrentMount(current, mount)) return false
        mount.outputReady = ready
        return true
    }
}
