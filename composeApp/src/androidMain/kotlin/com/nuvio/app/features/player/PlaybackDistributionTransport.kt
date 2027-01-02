package com.nuvio.app.features.player

import androidx.media3.datasource.DataSource

/**
 * Narrow distribution-only transport capability. The common factory owns all
 * subtitle routing, response overrides and redacted diagnostics.
 */
internal interface PlaybackDistributionTransport {
    val networkDiagnosticsEnabled: Boolean

    fun usesYoutubeChunkedPlayback(requested: Boolean): Boolean

    fun createYoutubeChunkedFactory(defaultRequestHeaders: Map<String, String>): DataSource.Factory
}
