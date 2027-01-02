package com.nuvio.app.features.player

import androidx.media3.datasource.DataSource

internal object FlavorPlaybackTransport : PlaybackDistributionTransport {
    override val networkDiagnosticsEnabled = false

    override fun usesYoutubeChunkedPlayback(requested: Boolean): Boolean = false

    override fun createYoutubeChunkedFactory(defaultRequestHeaders: Map<String, String>): DataSource.Factory =
        error("YouTube chunked transport is unavailable in this distribution")
}
