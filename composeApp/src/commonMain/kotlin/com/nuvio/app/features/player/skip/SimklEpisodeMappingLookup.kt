package com.nuvio.app.features.player.skip

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class SimklEpisodeMappingLookup(
    private val clock: TimeSource = TimeSource.Monotonic,
    private val capacity: Int = 128,
) {
    private data class CacheKey(val simklId: Long, val type: String)
    private data class Entry(
        val mappings: List<SimklIdResolver.EpisodeMapping>,
        val refreshAt: TimeMark,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = SynchronizedObject()
    private val episodeCache = LinkedHashMap<CacheKey, Entry>()
    private var generation = 0L

    suspend fun get(
        simklId: Long,
        type: String,
        load: suspend (Long, String) -> String,
    ): List<SimklIdResolver.EpisodeMapping> {
        val key = CacheKey(simklId, type)
        val requestGeneration = synchronized(lock) {
            episodeCache.remove(key)?.let { cached ->
                episodeCache[key] = cached
                if (!cached.refreshAt.hasPassedNow()) return cached.mappings
            }
            generation
        }
        val mapping = try {
            val episodes = json.parseToJsonElement(load(simklId, type)) as? JsonArray
            episodes.orEmpty().mapNotNull { ep ->
                val obj = ep as? JsonObject ?: return@mapNotNull null
                val epNum = (obj["episode"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                val tvdb = obj["tvdb"] as? JsonObject ?: return@mapNotNull null
                val tvdbSeason = (tvdb["season"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                val tvdbEpisode = (tvdb["episode"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                if (epNum > 0 && tvdbSeason > 0 && tvdbEpisode > 0) {
                    SimklIdResolver.EpisodeMapping(epNum, tvdbSeason, tvdbEpisode)
                } else null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        return synchronized(lock) {
            if (requestGeneration != generation) return@synchronized mapping
            val previous = episodeCache[key]
            // Don't replace known coordinates with a transient miss, or shorten a newer success.
            if (mapping.isEmpty() && previous != null && !previous.refreshAt.hasPassedNow()) {
                return@synchronized previous.mappings
            }
            val result = mapping.ifEmpty { previous?.mappings.orEmpty() }
            val ttl = if (mapping.isEmpty()) 60.seconds else 30.minutes
            episodeCache.remove(key)
            episodeCache[key] = Entry(result, clock.markNow() + ttl)
            while (episodeCache.size > capacity) episodeCache.remove(episodeCache.keys.first())
            result
        }
    }

    fun clear() = synchronized(lock) {
        episodeCache.clear()
        generation++
    }
}
