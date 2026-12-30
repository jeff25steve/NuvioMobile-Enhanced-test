package com.nuvio.app.features.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.trailer.YoutubeChunkedDataSourceFactory

internal object PlatformPlaybackDataSourceFactory {
    fun create(
        context: Context,
        defaultRequestHeaders: Map<String, String>,
        defaultResponseHeaders: Map<String, String>,
        useYoutubeChunkedPlayback: Boolean,
        useLongReadTimeout: Boolean = false,
        externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle> = emptyList(),
        externalSubtitlesProvider: (() -> List<com.nuvio.app.features.streams.StreamSubtitle>)? = null,
        subtitleRouteAuthority: SubtitleRouteAuthority? = null,
    ): DataSource.Factory {
        val subtitleProvider = externalSubtitlesProvider ?: { externalSubtitles }
        InAppLogger.info(
            "Player/Network",
            "create dataSource httpFactory=${if (useYoutubeChunkedPlayback) "youtube-chunked" else "default-http"} " +
                "requestHeaders=${InAppLogger.headerKeys(defaultRequestHeaders)} " +
                "responseOverrides=${InAppLogger.headerKeys(defaultResponseHeaders)} " +
                "externalSubtitles=${subtitleProvider().size}",
        )

        val networkFactory: DataSource.Factory = if (useYoutubeChunkedPlayback) {
            YoutubeChunkedDataSourceFactory(defaultRequestHeaders = defaultRequestHeaders)
        } else {
            PlayerPlaybackNetworking.createHttpDataSourceFactory(
                defaultRequestHeaders,
                useLongReadTimeout,
            )
        }
        val subtitleHeaderFactory = SubtitleRequestHeaderDataSourceFactory(
            upstreamFactory = networkFactory,
            externalSubtitlesProvider = subtitleProvider,
        )
        val baseFactory: DataSource.Factory = DefaultDataSource.Factory(context, subtitleHeaderFactory)
        val finalFactory = if (defaultResponseHeaders.isEmpty()) {
            baseFactory
        } else {
            ResponseHeaderOverridingDataSourceFactory(
                upstreamFactory = baseFactory,
                defaultResponseHeaders = defaultResponseHeaders,
            )
        }
        return PlaybackLoggingDataSourceFactory(
            upstreamFactory = SubtitleRoutingDataSourceFactory(
                media = finalFactory,
                subtitles = subtitleDataSourceFactory(context),
                authority = subtitleRouteAuthority,
                externalSubtitlesProvider = subtitleProvider,
            ),
            sourceLabel = if (useYoutubeChunkedPlayback) "youtube-chunked" else "default-http",
        )
    }
    
    fun createHlsSegmentInspectionDataSourceFactory(
        defaultRequestHeaders: Map<String, String>,
        useLongReadTimeout: Boolean,
        useYoutubeChunkedPlayback: Boolean,
    ): DataSource.Factory? {
        // The full flavor's YouTube chunked source has its own transport contract. Do not silently
        // bypass it for inspection; retain its existing fallback behavior instead.
        if (useYoutubeChunkedPlayback) return null
        return PlayerPlaybackNetworking.createHttpDataSourceFactory(
            defaultHeaders = defaultRequestHeaders,
            useLongReadTimeout = useLongReadTimeout,
            callTimeoutMs = HLS_SEGMENT_INSPECTION_CALL_TIMEOUT_MS,
        )
    }
}
