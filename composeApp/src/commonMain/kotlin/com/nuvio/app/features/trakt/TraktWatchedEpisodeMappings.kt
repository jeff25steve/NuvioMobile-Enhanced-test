package com.nuvio.app.features.trakt

import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal object TraktWatchedEpisodeMappings {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = SynchronizedObject()
    private class MappingAttempt(val episodes: Set<Pair<Int, Int>>)
    private val resolved = mutableMapOf<String, MappingAttempt>()
    private val semaphore = Semaphore(MAPPING_CONCURRENCY)
    private val mutableRemapped = MutableStateFlow<Map<String, Map<Pair<Int, Int>, EpisodeMappingEntry>>>(emptyMap())

    val remapped: StateFlow<Map<String, Map<Pair<Int, Int>, EpisodeMappingEntry>>> = mutableRemapped.asStateFlow()

    internal var projection: () -> TraktSnapshotProjection = { TraktSyncRepository.projection.value }
    internal var activeProfileId: () -> Int = { ProfileRepository.activeProfileId }
    internal var resolveEpisode: suspend (contentId: String, season: Int, episode: Int) -> AddonEpisodeResolution =
        { contentId, season, episode ->
            TraktAddonEpisodeCache.resolve(contentId, season, episode)
        }

    suspend fun resolve(contentId: String) {
        val (keys, episodes) = projection().watchedShowKeys(contentId) ?: return
        val pending = episodes.toSet()
        if (pending.isEmpty()) return
        val profileId = activeProfileId()
        val requestKey = "$profileId|${keys.sorted().joinToString(",")}"
        val attempt = synchronized(lock) {
            if (resolved[requestKey]?.episodes == pending) return
            MappingAttempt(pending).also { resolved[requestKey] = it }
        }
        fun abandon() {
            synchronized(lock) {
                if (resolved[requestKey] === attempt) resolved.remove(requestKey)
            }
        }
        val mapped = linkedMapOf<Pair<Int, Int>, EpisodeMappingEntry>()
        try {
            for (episode in pending) {
                val resolution = semaphore.withPermit {
                    val current = synchronized(lock) {
                        resolved[requestKey] === attempt && activeProfileId() == profileId
                    }
                    if (!current) null else resolveEpisode(contentId, episode.first, episode.second)
                }
                when (resolution) {
                    null,
                    AddonEpisodeResolution.Unavailable -> {
                        abandon()
                        return
                    }
                    AddonEpisodeResolution.Unchanged -> Unit
                    is AddonEpisodeResolution.Mapped -> mapped[episode] = resolution.entry
                }
            }
        } catch (error: CancellationException) {
            abandon()
            throw error
        } catch (_: Exception) {
            abandon()
            return
        }
        synchronized(lock) {
            if (resolved[requestKey] !== attempt) return
            if (activeProfileId() != profileId) {
                resolved.remove(requestKey)
                return
            }
            mutableRemapped.update { current ->
                val withoutShow = current - keys
                if (mapped.isEmpty()) withoutShow else withoutShow + keys.associateWith { mapped.toMap() }
            }
        }
    }

    fun resolveAsync(contentIds: Collection<String>) {
        val unique = contentIds.map(String::trim).filter(String::isNotBlank).distinct()
        if (unique.isEmpty()) return
        scope.launch { unique.forEach { contentId -> resolve(contentId) } }
    }

    fun clear() {
        synchronized(lock) {
            resolved.clear()
            mutableRemapped.value = emptyMap()
        }
    }
}

private const val MAPPING_CONCURRENCY = 4
