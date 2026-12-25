package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NativeReadAheadSizingTest {
    @Test
    fun firstBlockDoesNotExceedConfiguredWindow() {
        assertEquals(4 * 1024 * 1024, readAheadBlockSizeBytes(4L * 1024 * 1024, 0))
    }

    @Test
    fun subsequentBlockUsesOnlyRemainingWindow() {
        assertEquals(4 * 1024 * 1024, readAheadBlockSizeBytes(20L * 1024 * 1024, 16L * 1024 * 1024))
    }

    @Test
    fun blockSizeIsCappedAtSixteenMiB() {
        assertEquals(16 * 1024 * 1024, readAheadBlockSizeBytes(256L * 1024 * 1024, 0))
    }

    @Test
    fun healthyReadAheadKeepsTheExistingSixteenMiBBlockSize() {
        assertEquals(
            16 * 1024 * 1024,
            readAheadBlockAllocationSizeBytes(
                capacityBytes = 1_024L * 1024L * 1024L,
                queuedBytes = 0L,
                bytesAlreadyRead = 32 * 1024,
            ),
        )
    }

    @Test
    fun pressureTransitionAllocatesOnlyTheAlreadyReadChunkBeyondTheReducedCapacity() {
        val reducedCapacity = 128L * 1024L * 1024L
        val queuedBytes = reducedCapacity - (16L * 1024L)

        assertEquals(
            32 * 1024,
            readAheadBlockAllocationSizeBytes(
                capacityBytes = reducedCapacity,
                queuedBytes = queuedBytes,
                bytesAlreadyRead = 32 * 1024,
            ),
        )
    }

    @Test
    fun pressureSizedBlockDoesNotReserveMoreThanTheAlreadyReadScratchBytes() {
        assertEquals(
            32 * 1024,
            readAheadBlockAllocationSizeBytes(
                capacityBytes = 128L * 1024L * 1024L,
                queuedBytes = 0L,
                bytesAlreadyRead = 32 * 1024,
                memoryConstrained = true,
            ),
        )
    }

    @Test
    fun rejectsRequestsWithoutRemainingCapacity() {
        assertFailsWith<IllegalArgumentException> {
            readAheadBlockSizeBytes(8L * 1024 * 1024, 8L * 1024 * 1024)
        }
    }

    @Test
    fun constrainedConsumedBlocksAreReleasedInsteadOfRecycled() {
        assertEquals(
            false,
            shouldRecycleReadAheadBlock(
                consumedBytes = 4096,
                capacityBytes = 4096,
                readerFinished = false,
                memoryConstrained = true,
            ),
        )
    }

    @Test
    fun healthyConsumedBlocksKeepTheExistingRecycleBehavior() {
        assertEquals(
            true,
            shouldRecycleReadAheadBlock(
                consumedBytes = 4096,
                capacityBytes = 4096,
                readerFinished = false,
                memoryConstrained = false,
            ),
        )
    }

    @Test
    fun releasesPartialBlockAfterReaderFinishes() {
        assertEquals(true, shouldReleaseReadAheadBlock(512, 512, 4096, readerFinished = true))
    }

    @Test
    fun retainsPartialBlockWhileReaderCanStillAppend() {
        assertEquals(false, shouldReleaseReadAheadBlock(512, 512, 4096, readerFinished = false))
    }

    @Test
    fun fullBlockCanBeRecycledBeforeReaderFinishes() {
        assertEquals(true, shouldReleaseReadAheadBlock(4096, 4096, 4096, readerFinished = false))
    }

    @Test
    fun fullBlockIsNotRecycledAfterProducerFinishes() {
        assertEquals(false, shouldRecycleReadAheadBlock(4096, 4096, readerFinished = true))
    }

    @Test
    fun fullBlockRemainsReusableWhileProducerIsActive() {
        assertEquals(true, shouldRecycleReadAheadBlock(4096, 4096, readerFinished = false))
    }

}
