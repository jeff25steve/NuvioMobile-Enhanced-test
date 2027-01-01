package com.nuvio.app.features.details.components

import androidx.compose.runtime.Composable
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.features.details.MetaVideo
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.downloads_episode_fallback_title
import nuvio.composeapp.generated.resources.streams_episode_fallback_title
import org.jetbrains.compose.resources.stringResource

/** Presentation only: never replace the actual MetaVideo or playback metadata. */
internal fun hideEpisodeBrowsingText(enabled: Boolean, isEpisodic: Boolean, isWatched: Boolean): Boolean =
    enabled && isEpisodic && !isWatched

internal data class EpisodeBrowsingText(
    val title: String,
    val overview: String?,
    val artworkDescription: String?,
)

internal fun episodeBrowsingText(
    video: MetaVideo,
    hidden: Boolean,
    revealedTitle: String,
    neutralTitle: String,
): EpisodeBrowsingText =
    if (hidden) EpisodeBrowsingText(neutralTitle, null, null)
    else EpisodeBrowsingText(revealedTitle, video.overview, video.title)

internal fun MetaVideo.matchesEpisodeBrowsingQuery(query: String, episodeNumber: Int?, hidden: Boolean): Boolean {
    if (episodeNumber != null && episode == episodeNumber) return true
    if (hidden) return false
    return title.contains(query, ignoreCase = true) || overview?.contains(query, ignoreCase = true) == true
}

@Composable
internal fun episodeBrowsingTextForUi(
    video: MetaVideo,
    hidden: Boolean,
    localizeRevealedTitle: Boolean = true,
): EpisodeBrowsingText {
    val neutralTitle = if (hidden) {
        video.episode?.let { stringResource(Res.string.downloads_episode_fallback_title, it) }
            ?: stringResource(Res.string.streams_episode_fallback_title)
    } else ""
    val revealedTitle = if (hidden) "" else if (localizeRevealedTitle) {
        localizedEpisodeTitle(video.title, video.episode) ?: video.title
    } else video.title
    return episodeBrowsingText(video, hidden, revealedTitle, neutralTitle)
}
