package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.nextReleasedEpisodeAfter
import com.nuvio.app.features.shuffle.EpisodeShuffleRepository
import com.nuvio.app.features.shuffle.ShuffleSurface
import com.nuvio.app.features.shuffle.shuffleEpisodeProgress
import com.nuvio.app.features.shuffle.watchedShuffleEpisodes
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

object ResumePromptRepository {
    // Keep ownership in memory; the durable marker still survives a process exit.
    // Serialize the short ownership/storage transaction with account cleanup.
    private val markerLock = SynchronizedObject()
    private val markerOwnersByProfile = mutableMapOf<Int, Long>()

    fun markPlayerEntered(
        videoId: String,
        parentMetaId: String? = null,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        profileId: Int = ProfileRepository.activeProfileId,
        launchId: Long,
    ) {
        synchronized(markerLock) {
            if (videoId.isBlank() || ProfileRepository.activeProfileId != profileId) return
            markerOwnersByProfile[profileId] = launchId
            ResumePromptStorage.savePendingPrompt(
                profileId,
                ResumePromptIdentity(videoId, parentMetaId?.takeIf(String::isNotBlank), seasonNumber, episodeNumber),
            )
        }
    }

    fun markPlayerExitedNormally(launchId: Long) {
        synchronized(markerLock) {
            val profileId = markerOwnersByProfile.entries.firstOrNull { it.value == launchId }?.key ?: return
            markerOwnersByProfile.remove(profileId)
            ResumePromptStorage.savePendingPrompt(profileId, null)
        }
    }

    internal fun clearMarkerOwners() {
        synchronized(markerLock) { markerOwnersByProfile.clear() }
    }

    suspend fun consumeResumePrompt(): ContinueWatchingItem? {
        val profileId = ProfileRepository.activeProfileId
        val identity = synchronized(markerLock) {
            if (profileId in markerOwnersByProfile) null else ResumePromptStorage.consumePendingPrompt(profileId)
        } ?: return null

        WatchProgressRepository.ensureLoaded()
        if (ProfileRepository.activeProfileId != profileId) return null
        val entry = identity.resolve(WatchProgressRepository::progressForVideo) ?: return null
        if (ProfileRepository.activeProfileId != profileId) return null

        if (entry.isResumable) {
            return entry.toContinueWatchingItem()
        }

        if (!entry.isEpisode) return null

        val meta = MetaDetailsRepository.fetch(
            type = entry.parentMetaType,
            id = entry.parentMetaId,
        ) ?: return null

        currentCoroutineContext().ensureActive()
        if (ProfileRepository.activeProfileId != profileId) return null
        EpisodeShuffleRepository.ensureLoaded()
        val settings = EpisodeShuffleRepository.uiState.value.settings(meta.id, meta.type)
        val nextEpisode = if (settings.enabled) {
            WatchedRepository.ensureLoaded()
            EpisodeShuffleRepository.shuffle.select(
                profileId, meta.id, meta.videos, settings.includeWatched,
                watchedShuffleEpisodes(meta.id, meta.type, meta.videos, WatchedRepository.uiState.value.watchedKeys),
                shuffleEpisodeProgress(meta.id, WatchProgressRepository.uiState.value.entries),
                ShuffleSurface.PLAYBACK, current = entry.seasonNumber!! to entry.episodeNumber!!,
            )
        } else meta.nextReleasedEpisodeAfter(
            seasonNumber = entry.seasonNumber,
            episodeNumber = entry.episodeNumber,
            todayIsoDate = CurrentDateProvider.todayIsoDate(),
        )
        if (nextEpisode == null) return null

        return entry.toUpNextContinueWatchingItem(nextEpisode).let { item ->
            if (settings.enabled) item.copy(shufflePlayback = true, isReleaseAlert = false, isNewSeasonRelease = false)
            else item
        }
    }
}
