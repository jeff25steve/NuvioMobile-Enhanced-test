package com.nuvio.app.features.player

import androidx.media3.datasource.DataSource
import com.nuvio.app.features.trailer.YoutubeChunkedDataSourceFactory

internal object FlavorPlaybackTransport : PlaybackDistributionTransport {
    override val networkDiagnosticsEnabled = true

    override fun usesYoutubeChunkedPlayback(requested: Boolean): Boolean = requested

    override fun createYoutubeChunkedFactory(defaultRequestHeaders: Map<String, String>): DataSource.Factory =
        YoutubeChunkedDataSourceFactory(defaultRequestHeaders = defaultRequestHeaders)
}
