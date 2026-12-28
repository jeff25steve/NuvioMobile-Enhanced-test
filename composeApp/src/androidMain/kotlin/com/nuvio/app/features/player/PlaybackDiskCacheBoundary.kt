@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.ContentMetadataMutations
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Media3 continues to own span acquisition, reads, length metadata and eviction.
 * Only account-wipe write admission and persisted redirect metadata are constrained.
 */
internal class RevocablePlaybackDiskCache(
    private val delegate: Cache,
    private val namespace: String,
    private val fence: PlaybackCacheWriteFence,
) : Cache by delegate {
    private val pending = ConcurrentHashMap<File, String>()

    override fun startFile(key: String, position: Long, length: Long): File =
        fence.runIfCurrent(namespace) {
            delegate.startFile(key, position, length).also {
                pending[it] = key
                fence.trackPending(it)
            }
        } ?: throw Cache.CacheException("Playback disk cache owner was cleared")

    override fun commitFile(file: File, length: Long) = fence.runForCleanup {
        val committed = fence.runIfCurrent(namespace) {
            delegate.commitFile(file, length)
            true
        }
        // The hole span remains owned by this writer until Media3 releases it.
        if (committed != true && file.exists() && !file.delete()) {
            throw Cache.CacheException("Could not discard a cleared playback cache file")
        }
        forgetPending(file)
    }

    override fun applyContentMetadataMutations(key: String, mutations: ContentMetadataMutations) {
        fence.runIfCurrent(namespace) {
            // CacheDataSource otherwise persists the full redirected URI, which may contain
            // credentials. A cache miss still opens the original DataSpec and follows redirects.
            delegate.applyContentMetadataMutations(key, ContentMetadataMutations.setRedirectedUri(mutations, null))
        }
    }

    /**
     * CacheDataSink can create a fragment after Cache.startFile returns. Fence the
     * sink's local open/write calls, not upstream network reads, so a wipe cannot
     * return while the old generation may still create a visible file.
     */
    fun createDataSink(): DataSink {
        // A sink's failed-close cleanup owns only its own pending fragments. The
        // physical cache and wipe fence are shared, not the per-sink pending map.
        val sinkCache = RevocablePlaybackDiskCache(delegate, namespace, fence)
        return sinkCache.fenceDataSink(CacheDataSink.Factory().setCache(sinkCache).createDataSink())
    }

    internal fun fenceDataSink(sink: DataSink): DataSink = object : DataSink {
        private var opened = false

        override fun open(dataSpec: DataSpec) {
            fence.runIfCurrent(namespace) {
                opened = true
                sink.open(dataSpec)
            }
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            if (opened) fence.runIfCurrent(namespace) { sink.write(buffer, offset, length) }
        }

        override fun close() {
            fence.runForCleanup {
                var failure: Throwable? = null
                try {
                    if (opened) sink.close()
                } catch (error: Throwable) {
                    failure = error
                    throw error
                } finally {
                    opened = false
                    try {
                        discardUncommittedFiles()
                    } catch (cleanup: Throwable) {
                        if (failure == null) throw cleanup
                        if (failure !== cleanup) failure.addSuppressed(cleanup)
                    }
                }
            }
        }
    }

    private fun forgetPending(file: File) {
        pending.remove(file)
        fence.forgetPending(file)
    }

    /** CacheDataSink may delete a failed fragment itself without calling commitFile. */
    private fun discardUncommittedFiles() {
        for ((file, key) in pending.entries.toList()) {
            val indexed = delegate.getCachedSpans(key).any { it.file == file }
            if (!indexed && file.exists() && !file.delete()) {
                throw Cache.CacheException("Could not discard an unfinished playback cache file")
            }
            forgetPending(file)
        }
    }
}

/** Clear committed files without releasing a cache that may still have an old open hole span. */
internal fun clearPlaybackCacheSpans(cache: Cache) {
    val keys = cache.keys.toList()
    val files = keys.flatMap { key -> cache.getCachedSpans(key).mapNotNull { it.file } }
    keys.forEach(cache::removeResource)
    check(files.none(File::exists)) { "Playback disk cache spans could not be cleared" }
}
