package com.nuvio.app.features.trakt

import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class CachedAddonEpisode(val entry: EpisodeMappingEntry?)

internal object TraktAddonEpisodeCache {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = SynchronizedObject()
    private val saveMutex = Mutex()
    private val episodes = mutableMapOf<String, StoredAddonEpisode>()
    private val loads = mutableMapOf<Int, Deferred<Unit>>()
    private val pendingSaves = mutableMapOf<Int, Deferred<Unit>>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
    private val mutableVersion = MutableStateFlow(0L)

    val version: StateFlow<Long> = mutableVersion.asStateFlow()

    internal var workerScope: CoroutineScope? = null
    internal var storage: TraktEpisodeMappingPayloadStore = PlatformTraktEpisodeMappingPayloadStore
    internal var activeProfileId: () -> Int = { ProfileRepository.activeProfileId }
    internal var now: () -> Long = { TraktPlatformClock.nowEpochMs() }
    internal var saveDelayMs: Long = SAVE_DELAY_MS
    internal var resolver: suspend (contentId: String, season: Int, episode: Int, title: String?) -> AddonEpisodeResolution =
        { contentId, season, episode, title ->
            TraktEpisodeMappingService.resolveAddonEpisode(contentId, "series", season, episode, title)
        }

    fun known(contentId: String, season: Int, episode: Int): CachedAddonEpisode? {
        val profileId = activeProfileId()
        loadAsync(profileId)
        val stored = synchronized(lock) { freshEpisode(key(profileId, contentId, season, episode)) } ?: return null
        return CachedAddonEpisode(stored.entry())
    }

    suspend fun resolve(contentId: String, season: Int, episode: Int, title: String? = null): AddonEpisodeResolution {
        val profileId = activeProfileId()
        val load = loadAsync(profileId)
        load.await()
        val key = key(profileId, contentId, season, episode)
        synchronized(lock) {
            if (loads[profileId] === load) freshEpisode(key) else null
        }?.let { return it.resolution() }
        val resolution = resolver(contentId, season, episode, title)
        val mapped = (resolution as? AddonEpisodeResolution.Mapped)?.entry
        if (resolution == AddonEpisodeResolution.Unavailable) return resolution
        synchronized(lock) {
            // The profile can be cleared and loaded again while the resolver is suspended.
            if (loads[profileId] !== load) return resolution
            episodes[key] = StoredAddonEpisode(
                contentId = contentId.trim(),
                season = season,
                episode = episode,
                resolvedAtMs = now(),
                addonSeason = mapped?.season,
                addonEpisode = mapped?.episode,
                title = mapped?.title,
                videoId = mapped?.videoId,
                airedAtMs = mapped?.airedAtMs,
            )
        }
        scheduleSave(profileId, load)
        return resolution
    }

    /** Caller holds [lock]. Apply the same age limit to memory and restored entries. */
    private fun freshEpisode(key: String): StoredAddonEpisode? {
        val stored = episodes[key] ?: return null
        if (stored.resolvedAtMs >= now() - MAX_AGE_MS) return stored
        episodes.remove(key)
        return null
    }

    fun clear() {
        synchronized(lock) {
            episodes.clear()
            loads.clear()
            pendingSaves.clear()
        }
        mutableVersion.update { it + 1 }
    }

    private fun loadAsync(profileId: Int): Deferred<Unit> {
        val load = synchronized(lock) {
            loads[profileId]?.let { return it }
            CompletableDeferred<Unit>().also { loads[profileId] = it }
        }
        (workerScope ?: scope).launch {
            val stored = try {
                storage.load(profileId)?.let { json.decodeFromString(StoredAddonEpisodes.serializer(), it) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            val cutoff = now() - MAX_AGE_MS
            val restored = stored?.takeIf { it.version == STORAGE_VERSION }?.episodes.orEmpty()
                .filter { it.resolvedAtMs >= cutoff }
            synchronized(lock) {
                if (loads[profileId] === load) {
                    restored.forEach { item ->
                        val itemKey = key(profileId, item.contentId, item.season, item.episode)
                        if (itemKey !in episodes) episodes[itemKey] = item
                    }
                }
            }
            load.complete(Unit)
            if (restored.isNotEmpty()) mutableVersion.update { it + 1 }
        }
        return load
    }

    private fun scheduleSave(profileId: Int, load: Deferred<Unit>) {
        synchronized(lock) {
            if (loads[profileId] !== load || pendingSaves[profileId] === load) return
            pendingSaves[profileId] = load
        }
        (workerScope ?: scope).launch {
            delay(saveDelayMs)
            // Serialize snapshot creation and the write. A completed older write
            // must not replace a newer snapshot, even after clear/reload.
            saveMutex.withLock {
                val prefix = "$profileId|"
                val payload = synchronized(lock) {
                    if (loads[profileId] !== load || pendingSaves[profileId] !== load) return@withLock
                    pendingSaves.remove(profileId)
                    val cutoff = now() - MAX_AGE_MS
                    episodes.filterKeys { it.startsWith(prefix) }.values
                        .filter { it.resolvedAtMs >= cutoff }
                        .sortedByDescending(StoredAddonEpisode::resolvedAtMs)
                        .take(MAX_STORED_EPISODES)
                }
                try {
                    storage.save(
                        profileId,
                        json.encodeToString(StoredAddonEpisodes.serializer(), StoredAddonEpisodes(STORAGE_VERSION, payload)),
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun key(profileId: Int, contentId: String, season: Int, episode: Int): String =
        "$profileId|${contentId.trim()}|$season|$episode"
}

internal interface TraktEpisodeMappingPayloadStore {
    fun load(profileId: Int): String?
    suspend fun save(profileId: Int, payload: String)
}

private object PlatformTraktEpisodeMappingPayloadStore : TraktEpisodeMappingPayloadStore {
    override fun load(profileId: Int): String? = TraktSyncStorage.loadEpisodeMappings(profileId)

    override suspend fun save(profileId: Int, payload: String) {
        TraktSyncStorage.saveEpisodeMappings(profileId, payload)
    }
}

@Serializable
private data class StoredAddonEpisodes(
    val version: Int = 0,
    val episodes: List<StoredAddonEpisode> = emptyList(),
)

@Serializable
private data class StoredAddonEpisode(
    val contentId: String,
    val season: Int,
    val episode: Int,
    val resolvedAtMs: Long,
    val addonSeason: Int? = null,
    val addonEpisode: Int? = null,
    val title: String? = null,
    val videoId: String? = null,
    val airedAtMs: Long? = null,
)

private fun StoredAddonEpisode.entry(): EpisodeMappingEntry? =
    if (addonSeason != null && addonEpisode != null) {
        EpisodeMappingEntry(
            season = addonSeason,
            episode = addonEpisode,
            title = title,
            videoId = videoId,
            airedAtMs = airedAtMs,
        )
    } else {
        null
    }

private fun StoredAddonEpisode.resolution(): AddonEpisodeResolution =
    entry()?.let(AddonEpisodeResolution::Mapped) ?: AddonEpisodeResolution.Unchanged

private const val STORAGE_VERSION = 1
private const val MAX_AGE_MS = 30L * 24L * 60L * 60L * 1_000L
private const val SAVE_DELAY_MS = 1_000L
private const val MAX_STORED_EPISODES = 5_000
