package com.nuvio.app.core.storage

import android.content.Context
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppFileCacheTest {
    private lateinit var context: Context
    private lateinit var cacheDirectory: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        cacheDirectory = File(context.cacheDir, "nuvio_file_cache")
        cacheDirectory.deleteRecursively()
        AppFileCache.initialize(context)
    }

    @After
    fun tearDown() {
        cacheDirectory.deleteRecursively()
    }

    @Test
    fun rejectsParentTraversalForReadsAndWrites() {
        val escapedFile = File(context.cacheDir, "escaped-cache-value.txt")
        escapedFile.delete()

        AppFileCache.write("../escaped-cache-value.txt", "must not escape")
        
        assertFalse(escapedFile.exists())
        assertNull(AppFileCache.read("../escaped-cache-value.txt"))
    }

    @Test
    fun rejectsAbsolutePaths() {
        val outside = File(context.cacheDir, "absolute-cache-value.txt")
        outside.delete()

        AppFileCache.write(outside.absolutePath, "must not escape")

        assertFalse(outside.exists())
        assertNull(AppFileCache.read(outside.absolutePath))
    }

    @Test
    fun supportsNestedRelativePathsInsideCacheRoot() {
        AppFileCache.write("metadata/profile/item.json", "{\"cached\":true}")

        assertEquals("{\"cached\":true}", AppFileCache.read("metadata/profile/item.json"))
    }

    @Test
    fun readsEmptyPayloadAfterWrite() {
        AppFileCache.write("metadata/empty.txt", "")

        assertEquals("", AppFileCache.read("metadata/empty.txt"))
    }

    @Test
    fun concurrentWritersUseIndependentTemporaryFiles() {
        val executor = Executors.newFixedThreadPool(2)
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val first = "first-writer".repeat(4_096)
        val second = "second-writer".repeat(4_096)
        try {
            val writes = listOf(first, second).map { payload ->
                executor.submit {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    repeat(25) { AppFileCache.write("shared/value.json", payload) }
                }
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            writes.forEach { it.get(10, TimeUnit.SECONDS) }

            assertTrue(AppFileCache.read("shared/value.json") in setOf(first, second))
            assertTrue(cacheDirectory.walkTopDown().none { it.isFile && it.name.endsWith(".tmp") })
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }
}
