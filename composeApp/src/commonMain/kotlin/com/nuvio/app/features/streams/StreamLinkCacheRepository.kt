package com.nuvio.app.features.streams

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

@Serializable
data class CachedStreamLink(
    val url: String = "",
    val streamName: String,
    val addonName: String,
    val addonId: String,
    val cachedAtMs: Long,
    val requestHeaders: Map<String, String> = emptyMap(),
    val responseHeaders: Map<String, String> = emptyMap(),
    val filename: String? = null,
    val videoHash: String? = null,
    val videoSize: Long? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val sources: List<String> = emptyList(),
    val bingeGroup: String? = null,
    val streamType: String? = null,
    val contentLanguage: String? = null,
    val addonLogo: String? = null,
    val streamDescription: String? = null,
    /** Built-in Usenet NZB URL, stored only after the indexer API key has been stripped. */
    val nzbUrl: String? = null,
    val releaseTitle: String? = null,
    val publishedAt: Long? = null,
    val usenetSeason: Int? = null,
    val usenetEpisode: Int? = null,
    val requiresClearKey: Boolean = false,
    // ClearKey material is memory-only; never serialize it into SharedPreferences/NSUserDefaults.
    @Transient val clearKeys: String? = null,
) {
    // The generated data-class toString() would expose signed URLs, request headers and ClearKey
    // material. Keep diagnostics useful without ever rendering playback credentials or key bytes.
    override fun toString(): String =
        "CachedStreamLink(streamName=$streamName, addonName=$addonName, addonId=$addonId, " +
            "cachedAtMs=$cachedAtMs, requiresClearKey=$requiresClearKey, " +
            "clearKeys=${if (clearKeys.isNullOrBlank()) "none" else "[REDACTED]"})"
}

internal expect fun epochMs(): Long

/**
 * Reject future-dated entries after a backwards wall-clock adjustment.
 * The maximum-age boundary remains inclusive for previously valid cache entries.
 */
internal fun <Element, Value> decodePayloadOnce(
    raw: String,
    parse: (String) -> Element?,
    hasLegacyClearKeys: (Element) -> Boolean,
    decode: (Element) -> Value?,
): Value? {
    val element = runCatching { parse(raw) }.getOrNull() ?: return null
    if (hasLegacyClearKeys(element)) return null
    return runCatching { decode(element) }.getOrNull()
}

internal fun isCachedStreamLinkFresh(cachedAtMs: Long, nowMs: Long, maxAgeMs: Long): Boolean {
    if (maxAgeMs <= 0L || cachedAtMs <= 0L || cachedAtMs > nowMs) return false
    return nowMs - cachedAtMs <= maxAgeMs
}

/** Exact data source used to compute a video hash. Never render URLs or credentials in diagnostics. */
internal sealed class StreamHashSource {
    final override fun toString(): String = "StreamHashSource"
    abstract fun matches(entry: CachedStreamLink): Boolean

    data class Direct(
        val url: String,
        val requestHeaders: Map<String, String>,
        val responseHeaders: Map<String, String>,
    ) : StreamHashSource() {
        override fun matches(entry: CachedStreamLink): Boolean =
            url.isNotBlank() && entry.url == url &&
                entry.requestHeaders == requestHeaders && entry.responseHeaders == responseHeaders
    }

    data class Torrent(val infoHash: String, val fileIndex: Int?, val filename: String?) : StreamHashSource() {
        override fun matches(entry: CachedStreamLink): Boolean =
            (fileIndex?.let { it >= 0 } == true || !filename.isNullOrBlank()) &&
                entry.url.isBlank() && entry.nzbUrl.isNullOrBlank() &&
                entry.infoHash.equals(infoHash, ignoreCase = true) && entry.fileIdx == fileIndex &&
                entry.filename == filename
    }

    data class Usenet(
        val keptNzbUrl: String,
        val addonId: String,
        val season: Int?,
        val episode: Int?,
    ) : StreamHashSource() {
        override fun matches(entry: CachedStreamLink): Boolean =
            entry.url.isBlank() && entry.nzbUrl == keptNzbUrl && entry.addonId == addonId &&
                entry.usenetSeason == season && entry.usenetEpisode == episode
    }
}

/** Short-lived in-process snapshot of an existing source-matched cache entry. */
internal class StreamLinkVideoHashTarget internal constructor(
    internal val storageKey: String,
    internal val profileId: Int,
    internal val raw: String,
) {
    override fun toString(): String = "StreamLinkVideoHashTarget"
}

