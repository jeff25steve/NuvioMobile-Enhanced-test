package com.nuvio.app.features.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource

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
        val httpFactory = PlayerPlaybackNetworking.createHttpDataSourceFactory(
            defaultRequestHeaders,
            useLongReadTimeout,
        )
        val subtitleHeaderFactory = SubtitleRequestHeaderDataSourceFactory(
            upstreamFactory = httpFactory,
            externalSubtitlesProvider = subtitleProvider,
        )
        val baseFactory: DataSource.Factory = DefaultDataSource.Factory(context, subtitleHeaderFactory)
        val mediaFactory = if (defaultResponseHeaders.isEmpty()) {
            baseFactory
        } else {
            ResponseHeaderOverridingDataSourceFactory(
                upstreamFactory = baseFactory,
                defaultResponseHeaders = defaultResponseHeaders,
            )
        }
        return SubtitleRoutingDataSourceFactory(
            media = mediaFactory,
            subtitles = subtitleDataSourceFactory(context),
            authority = subtitleRouteAuthority,
            externalSubtitlesProvider = subtitleProvider,
        )
    }
    
    fun createHlsSegmentInspectionDataSourceFactory(
        defaultRequestHeaders: Map<String, String>,
        useLongReadTimeout: Boolean,
        useYoutubeChunkedPlayback: Boolean,
    ): DataSource.Factory =
        PlayerPlaybackNetworking.createHttpDataSourceFactory(
            defaultHeaders = defaultRequestHeaders,
            useLongReadTimeout = useLongReadTimeout,
            callTimeoutMs = HLS_SEGMENT_INSPECTION_CALL_TIMEOUT_MS,
        )
}
