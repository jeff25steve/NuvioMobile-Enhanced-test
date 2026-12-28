@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackDiskCacheBoundaryTest {
    private val url = "https://synthetic.invalid/media"
    private val ownerA = listOf("backend", "account", "profile-a")
    private val ownerB = listOf("backend", "account", "profile-b")
    private val payloadA = byteArrayOf(1, 2, 3, 4)
    private val payloadB = byteArrayOf(5, 6, 7, 8)

    private fun keyFactory(namespace: String, owner: List<String>) = CacheKeyFactory { spec ->
        playbackCacheResourceKey(
            namespace, owner, spec.uri.toString(), spec.key, spec.httpMethod, spec.httpBody,
            emptyMap(), emptyMap(), spec.httpRequestHeaders,
        )
    }

    @Test
    fun actualMedia3CacheRetainsExactHitsWithoutSharingDifferentRepresentationsOrOwners() {
        withCache { physical, _ ->
            val fence = PlaybackCacheWriteFence("current")
            val cache = RevocablePlaybackDiskCache(physical, "current", fence)
            val a = DataSpec.Builder().setUri(url).setHttpRequestHeaders(mapOf("X-Synthetic" to "a")).build()
            val b = a.buildUpon().setHttpRequestHeaders(mapOf("X-Synthetic" to "b")).build()
            val aKey = keyFactory("current", ownerA)
            val bKey = keyFactory("current", ownerB)
            assertContentEquals(payloadA, read(cache, aKey, a, payloadA))
            assertContentEquals(payloadB, read(cache, aKey, b, payloadB))
            assertContentEquals(payloadB, read(cache, bKey, a, payloadB))
            // Exact source representation still hits, even if a different upstream is offered.
            assertContentEquals(payloadA, read(cache, aKey, a, payloadB))
            assertEquals(aKey.buildCacheKey(a), aKey.buildCacheKey(a.buildUpon().setPosition(2).setLength(2).build()))
        }
    }

    @Test
    fun persistedMetadataPreservesLengthButNotRedirectedUri() {
        withCache { physical, _ ->
            val cache = RevocablePlaybackDiskCache(physical, "current", PlaybackCacheWriteFence("current"))
            val mutations = ContentMetadataMutations()
            ContentMetadataMutations.setContentLength(mutations, 4L)
            ContentMetadataMutations.setRedirectedUri(mutations, Uri.parse("https://synthetic.invalid/next?opaque=fake"))
            cache.applyContentMetadataMutations("opaque-key", mutations)
            val metadata = physical.getContentMetadata("opaque-key")
            assertEquals(4L, ContentMetadata.getContentLength(metadata))
            assertNull(ContentMetadata.getRedirectedUri(metadata))
        }
    }

    @Test
    fun accountClearRemovesCommittedBytesAndDiscardsOldPendingWrite() {
        withCache { physical, _ ->
            val fence = PlaybackCacheWriteFence("old")
            val old = RevocablePlaybackDiskCache(physical, "old", fence)
            val spec = DataSpec.Builder().setUri(url).build()
            val oldKey = keyFactory("old", ownerA)
            assertContentEquals(payloadA, read(old, oldKey, spec, payloadA))
            val committed = oldKey.buildCacheKey(spec)
            assertTrue(physical.isCached(committed, 0, payloadA.size.toLong()))

            val pendingKey = "old-pending"
            val hole = physical.startReadWrite(pendingKey, 0, 4)
            val pending = old.startFile(pendingKey, 0, 4)
            pending.writeBytes(payloadA)
            try {
                fence.rotate("new") { clearPlaybackCacheSpans(physical) }
                assertFalse(physical.isCached(committed, 0, payloadA.size.toLong()))
                assertFalse(pending.exists())
                assertFailsWith<Cache.CacheException> { old.startFile(pendingKey, 0, 4) }
                old.commitFile(pending, 4)
                assertFalse(pending.exists())
                assertFalse(physical.isCached(pendingKey, 0, 4))
            } finally {
                physical.releaseHoleSpan(hole)
            }
            val fresh = RevocablePlaybackDiskCache(physical, "new", fence)
            assertContentEquals(payloadB, read(fresh, keyFactory("new", ownerA), spec, payloadB))
        }
    }

    @Test
    fun actualMedia3SinkCannotRecreatePendingFileAfterAccountClear() {
        withCache { physical, directory ->
            val fence = PlaybackCacheWriteFence("old")
            val old = RevocablePlaybackDiskCache(physical, "old", fence)
            val key = "pending-sink"
            val hole = physical.startReadWrite(key, 0, 4)
            val sink = old.createDataSink()
            try {
                sink.open(DataSpec.Builder().setUri(url).setKey(key).setLength(4).build())
                sink.write(payloadA, 0, 2)
                val pendingFiles = directory.walkTopDown().filter { it.isFile && it.name.endsWith(".exo") }.toList()
                assertTrue(pendingFiles.isNotEmpty())
                fence.rotate("new") { clearPlaybackCacheSpans(physical) }
                assertTrue(pendingFiles.none(File::exists))
                // A late local write is discarded, but closing releases the old sink normally.
                sink.write(payloadA, 2, 2)
                sink.close()
                assertFalse(physical.isCached(key, 0, 4))
                assertTrue(directory.walkTopDown().none { it.isFile && it.name.endsWith(".exo") })
            } finally {
                sink.close()
                physical.releaseHoleSpan(hole)
            }
        }
    }

    @Test
    fun closingOneSinkDoesNotDiscardAnotherSinksPendingFragment() {
        withCache { physical, _ ->
            val ownerCache = RevocablePlaybackDiskCache(physical, "current", PlaybackCacheWriteFence("current"))
            val keyA = "sink-a"
            val keyB = "sink-b"
            val holeA = physical.startReadWrite(keyA, 0, 4)
            val holeB = physical.startReadWrite(keyB, 0, 4)
            val sinkA = ownerCache.createDataSink()
            val sinkB = ownerCache.createDataSink()
            try {
                sinkA.open(DataSpec.Builder().setUri(url).setKey(keyA).setLength(4).build())
                sinkB.open(DataSpec.Builder().setUri(url).setKey(keyB).setLength(4).build())
                sinkA.write(payloadA, 0, 4)
                sinkB.write(payloadB, 0, 2)
                sinkA.close()
                assertTrue(physical.isCached(keyA, 0, 4))
                sinkB.write(payloadB, 2, 2)
                sinkB.close()
                assertTrue(physical.isCached(keyB, 0, 4))
            } finally {
                sinkA.close()
                sinkB.close()
                physical.releaseHoleSpan(holeA)
                physical.releaseHoleSpan(holeB)
            }
        }
    }

    @Test
    fun wipeCannotPassBetweenPendingPathAndPhysicalSinkOpen() {
        withCache { physical, _ ->
            val fence = PlaybackCacheWriteFence("old")
            val old = RevocablePlaybackDiskCache(physical, "old", fence)
            val key = "pending-race"
            val hole = physical.startReadWrite(key, 0, 4)
            val pathReturned = CountDownLatch(1)
            val allowCreate = CountDownLatch(1)
            val wipeStarted = CountDownLatch(1)
            val wipeDone = CountDownLatch(1)
            val pending = AtomicReference<File>()
            val error = AtomicReference<Throwable?>()
            val sink = old.fenceDataSink(object : DataSink {
                override fun open(dataSpec: DataSpec) {
                    val file = old.startFile(key, 0, 4)
                    pending.set(file)
                    pathReturned.countDown()
                    check(allowCreate.await(5, TimeUnit.SECONDS))
                    file.writeBytes(byteArrayOf(1, 2))
                }

                override fun write(buffer: ByteArray, offset: Int, length: Int) {
                    pending.get().appendBytes(buffer.copyOfRange(offset, offset + length))
                }

                override fun close() { old.commitFile(pending.get(), 4) }
            })
            val writer = thread(isDaemon = true) {
                try { sink.open(DataSpec.Builder().setUri(url).setKey(key).build()) }
                catch (failure: Throwable) { error.set(failure) }
            }
            var wiper: Thread? = null
            try {
                assertTrue(pathReturned.await(5, TimeUnit.SECONDS))
                wiper = thread(isDaemon = true) {
                    try {
                        wipeStarted.countDown()
                        fence.rotate("new") { clearPlaybackCacheSpans(physical) }
                    } catch (failure: Throwable) {
                        error.set(failure)
                    } finally {
                        wipeDone.countDown()
                    }
                }
                assertTrue(wipeStarted.await(5, TimeUnit.SECONDS))
                val completedBeforeCreate = wipeDone.await(150, TimeUnit.MILLISECONDS)
                allowCreate.countDown()
                writer.join(5_000)
                wiper.join(5_000)
                assertFalse(writer.isAlive)
                assertFalse(wiper.isAlive)
                assertNull(error.get())
                assertFalse(completedBeforeCreate)
                assertFalse(pending.get().exists())
                sink.write(byteArrayOf(3, 4), 0, 2)
                sink.close()
                assertFalse(pending.get().exists())
            } finally {
                allowCreate.countDown()
                writer.join(5_000)
                wiper?.join(5_000)
                sink.close()
                physical.releaseHoleSpan(hole)
            }
        }
    }

    private fun read(cache: RevocablePlaybackDiskCache, keys: CacheKeyFactory, spec: DataSpec, bytes: ByteArray): ByteArray {
        val source = CacheDataSource.Factory()
            .setCache(cache)
            .setCacheWriteDataSinkFactory(DataSink.Factory { cache.createDataSink() })
            .setCacheKeyFactory(keys)
            .setUpstreamDataSourceFactory(DataSource.Factory { ByteArrayDataSource(bytes) })
            .createDataSource()
        val out = java.io.ByteArrayOutputStream()
        try {
            source.open(spec)
            val scratch = ByteArray(4)
            while (true) {
                val count = source.read(scratch, 0, scratch.size)
                if (count == C.RESULT_END_OF_INPUT) break
                assertTrue(count > 0)
                out.write(scratch, 0, count)
            }
        } finally {
            source.close()
        }
        return out.toByteArray()
    }

    private fun withCache(block: (SimpleCache, File) -> Unit) {
        val context = RuntimeEnvironment.getApplication()
        val directory = File(context.cacheDir, "playback-boundary-test-${UUID.randomUUID()}")
        val database = StandaloneDatabaseProvider(context)
        val cache = SimpleCache(directory, NoOpCacheEvictor(), database)
        try {
            block(cache, directory)
        } finally {
            cache.release()
            SimpleCache.delete(directory, database)
            database.close()
        }
    }
}
