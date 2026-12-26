package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.nuvio.app.features.watchprogress.ResumePromptRepository

/** An in-player episode transition does not replace the navigation route or its launch. */
@Composable
internal fun PlayerScreenRuntime.BindPlayerResumePromptEffect() {
    val launchId = args.launchId ?: return
    val videoId = activeVideoId ?: return
    val metaId = parentMetaId
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber
    val playbackProfileId = profileId
    // Key by logical playback identity, not source URL or frequently changing playback snapshots.
    LaunchedEffect(launchId, playbackProfileId, videoId, metaId, season, episode) {
        ResumePromptRepository.markPlayerEntered(
            videoId = videoId,
            parentMetaId = metaId,
            seasonNumber = season,
            episodeNumber = episode,
            profileId = playbackProfileId,
            launchId = launchId,
        )
    }
}
