package com.nuvio.app.features.trailer

/** The package/runtime role supplies the implementation; core sees only the static ABI. */
object DistributionTrailerSelector {
    @JvmStatic
    fun backend(): TrailerPlaybackBackend = FlavorTrailerPlaybackBackend
}
