package com.nuvio.app.features.livetv

import com.nuvio.app.features.player.PlaybackDrm

data class LiveTvChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String? = null,
    val playlistId: String? = null,
    val playlistName: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val streamType: String? = null,
    val stalkerCommand: String? = null,
    val epgId: String? = null,
    val drm: PlaybackDrm? = null,
) {
    override fun toString(): String =
        "LiveTvChannel(id=$id, name=$name, hasStreamUrl=${streamUrl.isNotBlank()}, " +
            "headersCount=${headers.size}, streamType=$streamType, " +
            "hasStalkerCommand=${!stalkerCommand.isNullOrBlank()}, epgId=$epgId, " +
            "drm=${drm?.logDescription ?: "none"})"
}

internal fun distinctLiveTvChannels(channels: List<LiveTvChannel>): List<LiveTvChannel> =
    channels.distinctBy { Triple(it.streamUrl, it.headers, it.streamType to it.drm) }

data class LiveTvEpgProgram(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val description: String? = null,
    val category: String? = null,
) {
    fun isAiringAt(timeMillis: Long): Boolean = timeMillis in startMillis until endMillis

    fun progressAt(timeMillis: Long): Float {
        val duration = endMillis - startMillis
        if (duration <= 0L) return 0f
        return ((timeMillis - startMillis).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }
}

data class LiveTvEpgSource(
    val id: String,
    val name: String,
    val url: String,
    val isEnabled: Boolean = true,
) {
    override fun toString(): String =
        "LiveTvEpgSource(id=$id, name=$name, hasUrl=${url.isNotBlank()}, isEnabled=$isEnabled)"
}

data class LiveTvStalkerSettings(
    val portalUrl: String = "",
    val macAddress: String = "",
    val username: String = "",
    val password: String = "",
    val isEnabled: Boolean = true,
) {
    val isConfigured: Boolean get() = portalUrl.isNotBlank() && macAddress.isNotBlank()

    override fun toString(): String =
        "LiveTvStalkerSettings(isConfigured=$isConfigured, hasUsername=${username.isNotBlank()}, " +
            "hasPassword=${password.isNotBlank()}, isEnabled=$isEnabled)"
}

data class LiveTvXtreamSettings(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val isEnabled: Boolean = true,
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()

    override fun toString(): String =
        "LiveTvXtreamSettings(isConfigured=$isConfigured, hasUsername=${username.isNotBlank()}, " +
            "hasPassword=${password.isNotBlank()}, isEnabled=$isEnabled)"
}

enum class LiveTvPlaylistType {
    Url,
    LocalFile,
}

data class LiveTvPlaylist(
    val id: String,
    val name: String,
    val type: LiveTvPlaylistType,
    val source: String,
    val isEnabled: Boolean = true,
) {
    override fun toString(): String =
        "LiveTvPlaylist(id=$id, name=$name, type=$type, hasSource=${source.isNotBlank()}, isEnabled=$isEnabled)"
}

data class LiveTvUiState(
    val isLoaded: Boolean = false,
    val playlistUrl: String = "",
    val playlists: List<LiveTvPlaylist> = emptyList(),
    val stalkerSettings: LiveTvStalkerSettings = LiveTvStalkerSettings(),
    val xtreamSettings: LiveTvXtreamSettings = LiveTvXtreamSettings(),
    val channels: List<LiveTvChannel> = emptyList(),
    val favoriteChannelIds: Set<String> = emptySet(),
    val lastWatchedChannelId: String? = null,
    val recentChannelIds: List<String> = emptyList(),
    val isChannelGridEnabled: Boolean = false,
    val isNavigationEnabled: Boolean = true,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val epgSources: List<LiveTvEpgSource> = emptyList(),
    val isEpgAutoDetectEnabled: Boolean = true,
    val epgPrograms: Map<String, List<LiveTvEpgProgram>> = emptyMap(),
    val isEpgLoading: Boolean = false,
    val epgErrorMessage: String? = null,
) {
    val hasPlaylist: Boolean
        get() = playlists.isNotEmpty() || playlistUrl.isNotBlank() ||
            stalkerSettings.isConfigured || xtreamSettings.isConfigured

    val showInNavigation: Boolean
        get() = hasPlaylist && isNavigationEnabled
}
