@file:OptIn(UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SharedMemory
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import com.nuvio.app.core.logging.InAppLogger
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.TreeSet
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val MB = 1024L * 1024L
private const val READ_AHEAD_BLOCK_BYTES = 16 shl 20

internal fun readAheadBlockSizeBytes(capacityBytes: Long, queuedBytes: Long): Int {
    require(capacityBytes > 0L) { "Read-ahead capacity must be positive" }
    require(queuedBytes in 0 until capacityBytes) { "Queued bytes must leave room for another block" }
    return minOf(READ_AHEAD_BLOCK_BYTES.toLong(), capacityBytes - queuedBytes).toInt()
}

internal fun readAheadBlockAllocationSizeBytes(
    capacityBytes: Long,
    queuedBytes: Long,
    bytesAlreadyRead: Int,
    memoryConstrained: Boolean = false,
): Int {
    require(queuedBytes >= 0L) { "Queued read-ahead bytes cannot be negative" }
    require(bytesAlreadyRead in 1..READ_AHEAD_BLOCK_BYTES) {
        "Already-read bytes must fit within one read-ahead block"
    }
    require(queuedBytes <= Long.MAX_VALUE - bytesAlreadyRead) { "Read-ahead byte count overflow" }

    // If the budget shrinks while upstream.read is blocked, retain only the bytes already read
    // into the scratch buffer. Do not reserve a full 16 MiB block beyond the new ceiling.
    val requiredCapacity = queuedBytes + bytesAlreadyRead.toLong()
    val blockSize = readAheadBlockSizeBytes(maxOf(capacityBytes, requiredCapacity), queuedBytes)
    return if (memoryConstrained) minOf(blockSize, bytesAlreadyRead) else blockSize
}

internal fun shouldReleaseReadAheadBlock(
    consumedBytes: Int,
    writtenBytes: Int,
    capacityBytes: Int,
    readerFinished: Boolean,
): Boolean {
    require(capacityBytes > 0)
    require(writtenBytes in 0..capacityBytes)
    require(consumedBytes in 0..writtenBytes)
    return consumedBytes == writtenBytes &&
        (writtenBytes == capacityBytes || readerFinished)
}

internal fun shouldRecycleReadAheadBlock(
    consumedBytes: Int,
    capacityBytes: Int,
    readerFinished: Boolean,
    memoryConstrained: Boolean = false,
): Boolean {
    require(capacityBytes > 0)
    require(consumedBytes in 0..capacityBytes)
    return consumedBytes == capacityBytes && !readerFinished && !memoryConstrained
}

internal fun closePlaybackDataSource(
    closeUpstream: () -> Unit,
    awaitReader: () -> Unit,
) {
    var closeFailure: Throwable? = null
    try {
        closeUpstream()
    } catch (error: Throwable) {
        closeFailure = error
    }

    try {
        awaitReader()
    } catch (error: Throwable) {
        closeFailure?.takeIf { it !== error }?.let(error::addSuppressed)
        throw error
    }

    closeFailure?.let { throw it }
}

internal fun isProgressivePlaybackSource(
    url: String,
    responseHeaders: Map<String, String>,
    streamType: String?,
): Boolean = Util.inferContentTypeForUriAndMimeType(
    Uri.parse(url),
    playbackMediaItemFromUrl(url, responseHeaders, streamType).localConfiguration?.mimeType,
) == C.CONTENT_TYPE_OTHER

/**
 * Select only independently classified progressive sources for VOD buffering.
 *
 * A separate audio URL has its own MIME hints in its URL. The video's response headers and
 * stream type must never be reused to classify that second resource.
 */
internal fun playbackBufferedUrls(
    videoUrl: String,
    audioUrl: String?,
    videoResponseHeaders: Map<String, String>,
    videoStreamType: String?,
): Set<String> = buildSet {
    if (isProgressivePlaybackSource(videoUrl, videoResponseHeaders, videoStreamType)) {
        add(videoUrl)
    }
    audioUrl
        ?.takeIf { it.isNotBlank() }
        // Without separate audio response headers, require a recognizable URL MIME hint.
        // Unknown/opaque URLs may be adaptive manifests, so fail closed instead of caching them.
        ?.takeIf { playbackMediaItemFromUrl(it).localConfiguration?.mimeType != null }
        ?.takeIf { isProgressivePlaybackSource(it, emptyMap(), null) }
        ?.let(::add)
}

internal fun PlayerSettingsUiState.buildPlaybackLoadControl(localFileSource: Boolean = false): DefaultLoadControl {
    val heapLimitBytes = PlaybackMemoryInfo.javaHeapBufferLimitMb() * MB
    val builder = DefaultLoadControl.Builder()
    when {
        // Downloaded/local media is read from device storage, so keep its time buffer
        // small and let the byte cap win over time thresholds.
        localFileSource && !customPlaybackBuffersEnabled -> builder
            .setBackBuffer(0, false)
            .setBufferDurationsMsForLocalPlayback(
                LOCAL_FILE_MIN_BUFFER_MS,
                LOCAL_FILE_MAX_BUFFER_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_FOR_LOCAL_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS,
            )
            .setTargetBufferBytes(minOf(LOCAL_FILE_TARGET_BUFFER_MB * MB, heapLimitBytes).toInt())
            .setPrioritizeTimeOverSizeThresholdsForLocalPlayback(false)
        customPlaybackBuffersEnabled -> {
            val startMs = playbackStartBufferSeconds * 1000
            val rebufferMs = playbackRebufferSeconds * 1000
            val minMs = maxOf(playbackMinBufferSeconds * 1000, startMs, rebufferMs)
            val maxMs = maxOf(playbackMaxBufferSeconds * 1000, minMs)
            builder
                .setBackBuffer(playbackBackBufferSeconds * 1000, true)
                .setBufferDurationsMsForStreaming(minMs, maxMs, startMs, rebufferMs)
                .setBufferDurationsMsForLocalPlayback(minMs, maxMs, startMs, rebufferMs)
                .setPrioritizeTimeOverSizeThresholdsForStreaming(false)
                .setPrioritizeTimeOverSizeThresholdsForLocalPlayback(false)
                .setTargetBufferBytes(minOf(playbackTargetBufferMb * MB, heapLimitBytes).toInt())
        }
        exoNativeMemoryEnabled -> builder
            .setBackBuffer(10_000, true)
            .setBufferDurationsMsForStreaming(
                120_000,
                600_000,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .setBufferDurationsMsForLocalPlayback(
                120_000,
                600_000,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_FOR_LOCAL_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS,
            )
            .setPrioritizeTimeOverSizeThresholdsForStreaming(false)
            .setPrioritizeTimeOverSizeThresholdsForLocalPlayback(false)
            .setTargetBufferBytes(heapLimitBytes.toInt())
        else -> builder
            .setBackBuffer(10_000, true)
            .setBufferDurationsMsForStreaming(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
    }
    return builder.build()
}

private fun PlayerSettingsUiState.nativeReadAheadBytes(): Long = when {
    !exoNativeMemoryEnabled -> 0L
    customPlaybackBuffersEnabled ->
        playbackTargetBufferMb.coerceAtMost(PlaybackMemoryInfo.safeBufferLimitMb()) * MB
    else -> PlaybackMemoryInfo.safeBufferLimitMb() / 2 * MB
}

internal fun DataSource.Factory.withPlaybackBuffering(
    context: Context,
    settings: PlayerSettingsUiState,
    bufferedUrls: Set<String>,
    diskCacheOwner: PlayerDiskCacheOwner? = null,
    sourceRequestHeaders: Map<String, String> = emptyMap(),
    sourceResponseHeaders: Map<String, String> = emptyMap(),
): DataSource.Factory {
    if (bufferedUrls.isEmpty() ||
        ((!settings.vodDiskCacheEnabled || diskCacheOwner == null) && !settings.exoNativeMemoryEnabled)
    ) return this
    val plainFactory = this
    val cacheDirectory = context.cacheDir
    var bufferedFactory: DataSource.Factory = plainFactory
    if (settings.vodDiskCacheEnabled && diskCacheOwner != null) {
        val ownerComponents = listOf(
            diskCacheOwner.backendUrl, diskCacheOwner.accountId, diskCacheOwner.profileId.toString(),
        ) + playbackCacheProfileComponent(diskCacheOwner.profileRecordId, diskCacheOwner.selectionRevision)
        val requestHeaders = sourceRequestHeaders.toMap()
        val responseHeaders = sourceResponseHeaders.toMap()
        val diskFactory = DataSource.Factory {
            val handle = PlaybackDiskCache.get(context, settings, diskCacheOwner)
            if (handle == null) {
                plainFactory.createDataSource()
            } else {
                CacheDataSource.Factory()
                    .setCache(handle.cache)
                    .setCacheWriteDataSinkFactory(DataSink.Factory { handle.cache.createDataSink() })
                    .setCacheKeyFactory(CacheKeyFactory { spec ->
                        playbackCacheResourceKey(
                            namespace = handle.namespace,
                            ownerComponents = ownerComponents,
                            url = spec.uri.toString(),
                            explicitKey = spec.key,
                            httpMethod = spec.httpMethod,
                            httpBody = spec.httpBody,
                            sourceRequestHeaders = requestHeaders,
                            sourceResponseHeaders = responseHeaders,
                            dataSpecHeaders = spec.httpRequestHeaders,
                        )
                    })
                    .setUpstreamDataSourceFactory(plainFactory)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                    .createDataSource()
            }
        }
        bufferedFactory = DataSource.Factory {
            SelectiveBufferedDataSource(
                plainFactory = plainFactory,
                bufferedFactory = diskFactory,
                bufferedUrls = bufferedUrls,
                canBuffer = { spec ->
                    // A reused DataSource is opened again for seeks; recheck ownership every
                    // time, and don't persist requests with an explicit transport range/body.
                    diskCacheOwner.isCurrent() &&
                        spec.httpMethod == DataSpec.HTTP_METHOD_GET && spec.httpBody == null &&
                        spec.httpRequestHeaders.keys.none { it.trim().equals("Range", ignoreCase = true) } &&
                        canPersistPlaybackDiskRequest(
                            spec.uri.toString(), requestHeaders, responseHeaders, spec.httpRequestHeaders,
                        )
                },
            )
        }
    }
    val readAheadBytes = settings.nativeReadAheadBytes()
    if (readAheadBytes > 0L) {
        val upstreamFactory = bufferedFactory
        val sharedBudget = NativeReadAheadMemoryBudget(readAheadBytes)
        bufferedFactory = DataSource.Factory {
            NativeReadAheadDataSource(
                upstream = upstreamFactory.createDataSource(),
                memoryBudget = sharedBudget,
                directory = cacheDirectory,
            )
        }
    }
    val finalBufferedFactory = bufferedFactory
    return DataSource.Factory {
        SelectiveBufferedDataSource(
            plainFactory = plainFactory,
            bufferedFactory = finalBufferedFactory,
            bufferedUrls = bufferedUrls,
        )
    }
}

internal data class PlaybackDiskCacheHandle(val cache: RevocablePlaybackDiskCache, val namespace: String)

internal object PlaybackDiskCache {
    private const val GENERATION_PREFERENCES = "nuvio_vod_disk_cache_generation"
    private const val GENERATION_KEY = "namespace"
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var cache: SimpleCache? = null
    private var evictor: AdjustableLruCacheEvictor? = null
    private var namespace: String? = null
    private var writeFence: PlaybackCacheWriteFence? = null
    private var namespacePersisted = true
    private var settingsObserverStarted = false

    /** Owner checks never run while holding the cache monitor (auth → profile lock order). */
    fun get(
        context: Context,
        settings: PlayerSettingsUiState,
        owner: PlayerDiskCacheOwner,
    ): PlaybackDiskCacheHandle? {
        if (!owner.isCurrent()) return null
        val handle = try {
            acquire(context, settings)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            InAppLogger.warn("Player/DiskCache", "Playback disk cache unavailable; using upstream")
            null
        } ?: return null
        return handle.takeIf { owner.isCurrent() }
    }

    @Synchronized
    private fun acquire(context: Context, settings: PlayerSettingsUiState): PlaybackDiskCacheHandle? {
        val preferences = context.getSharedPreferences(GENERATION_PREFERENCES, Context.MODE_PRIVATE)
        val directory = File(context.cacheDir, "vod_playback_cache")
        val activeCache = cache
        if (activeCache != null) {
            val activeNamespace = checkNotNull(namespace)
            if (!namespacePersisted) {
                namespacePersisted = preferences.edit().putString(GENERATION_KEY, activeNamespace).commit()
                if (!namespacePersisted) return null
            }
            // The live repository is the authority for settings, not an old composition snapshot.
            observeSettings(directory, activeCache, checkNotNull(evictor))
            return PlaybackDiskCacheHandle(
                RevocablePlaybackDiskCache(activeCache, activeNamespace, checkNotNull(writeFence)),
                activeNamespace,
            )
        }

        val database = StandaloneDatabaseProvider(context.applicationContext)
        var adopted = false
        try {
            val saved = preferences.getString(GENERATION_KEY, null)?.takeIf {
                runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false)
            }
            // Old URL-keyed files cannot be safely adopted by any profile. This is only
            // performed on an opted-in cache's first use, before opening a SimpleCache.
            if (saved == null && directory.exists()) {
                SimpleCache.delete(directory, database)
                if (directory.exists()) return null
            }
            val activeNamespace = saved ?: UUID.randomUUID().toString()
            if (saved == null && !preferences.edit().putString(GENERATION_KEY, activeNamespace).commit()) return null

            var activeEvictor = AdjustableLruCacheEvictor(maxBytes(directory.apply { mkdirs() }, settings))
            var createdCache = SimpleCache(directory, activeEvictor, database)
            // Recover from interruption between namespace rotation and old-directory cleanup.
            // On this first initialization no DataSource owns the cache yet, so legacy raw
            // keys/metadata can be discarded using Media3's supported delete operation.
            try {
                if (createdCache.keys.any { !isOwnedPlaybackCacheKey(it) }) {
                    createdCache.release()
                    SimpleCache.delete(directory, database)
                    if (directory.exists()) return null
                    activeEvictor = AdjustableLruCacheEvictor(maxBytes(directory.apply { mkdirs() }, settings))
                    createdCache = SimpleCache(directory, activeEvictor, database)
                }
                createdCache.keys.filterNot { it.startsWith(playbackCacheNamespacePrefix(activeNamespace)) }
                    .forEach(createdCache::removeResource)
            } catch (error: Exception) {
                try {
                    createdCache.release()
                } catch (cleanup: Exception) {
                    if (cleanup !== error) error.addSuppressed(cleanup)
                }
                throw error
            }
            val fence = PlaybackCacheWriteFence(activeNamespace)
            cache = createdCache
            evictor = activeEvictor
            namespace = activeNamespace
            writeFence = fence
            namespacePersisted = true
            adopted = true
            observeSettings(directory, createdCache, activeEvictor)
            return PlaybackDiskCacheHandle(
                RevocablePlaybackDiskCache(createdCache, activeNamespace, fence), activeNamespace,
            )
        } finally {
            if (!adopted) database.close()
        }
    }

    /** Account cleanup rotates the persisted namespace before removing old spans. */
    @Synchronized
    fun clearForAccountWipe(context: Context) {
        val preferences = context.getSharedPreferences(GENERATION_PREFERENCES, Context.MODE_PRIVATE)
        val directory = File(context.cacheDir, "vod_playback_cache")
        val active = cache
        if (active == null && !directory.exists() && !preferences.contains(GENERATION_KEY)) return
        val next = UUID.randomUUID().toString()
        var persistenceError: Exception? = null
        val persisted = try {
            preferences.edit().putString(GENERATION_KEY, next).commit()
        } catch (error: Exception) {
            persistenceError = error
            false
        }
        // Even a failed preference write must revoke this process's old writers and
        // attempt physical cleanup. The caller still receives incomplete cleanup.
        try {
            if (active == null) {
                val database = StandaloneDatabaseProvider(context.applicationContext)
                try {
                    SimpleCache.delete(directory, database)
                    check(!directory.exists()) { "Playback disk cache could not be cleared" }
                } finally {
                    database.close()
                }
            } else {
                namespace = next
                namespacePersisted = persisted
                checkNotNull(writeFence).rotate(next) {
                    clearPlaybackCacheSpans(active)
                }
            }
        } catch (error: Exception) {
            persistenceError?.takeIf { it !== error }?.let(error::addSuppressed)
            throw error
        }
        if (!persisted) throw IllegalStateException("Playback disk cache namespace could not be cleared", persistenceError)
    }

    private fun observeSettings(
        directory: File,
        cache: SimpleCache,
        evictor: AdjustableLruCacheEvictor,
    ) {
        if (settingsObserverStarted) return
        settingsObserverStarted = true
        settingsScope.launch {
            PlayerSettingsRepository.uiState
                .map { it.vodDiskCacheAutoSize to it.vodDiskCacheSizeMb }
                .distinctUntilChanged()
                .collect { (autoSize, sizeMb) ->
                    evictor.setMaxBytes(cache, maxBytes(directory, autoSize, sizeMb))
                }
        }
    }

    private fun maxBytes(directory: File, settings: PlayerSettingsUiState): Long =
        maxBytes(directory, settings.vodDiskCacheAutoSize, settings.vodDiskCacheSizeMb)

    private fun maxBytes(directory: File, autoSize: Boolean, sizeMb: Int): Long =
        calculateVodDiskCacheMaxBytes(directory.usableSpace, autoSize, sizeMb)
}

internal fun calculateVodDiskCacheMaxBytes(
    usableSpaceBytes: Long,
    autoSize: Boolean,
    configuredSizeMb: Int,
): Long = if (autoSize) {
    // Auto sizing promises a fraction of free space. Do not retain the old 256 MiB floor
    // when the device has less than 1.25 GiB free, or the cache limit can exceed available disk.
    (usableSpaceBytes.coerceAtLeast(0L) / 5L).coerceIn(1L, 10_240L * MB)
} else {
    configuredSizeMb.coerceAtLeast(1).toLong() * MB
}

/**
 * LRU eviction with a process-lifetime adjustable byte limit.
 *
 * Cache callbacks run while SimpleCache holds its monitor. Never hold [lock] while calling
 * Cache.removeSpan: settings updates can run on another thread and must not invert the
 * SimpleCache -> evictor callback lock order.
 */
internal class AdjustableLruCacheEvictor(initialMaxBytes: Long) : CacheEvictor {
    private val lock = Any()
    private val leastRecentlyUsed = TreeSet<CacheSpan> { left, right ->
        val timestampOrder = left.lastTouchTimestamp.compareTo(right.lastTouchTimestamp)
        if (timestampOrder != 0) timestampOrder else left.compareTo(right)
    }

    @Volatile
    private var maxBytes = initialMaxBytes

    private var currentSize = 0L

    init {
        require(initialMaxBytes > 0L)
    }

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evictCache(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        synchronized(lock) {
            if (leastRecentlyUsed.add(span)) currentSize += span.length
        }
        evictCache(cache, 0L)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        synchronized(lock) {
            if (leastRecentlyUsed.remove(span)) currentSize -= span.length
        }
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        synchronized(lock) {
            leastRecentlyUsed.remove(oldSpan)
            leastRecentlyUsed.add(newSpan)
        }
        evictCache(cache, 0L)
    }

    fun setMaxBytes(cache: Cache, newMaxBytes: Long) {
        require(newMaxBytes > 0L)
        maxBytes = newMaxBytes
        evictCache(cache, 0L)
    }

    private fun evictCache(cache: Cache, requiredSpace: Long) {
        while (true) {
            val oldestSpan = synchronized(lock) {
                if (currentSize + requiredSpace > maxBytes) {
                    leastRecentlyUsed.firstOrNull()
                } else {
                    null
                }
            } ?: return

            // removeSpan synchronously reports onSpanRemoved, which updates currentSize.
            // The cache call is deliberately outside the evictor lock to avoid lock inversion.
            cache.removeSpan(oldestSpan)
        }
    }
}

internal class SelectiveBufferedDataSource(
    private val plainFactory: DataSource.Factory,
    private val bufferedFactory: DataSource.Factory,
    private val bufferedUrls: Set<String>,
    private val canBuffer: (DataSpec) -> Boolean = { true },
) : DataSource {
    private val transferListeners = ArrayList<TransferListener>()
    private var plain: DataSource? = null
    private var buffered: DataSource? = null
    private var active: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners += transferListener
        plain?.addTransferListener(transferListener)
        buffered?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val useBufferedSource = dataSpec.uri.toString() in bufferedUrls && canBuffer(dataSpec)
        val selected = if (useBufferedSource) {
            buffered ?: bufferedFactory.createDataSource().also { created ->
                transferListeners.forEach(created::addTransferListener)
                buffered = created
            }
        } else {
            plain ?: plainFactory.createDataSource().also { created ->
                transferListeners.forEach(created::addTransferListener)
                plain = created
            }
        }
        active = selected
        return selected.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        checkNotNull(active) { "DataSource.open must be called before read" }.read(buffer, offset, length)

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()

    override fun close() {
        val closing = active ?: return
        try {
            closing.close()
        } catch (error: Throwable) {
            // A delegate that failed to close is not safe to reuse on the next open.
            if (closing === plain) plain = null
            if (closing === buffered) buffered = null
            throw error
        } finally {
            active = null
        }
    }
}

internal class NativeBlock(val buffer: ByteBuffer, private val onFree: () -> Unit) {
    var lease: AutoCloseable? = null

    fun free() {
        try {
            onFree()
        } finally {
            lease?.close()
        }
    }
}

internal fun <T> createWithCleanupOnFailure(
    cleanup: () -> Unit,
    create: () -> T,
): T = try {
    create()
} catch (error: Throwable) {
    try {
        cleanup()
    } catch (cleanupError: Throwable) {
        if (cleanupError !== error) error.addSuppressed(cleanupError)
    }
    throw error
}

internal fun closeMappedSharedMemory(
    unmap: () -> Unit,
    close: () -> Unit,
) {
    var unmapFailure: Throwable? = null
    try {
        unmap()
    } catch (error: Throwable) {
        unmapFailure = error
    }

    try {
        close()
    } catch (error: Throwable) {
        unmapFailure?.takeIf { it !== error }?.let(error::addSuppressed)
        throw error
    }

    unmapFailure?.let { throw it }
}

private fun allocateNativeBlock(directory: File, sizeBytes: Int): NativeBlock {
    require(sizeBytes in 1..READ_AHEAD_BLOCK_BYTES)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        val memory = SharedMemory.create("nuvio_read_ahead", sizeBytes)
        var mapped: ByteBuffer? = null
        return createWithCleanupOnFailure(
            cleanup = {
                closeMappedSharedMemory(
                    unmap = { mapped?.let { SharedMemory.unmap(it) } },
                    close = memory::close,
                )
            },
            create = {
                val region = memory.mapReadWrite()
                mapped = region
                NativeBlock(region) {
                    closeMappedSharedMemory(
                        unmap = { SharedMemory.unmap(region) },
                        close = memory::close,
                    )
                }
            },
        )
    }
    val file = File.createTempFile("read_ahead", ".bin", directory)
    val randomAccessFile = try {
        RandomAccessFile(file, "rw")
    } catch (error: Throwable) {
        file.delete()
        throw error
    }
    return createWithCleanupOnFailure(
        cleanup = {
            try { randomAccessFile.close() } finally { file.delete() }
        },
        create = {
            val mapped = randomAccessFile.channel.map(FileChannel.MapMode.READ_WRITE, 0, sizeBytes.toLong())
            file.delete()
            NativeBlock(mapped) {
                try { randomAccessFile.close() } finally { file.delete() }
            }
        },
    )
}

internal fun <T> releaseResourcesSafely(resources: Iterable<T>, release: (T) -> Unit): Int {
    var failures = 0
    resources.forEach { resource ->
        try {
            release(resource)
        } catch (_: Throwable) {
            failures++
        }
    }
    return failures
}

private fun releaseNativeBlocks(blocks: Iterable<NativeBlock>, reason: String) {
    val failures = releaseResourcesSafely(blocks) { it.free() }
    if (failures > 0) {
        InAppLogger.warn(
            "Player/ReadAhead",
            "Failed to release $failures native read-ahead block(s) during $reason",
        )
    }
}

internal class NativeReadAheadDataSource(
    private val upstream: DataSource,
    private val memoryBudget: NativeReadAheadMemoryBudget,
    private val directory: File,
    private val allocate: (File, Int) -> NativeBlock = ::allocateNativeBlock,
) : DataSource {
    private class Chunk(val block: NativeBlock) {
        var written = 0
        var consumed = 0
    }

    private class Session(val window: NativeReadAheadMemoryBudget.Window) {
        val lock = Object()
        val chunks = ArrayDeque<Chunk>()
        val freeBlocks = ArrayDeque<NativeBlock>()
        var queuedBytes = 0L
        var ended = false
        var failure: IOException? = null
        // While upstream owns only scratch bytes, close can safely detach all mappings.
        // The producer must check closed under this same lock before touching its tail.
        var readingUpstream = false
        var readerDone = false
        var released = false
        var allocationFailed = false

        @Volatile
        var closed = false

        fun detachIfIdle(): List<NativeBlock> {
            if (!closed || released || (!readerDone && !readingUpstream)) return emptyList()
            window.close()
            released = true
            val detached = buildList {
                chunks.forEach { add(it.block) }
                freeBlocks.forEach(::add)
            }
            chunks.clear()
            freeBlocks.clear()
            queuedBytes = 0L
            return detached
        }
    }

    private var session: Session? = null
    private var reader: Thread? = null
    private var openedUri: Uri? = null
    private var openedHeaders: Map<String, List<String>> = emptyMap()

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        session?.let { previous ->
            val blocksToFree = synchronized(previous.lock) {
                previous.closed = true
                previous.lock.notifyAll()
                previous.detachIfIdle()
            }
            releaseNativeBlocks(blocksToFree, "previous session")
        }
        reader?.let { previousReader ->
            if (previousReader.isAlive) previousReader.join(READER_SHUTDOWN_TIMEOUT_MS)
            if (previousReader.isAlive) {
                throw IOException("Previous read-ahead reader is still shutting down")
            }
        }
        reader = null
        session = null
        openedUri = null
        openedHeaders = emptyMap()
        val length = try {
            upstream.open(dataSpec)
        } catch (error: IOException) {
            // Media3's DataSource contract exposes the attempted open's URI and headers until
            // close(), including when open() fails (for example, an HTTP 404 response).
            openedUri = upstream.uri
            openedHeaders = upstream.responseHeaders
            throw error
        }
        openedUri = upstream.uri
        openedHeaders = upstream.responseHeaders
        val current = Session(memoryBudget.openWindow())
        session = current
        try {
            reader = Thread({ fill(current) }, "nuvio-native-read-ahead").apply {
                isDaemon = true
                start()
            }
        } catch (error: Throwable) {
            current.window.close()
            session = null
            throw error
        }
        return length
    }

    private fun awaitReadAheadCapacity(current: Session, maxReadBytes: Int): Int {
        while (true) {
            val snapshot = memoryBudget.snapshot()
            applyMemoryPressure(current, snapshot.isLowMemory)

            val readLimit = synchronized(current.lock) {
                when {
                    current.closed -> 0
                    current.queuedBytes >= snapshot.capacityBytes -> {
                        // Consumer reads notify this monitor. The timeout rechecks only the volatile
                        // process pressure state; it never polls Android services.
                        current.lock.wait(MEMORY_PRESSURE_RECHECK_WAIT_MS)
                        -1
                    }
                    else -> minOf(
                        maxReadBytes.toLong(),
                        snapshot.capacityBytes - current.queuedBytes,
                    ).toInt()
                }
            }
            if (readLimit >= 0) return readLimit
        }
    }

    private fun applyMemoryPressure(current: Session, memoryConstrained: Boolean) {
        val idle = synchronized(current.lock) {
            if (current.freeBlocks.isEmpty() || (!memoryConstrained && current.window.canRecycle())) return
            current.freeBlocks.toList().also { current.freeBlocks.clear() }
        }
        releaseNativeBlocks(idle, "read-ahead capacity change")
    }

    private fun obtainBlock(current: Session, pending: Int): NativeBlock? {
        while (!current.closed && !current.allocationFailed) {
            applyMemoryPressure(current, memoryBudget.isMemoryConstrained)
            val head = synchronized(current.lock) {
                current.freeBlocks.removeLastOrNull()?.let { return it }
                current.chunks.firstOrNull()
            }
            val available = current.window.availableBytes()
            if (available > 0) {
                val size = minOf(
                    available,
                    readAheadBlockAllocationSizeBytes(
                        capacityBytes = available,
                        queuedBytes = 0,
                        bytesAlreadyRead = pending,
                        memoryConstrained = memoryBudget.isMemoryConstrained,
                    ).toLong(),
                ).toInt()
                val lease = current.window.reserve(size)
                if (lease != null) {
                    try {
                        return allocate(directory, size).also { it.lease = lease }
                    } catch (error: Throwable) {
                        lease.close()
                        if (error !is Exception && error !is OutOfMemoryError) throw error
                        // Avoid retrying a failed mapping for every subsequent scratch read.
                        current.allocationFailed = true
                        return null
                    }
                }
            }
            // Only wait for our own consumer. A stalled sibling must never prevent this
            // stream from delivering its first byte. Recheck the head to avoid lost wakeups.
            if (head == null) return null
            synchronized(current.lock) {
                while (!current.closed && current.chunks.firstOrNull() === head && current.freeBlocks.isEmpty()) {
                    current.lock.wait(MEMORY_PRESSURE_RECHECK_WAIT_MS)
                    if (current.window.availableBytes() > 0) break
                }
            }
        }
        return null
    }

    // Lend the existing scratch array until consumed. Never read upstream again while
    // the consumer can still see it, including when a mapping fails mid-read.
    private fun deliverScratch(current: Session, scratch: ByteArray, offset: Int, count: Int) {
        val view = ByteBuffer.wrap(scratch, offset, count).slice()
        val chunk = Chunk(NativeBlock(view) {}).apply { written = count }
        synchronized(current.lock) {
            if (current.closed) return
            current.chunks.addLast(chunk)
            current.queuedBytes += count
            current.lock.notifyAll()
            while (!current.closed && chunk.consumed < count) {
                current.lock.wait(MEMORY_PRESSURE_RECHECK_WAIT_MS)
            }
        }
    }

    private fun fill(current: Session) {
        var tail: Chunk? = null
        try {
            val scratch = ByteArray(32 * 1024)
            while (!current.closed) {
                val readLimit = awaitReadAheadCapacity(current, scratch.size)
                if (current.closed) break
                if (readLimit == 0) break
                synchronized(current.lock) {
                    if (current.closed) return
                    current.readingUpstream = true
                }
                val read = upstream.read(scratch, 0, readLimit)
                synchronized(current.lock) {
                    current.readingUpstream = false
                    // A close during read may have freed even a partially written tail.
                    if (current.closed) return
                }
                if (read == C.RESULT_END_OF_INPUT) {
                    synchronized(current.lock) {
                        current.ended = true
                        current.lock.notifyAll()
                    }
                    break
                }
                // A positive-length DataReader read must make progress or return
                // EOF. Do not spin on an invalid count or publish unwritten scratch bytes.
                if (read !in 1..readLimit) {
                    throw IOException("Invalid read-ahead upstream byte count")
                }
                var offset = 0
                while (offset < read) {
                    var chunk = tail
                    if (chunk == null || chunk.written == chunk.block.buffer.capacity()) {
                        val block = obtainBlock(current, read - offset)
                        if (block == null) {
                            deliverScratch(current, scratch, offset, read - offset)
                            tail = null
                            break
                        }
                        var enqueued = false
                        try {
                            val newChunk = Chunk(block)
                            synchronized(current.lock) {
                                if (current.closed) return
                                current.chunks.addLast(newChunk)
                                enqueued = true
                            }
                            chunk = newChunk
                            tail = newChunk
                        } finally {
                            if (!enqueued) block.free()
                        }
                    }
                    val target = checkNotNull(chunk)
                    val count = minOf(read - offset, target.block.buffer.capacity() - target.written)
                    target.block.buffer.duplicate().apply { position(target.written) }.put(scratch, offset, count)
                    synchronized(current.lock) {
                        target.written += count
                        current.queuedBytes += count
                        current.lock.notifyAll()
                    }
                    offset += count
                }
            }
        } catch (_: InterruptedException) {
        } catch (error: Throwable) {
            synchronized(current.lock) {
                if (!current.closed) current.failure = error as? IOException ?: IOException(error)
                current.lock.notifyAll()
            }
        } finally {
            val blocksToFree = synchronized(current.lock) {
                current.window.close()
                current.readingUpstream = false
                current.readerDone = true
                // Once the producer has stopped, recycled blocks can no longer be reused,
                // even when the consumer keeps the session open to drain queued chunks.
                buildList {
                    while (current.freeBlocks.isNotEmpty()) {
                        add(current.freeBlocks.removeFirst())
                    }
                    addAll(current.detachIfIdle())
                }.also { current.lock.notifyAll() }
            }
            releaseNativeBlocks(blocksToFree, "reader shutdown")
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val current = session ?: return C.RESULT_END_OF_INPUT
        // This is a Media3 data-source loading path. The pressure flag is a volatile read only;
        // it does not call ActivityManager or block on an IPC query.
        applyMemoryPressure(current, memoryBudget.isMemoryConstrained)
        var blockToRelease: NativeBlock? = null
        val result = synchronized(current.lock) {
            var result = Int.MIN_VALUE
            while (result == Int.MIN_VALUE) {
                if (current.closed) throw IOException("Read-ahead source is closed")
                val head = current.chunks.firstOrNull()
                if (head != null && head.consumed < head.written) {
                    val count = minOf(length, head.written - head.consumed)
                    head.block.buffer.duplicate().apply { position(head.consumed) }.get(buffer, offset, count)
                    head.consumed += count
                    current.queuedBytes -= count
                    if (shouldReleaseReadAheadBlock(
                            consumedBytes = head.consumed,
                            writtenBytes = head.written,
                            capacityBytes = head.block.buffer.capacity(),
                            readerFinished = current.ended || current.readerDone,
                        )
                    ) {
                        current.chunks.removeFirst()
                        if (head.block.lease != null && current.freeBlocks.isEmpty() &&
                            current.window.canRecycle() && shouldRecycleReadAheadBlock(
                                consumedBytes = head.consumed,
                                capacityBytes = head.block.buffer.capacity(),
                                readerFinished = current.ended || current.readerDone,
                                memoryConstrained = memoryBudget.isMemoryConstrained,
                            )
                        ) {
                            current.freeBlocks.addLast(head.block)
                        } else {
                            // Release native mappings after leaving the queue lock.
                            blockToRelease = head.block
                        }
                    }
                    current.lock.notifyAll()
                    result = count
                    continue
                }
                current.failure?.let { throw it }
                if (current.ended || current.readerDone) {
                    result = C.RESULT_END_OF_INPUT
                    continue
                }
                try {
                    current.lock.wait()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
            }
            result
        }

        blockToRelease?.let { block ->
            if (runCatching { block.free() }.isFailure) {
                InAppLogger.warn(
                    "Player/ReadAhead",
                    "Failed to release a consumed native read-ahead block",
                )
            }
        }
        return result
    }

    override fun getUri(): Uri? = openedUri

    override fun getResponseHeaders(): Map<String, List<String>> = openedHeaders

    override fun close() {
        session?.let { current ->
            val blocksToFree = synchronized(current.lock) {
                current.closed = true
                current.lock.notifyAll()
                current.detachIfIdle()
            }
            releaseNativeBlocks(blocksToFree, "session close")
        }
        try {
            closePlaybackDataSource(
                closeUpstream = { upstream.close() },
                awaitReader = {
                    reader?.let { if (it.isAlive) it.join(READER_CLOSE_WAIT_MS) }
                },
            )
        } finally {
            openedUri = null
            openedHeaders = emptyMap()
        }
    }

    private companion object {
        const val READER_SHUTDOWN_TIMEOUT_MS = 5_000L
        const val READER_CLOSE_WAIT_MS = 500L
        const val MEMORY_PRESSURE_RECHECK_WAIT_MS = 1_000L
    }
}

private const val LOCAL_FILE_MIN_BUFFER_MS = 5_000
private const val LOCAL_FILE_MAX_BUFFER_MS = 15_000
private const val LOCAL_FILE_TARGET_BUFFER_MB = 48
