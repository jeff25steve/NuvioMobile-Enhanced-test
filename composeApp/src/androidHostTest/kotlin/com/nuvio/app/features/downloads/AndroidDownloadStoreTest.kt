package com.nuvio.app.features.downloads

import org.junit.Rule

import java.nio.file.Files
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidDownloadStoreTest {
    @get:Rule val serverStorageRule = ServerStorageTestRule()
    @Test
    fun jobIdAllocationDoesNotOverflowWhenLargestPersistedIdIsMaxInt() {
        assertEquals(1, nextAvailableDownloadJobId(listOf(Int.MAX_VALUE)))
        assertEquals(2, nextAvailableDownloadJobId(listOf(Int.MAX_VALUE, 1)))
    }

    @Test
    fun jobIdAllocationUsesLowestAvailablePositiveGap() {
        assertEquals(2, nextAvailableDownloadJobId(listOf(1, 3, 4)))
        assertEquals(1, nextAvailableDownloadJobId(listOf(0, -1, 2, 3)))
    }
    @Test
    fun constructionDoesNotReadPersistedTransfersUntilFirstAccess() {
        val directory = Files.createTempDirectory("nuvio-download-store-lazy-test").toFile()
        try {
            val store = AndroidDownloadStore(directory)

            assertFalse(store.isLoaded, "The store should not scan transfer records during construction")

            assertTrue(store.transfers.value.isEmpty())
            assertTrue(store.isLoaded, "The first transfer-state access should load persisted records")
        } finally {
            directory.deleteRecursively()
        }
    }
    @Test
    fun firstAccessRestoresPersistedTransferRecords() {
        val directory = Files.createTempDirectory("nuvio-download-store-restore-test").toFile()
        try {
            val item = downloadItem()
            AndroidDownloadStore(directory).begin(item)

            val restoredStore = AndroidDownloadStore(directory)
            assertFalse(restoredStore.isLoaded)

            val restored = restoredStore.get(item.fileName)
            assertEquals(item.id, restored?.item?.id)
            assertEquals(DownloadStatus.Downloading, restored?.item?.status)
            assertTrue(restoredStore.isLoaded)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun updateCannotChangeTransferGenerationOrFileIdentity() {
        val directory = Files.createTempDirectory("nuvio-download-store-identity-test").toFile()
        try {
            val item = downloadItem()
            val store = AndroidDownloadStore(directory)
            val transfer = store.begin(item)

            assertFailsWith<IllegalArgumentException> {
                store.update(item.fileName, transfer.generation) { current ->
                    current.copy(generation = "replacement-generation")
                }
            }
            assertFailsWith<IllegalArgumentException> {
                store.update(item.fileName, transfer.generation) { current ->
                    current.copy(item = current.item.copy(fileName = "different-file"))
                }
            }
            assertEquals(transfer, store.get(item.fileName))
        } finally {
            directory.deleteRecursively()
        }
    }

}