object StreamLinkCacheRepository {
    // Serialize all entry reads/repairs/writes against the hash compare-and-update.
    private val entryLock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }
    private val clearKeyCacheLock = SynchronizedObject()
    private val clearKeyCache = BoundedAccessOrderedCache<String, String>(maxEntries = 32)
    private var clearKeyCacheScope: String? = null

    internal fun scopedStorageKey(contentKey: String, profileId: Int): String =
        streamLinkCacheStorageKey(hashedKey(contentKey), profileId)

    private fun scopedCacheKey(contentKey: String): Pair<String, String> {
        val storageKey = hashedKey(contentKey)
        return storageKey to scopedStorageKey(contentKey, ProfileRepository.activeProfileId)
    }

    private fun ensureClearKeyCacheScope(scopeKey: String) {
        synchronized(clearKeyCacheLock) {
            if (clearKeyCacheScope != scopeKey) {
                clearKeyCache.clear()
                clearKeyCacheScope = scopeKey
            }
        }
    }

    private fun rememberClearKeys(scopedKey: String, clearKeys: String?) {
        val scopeKey = ProfileScopedKey.of("__clear_key_cache_scope__")
        ensureClearKeyCacheScope(scopeKey)
        synchronized(clearKeyCacheLock) {
            if (clearKeys.isNullOrBlank()) {
                clearKeyCache.remove(scopedKey)
            } else {
                clearKeyCache.put(scopedKey, clearKeys)
            }
        }
    }

    private fun inMemoryClearKeys(scopedKey: String): String? {
        val scopeKey = ProfileScopedKey.of("__clear_key_cache_scope__")
        ensureClearKeyCacheScope(scopeKey)
        return synchronized(clearKeyCacheLock) { clearKeyCache.get(scopedKey) }
    }

    internal fun clearInMemoryClearKeys() {
        synchronized(clearKeyCacheLock) {
            clearKeyCache.clear()
            clearKeyCacheScope = null
        }
    }

    fun contentKey(
        type: String,
        videoId: String,
        parentMetaId: String? = null,
        season: Int? = null,
        episode: Int? = null,
    ): String {
        val normalizedType = type.lowercase()
        return if (!parentMetaId.isNullOrBlank() && season != null && episode != null) {
            "$normalizedType|${parentMetaId.trim()}|s$season|e$episode|$videoId"
        } else {
            "$normalizedType|$videoId"
        }
    }

    fun save(
        contentKey: String,
        url: String,
        streamName: String,
        addonName: String,
        addonId: String,
        requestHeaders: Map<String, String> = emptyMap(),
        responseHeaders: Map<String, String> = emptyMap(),
        filename: String? = null,
        videoHash: String? = null,
        videoSize: Long? = null,
        infoHash: String? = null,
        fileIdx: Int? = null,
        sources: List<String> = emptyList(),
        bingeGroup: String? = null,
        streamType: String? = null,
        contentLanguage: String? = null,
        addonLogo: String? = null,
        streamDescription: String? = null,
        clearKeys: String? = null,
        nzbUrl: String? = null,
        releaseTitle: String? = null,
        publishedAt: Long? = null,
        usenetSeason: Int? = null,
        usenetEpisode: Int? = null,
    ) = synchronized(entryLock) {
        val (storageKey, scopedKey) = scopedCacheKey(contentKey)
        rememberClearKeys(scopedKey, clearKeys)
        val entry = CachedStreamLink(
            url = url,
            streamName = streamName,
            addonName = addonName,
            addonId = addonId,
            cachedAtMs = epochMs(),
            requestHeaders = requestHeaders,
            responseHeaders = responseHeaders,
            filename = filename,
            videoHash = videoHash,
            videoSize = videoSize,
            infoHash = infoHash,
            fileIdx = fileIdx,
            sources = sources,
            bingeGroup = bingeGroup,
            streamType = streamType,
            contentLanguage = contentLanguage,
            addonLogo = addonLogo,
            streamDescription = streamDescription,
            nzbUrl = nzbUrl,
            releaseTitle = releaseTitle,
            publishedAt = publishedAt,
            usenetSeason = usenetSeason,
            usenetEpisode = usenetEpisode,
            requiresClearKey = !clearKeys.isNullOrBlank(),
        )
        val payload = json.encodeToString(CachedStreamLink.serializer(), entry)
        StreamLinkCacheStorage.saveEntry(storageKey, payload)
    }

    fun remove(contentKey: String) = synchronized(entryLock) {
        val (storageKey, scopedKey) = scopedCacheKey(contentKey)
        rememberClearKeys(scopedKey, null)
        StreamLinkCacheStorage.removeEntry(storageKey)
    }

    fun getValid(contentKey: String, maxAgeMs: Long): CachedStreamLink? = synchronized(entryLock) {
        val (storageKey, scopedKey) = scopedCacheKey(contentKey)
        if (maxAgeMs <= 0L) {
            rememberClearKeys(scopedKey, null)
            return@synchronized null
        }
        val raw = StreamLinkCacheStorage.loadEntry(storageKey) ?: return@synchronized null
        val entry = decodePayloadOnce(
            raw = raw,
            parse = { payload -> json.parseToJsonElement(payload) as? JsonObject },
            hasLegacyClearKeys = { element -> element.containsKey("clearKeys") },
            decode = { element -> json.decodeFromJsonElement(CachedStreamLink.serializer(), element) },
        ) ?: run {
            StreamLinkCacheStorage.removeEntry(storageKey)
            rememberClearKeys(scopedKey, null)
            return@synchronized null
        }
        if (!isCachedStreamLinkFresh(entry.cachedAtMs, epochMs(), maxAgeMs)) {
            StreamLinkCacheStorage.removeEntry(storageKey)
            rememberClearKeys(scopedKey, null)
            return@synchronized null
        }
        if (entry.url.isBlank() && entry.infoHash.isNullOrBlank() && entry.nzbUrl.isNullOrBlank()) {
            StreamLinkCacheStorage.removeEntry(storageKey)
            rememberClearKeys(scopedKey, null)
            return@synchronized null
        }
        val clearKeys = inMemoryClearKeys(scopedKey)
        if (entry.requiresClearKey && clearKeys.isNullOrBlank()) {
            // The key was intentionally not persisted; resolve the stream again after process restart.
            StreamLinkCacheStorage.removeEntry(storageKey)
            return@synchronized null
        }
        entry.copy(clearKeys = clearKeys)
    }

    /**
     * Patches only the videoHash (and optionally videoSize) on an existing cache
     * entry without touching any other fields or resetting cachedAtMs.
     * Does nothing when no entry exists for [contentKey].
     */
    internal fun updatedVideoHashPayload(raw: String, videoHash: String?, videoSize: Long?): String? {
        val existing = runCatching {
            json.decodeFromString(CachedStreamLink.serializer(), raw)
        }.getOrNull() ?: return null
        val updated = existing.copy(
            videoHash = videoHash ?: existing.videoHash,
            videoSize = videoSize ?: existing.videoSize,
        )
        return json.encodeToString(CachedStreamLink.serializer(), updated)
    }

    /** Capture only the entry that represents the exact hashable playback source. */
    internal fun captureVideoHashTarget(
        contentKey: String,
        profileId: Int,
        source: StreamHashSource,
    ): StreamLinkVideoHashTarget? = synchronized(entryLock) {
        val storageKey = hashedKey(contentKey)
        val raw = StreamLinkCacheStorage.loadEntryForProfile(storageKey, profileId) ?: return@synchronized null
        val entry = decodePayloadOnce(
            raw = raw,
            parse = { payload -> json.parseToJsonElement(payload) as? JsonObject },
            hasLegacyClearKeys = { element -> element.containsKey("clearKeys") },
            decode = { element -> json.decodeFromJsonElement(CachedStreamLink.serializer(), element) },
        ) ?: return@synchronized null
        if (!source.matches(entry)) return@synchronized null
        StreamLinkVideoHashTarget(storageKey, profileId, raw)
    }

    /** Patch only the byte-identical captured payload; an equivalent same-source rewrite is harmless. */
    internal fun updateVideoHash(
        target: StreamLinkVideoHashTarget,
        videoHash: String?,
        videoSize: Long?,
    ) = synchronized(entryLock) {
        val raw = StreamLinkCacheStorage.loadEntryForProfile(target.storageKey, target.profileId)
        if (raw != target.raw) return@synchronized
        val payload = updatedVideoHashPayload(target.raw, videoHash, videoSize) ?: return@synchronized
        StreamLinkCacheStorage.saveEntryForProfile(target.storageKey, payload, target.profileId)
    }

    private fun hashedKey(contentKey: String): String {
        val hash = contentKey.fold(0L) { acc, c -> acc * 31 + c.code }.toULong()
        return "stream_link_$hash"
    }
}


/**
 * Small access-ordered cache for memory-only playback credentials.
 *
 * A full cache evicts just its least-recently-used entry instead of flushing every
 * profile entry, so opening one more stream does not invalidate all retained keys.
 * The caller owns synchronization around this helper.
 */
internal class BoundedAccessOrderedCache<K : Any, V : Any>(
    private val maxEntries: Int,
) {
    private val entries = linkedMapOf<K, V>()

    init {
        require(maxEntries > 0) { "Cache capacity must be positive" }
    }

    fun get(key: K): V? {
        val value = entries.remove(key) ?: return null
        entries[key] = value
        return value
    }

    fun put(key: K, value: V) {
        entries.remove(key)
        entries[key] = value
        if (entries.size > maxEntries) {
            entries.remove(entries.keys.first())
        }
    }

    fun remove(key: K) {
        entries.remove(key)
    }

    fun clear() {
        entries.clear()
    }
}
