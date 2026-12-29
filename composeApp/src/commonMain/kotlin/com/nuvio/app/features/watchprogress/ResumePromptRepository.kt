package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.nextReleasedEpisodeAfter
import com.nuvio.app.features.shuffle.EpisodeShuffleRepository
import com.nuvio.app.features.shuffle.ShuffleSurface
import com.nuvio.app.features.shuffle.shuffleEpisodeProgress
import com.nuvio.app.features.shuffle.watchedShuffleEpisodes
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

object ResumePromptRepository {

    fun markPlayerEntered(videoId: String) {
        ResumePromptStorage.saveWasInPlayer(true)
        ResumePromptStorage.saveLastPlayerVideoId(videoId)
    }

    fun markPlayerExitedNormally() {
        ResumePromptStorage.saveWasInPlayer(false)
        ResumePromptStorage.saveLastPlayerVideoId(null)
    }

    internal suspend fun consumeResumePrompt(owner: ResumePromptOwner): ContinueWatchingItem? {
        val profileId = owner.readIfCurrent { ProfileRepository.activeProfileId } ?: return null
        return consumeResumePromptWhileCurrent(owner, consumeMarker = {
            // ProfileScopedKey reads the live numeric slot; hold the exact original
            // account/profile lease through this short in-memory preference transaction.
            if (!ResumePromptStorage.loadWasInPlayer()) null else {
                val videoId = ResumePromptStorage.loadLastPlayerVideoId()
                ResumePromptStorage.saveWasInPlayer(false)
                ResumePromptStorage.saveLastPlayerVideoId(null)
                videoId
            }
        }) { videoId ->
            WatchProgressRepository.ensureLoaded()
            if (!owner.isCurrent()) return@consumeResumePromptWhileCurrent null
            val entry = WatchProgressRepository.progressForVideo(videoId)
                ?: return@consumeResumePromptWhileCurrent null
            if (!owner.isCurrent()) return@consumeResumePromptWhileCurrent null
            if (entry.isResumable) return@consumeResumePromptWhileCurrent entry.toContinueWatchingItem()
            if (!entry.isEpisode) return@consumeResumePromptWhileCurrent null

            val meta = MetaDetailsRepository.fetch(
                type = entry.parentMetaType,
                id = entry.parentMetaId,
            ) ?: return@consumeResumePromptWhileCurrent null

            currentCoroutineContext().ensureActive()
            if (!owner.isCurrent()) return@consumeResumePromptWhileCurrent null
            EpisodeShuffleRepository.ensureLoaded()
            if (!owner.isCurrent()) return@consumeResumePromptWhileCurrent null
            val settings = EpisodeShuffleRepository.uiState.value.settings(meta.id, meta.type)
            val nextEpisode = if (settings.enabled) {
                WatchedRepository.ensureLoaded()
                if (!owner.isCurrent()) return@consumeResumePromptWhileCurrent null
                val watched = watchedShuffleEpisodes(meta.id, meta.type, meta.videos, WatchedRepository.uiState.value.watchedKeys)
                val progress = shuffleEpisodeProgress(meta.id, WatchProgressRepository.uiState.value.entries)
                currentCoroutineContext().ensureActive()
                // Selection mutates the bounded local shuffle session; never select
                // for a replacement owner sharing this numeric profile slot.
                owner.readIfCurrent {
                    EpisodeShuffleRepository.shuffle.select(
                        profileId, meta.id, meta.videos, settings.includeWatched,
                        watched, progress,
                        ShuffleSurface.PLAYBACK, current = entry.seasonNumber!! to entry.episodeNumber!!,
                    )
                }
            } else meta.nextReleasedEpisodeAfter(
                seasonNumber = entry.seasonNumber,
                episodeNumber = entry.episodeNumber,
                todayIsoDate = CurrentDateProvider.todayIsoDate(),
            )
            if (nextEpisode == null) return@consumeResumePromptWhileCurrent null

            entry.toUpNextContinueWatchingItem(nextEpisode).let { item ->
                if (settings.enabled) item.copy(shufflePlayback = true, isReleaseAlert = false, isNewSeasonRelease = false)
                else item
            }
        }
    }
}
