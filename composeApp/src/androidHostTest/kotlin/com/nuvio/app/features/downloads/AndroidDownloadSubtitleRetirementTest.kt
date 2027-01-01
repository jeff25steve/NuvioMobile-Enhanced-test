package com.nuvio.app.features.downloads

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidDownloadSubtitleRetirementTest {
    @Test
    fun cancellationKeepsFileLockUntilStartedSubtitleWriteIsFinished() = runBlocking {
        val root = createTempDirectory("download-subtitle-retirement").toFile()
        val destination = File(root, "fixture.mp4")
        val sidecars = File(root, "fixture.mp4.subtitles")
        val locks = KeyedMutex<String>()
        val writerEntered = CompletableDeferred<Unit>()
        val finishWrite = CompletableDeferred<Unit>()
        val retiring = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        try {
            val transfer = launch(start = CoroutineStart.UNDISPATCHED) {
                locks.withLock(destination.name) {
                    val subtitles = CoroutineScope(currentCoroutineContext()).launch(start = CoroutineStart.UNDISPATCHED) {
                        // Model an already-started synchronous filesystem write:
                        // cancellation cannot undo it while its worker is finishing.
                        withContext(NonCancellable) {
                            check(sidecars.mkdirs())
                            File(sidecars, "0.srt").writeText("fixture")
                            writerEntered.complete(Unit)
                            finishWrite.await()
                            check(sidecars.isDirectory || sidecars.mkdirs())
                            File(sidecars, "manifest.json").writeText("fixture")
                        }
                    }
                    try {
                        awaitCancellation()
                    } finally {
                        retiring.complete(Unit)
                        retireDownloadSubtitlePreparation(subtitles)
                    }
                }
            }

            try {
                withTimeout(2_000L) { writerEntered.await() }
                transfer.cancel()
                withTimeout(2_000L) { retiring.await() }
                // The actual scheduler's cleanup uses this same per-file lock.
                val cleanup = launch(start = CoroutineStart.UNDISPATCHED) {
                    locks.withLock(destination.name) {
                        check(sidecars.deleteRecursively())
                        cleaned.complete(Unit)
                    }
                }
                val cleanedBeforeWriterFinished = cleaned.isCompleted
                finishWrite.complete(Unit)
                withTimeout(2_000L) {
                    transfer.join()
                    cleanup.join()
                }
                assertEquals(false to false, cleanedBeforeWriterFinished to sidecars.exists(),
                    "Cleanup must wait for the cancelled child to finish; no subtitle directory may be recreated")
            } finally {
                finishWrite.complete(Unit)
                withContext(NonCancellable) { transfer.cancelAndJoin() }
            }
        } finally {
            root.deleteRecursively()
        }
        Unit
    }
}
