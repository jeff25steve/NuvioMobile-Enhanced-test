package com.nuvio.app.features.downloads

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidDownloadStoreRecoveryTest {
    @get:Rule val serverStorageRule = ServerStorageTestRule()
    @Test
    fun corruptRecordDoesNotPreventOtherTransfersFromBeingRestored() {
        val directory = Files.createTempDirectory("nuvio-download-store-corrupt-record-test").toFile()
        try {
            val validItem = downloadItem(id = "valid-record").copy(fileName = "valid-record.mkv")
            AndroidDownloadStore(directory).begin(validItem)
            File(directory, "corrupt.json").writeText("{not-valid-json")

            val restored = AndroidDownloadStore(directory)
            val transfer = assertNotNull(restored.get(validItem.fileName))

            assertEquals(validItem.id, transfer.item.id)
            assertEquals(1, restored.transfers.value.size)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun interruptedAtomicWriteBackupIsRestoredOnFirstRead() {
        val directory = Files.createTempDirectory("nuvio-download-store-atomic-backup-test").toFile()
        try {
            val item = downloadItem(id = "atomic-backup").copy(fileName = "atomic-backup.mkv")
            val original = AndroidDownloadStore(directory).begin(item)
            val record = assertNotNull(directory.listFiles()?.singleOrNull { it.name.endsWith(".json") })
            val backup = File(record.path + ".bak")

            assertTrue(record.renameTo(backup), "Simulate a process interruption after the backup is written")

            val restored = assertNotNull(AndroidDownloadStore(directory).get(item.fileName))

            assertEquals(original.generation, restored.generation)
            assertEquals(item.id, restored.item.id)
            assertTrue(record.isFile, "AtomicFile should restore the backup to the primary record")
            assertFalse(backup.exists(), "The recovered backup should no longer remain as a backup")
        } finally {
            directory.deleteRecursively()
        }
    }
}
