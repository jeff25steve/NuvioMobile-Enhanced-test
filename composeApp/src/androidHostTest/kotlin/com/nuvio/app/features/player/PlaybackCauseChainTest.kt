package com.nuvio.app.features.player

import java.io.EOFException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackCauseChainTest {
    @Test
    fun findsDirectAndNestedCauseTypes() {
        assertTrue(hasCauseOfType(EOFException("eof"), EOFException::class.java))
        assertTrue(
            hasCauseOfType(
                IllegalStateException("outer", RuntimeException("middle", EOFException("eof"))),
                EOFException::class.java,
            ),
        )
    }

    @Test
    fun cyclicCauseGraphTerminatesWithoutInventingAnEofFailure() {
        val first = IOException("first")
        val second = IllegalStateException("second")
        first.initCause(second)
        second.initCause(first)

        assertFalse(hasCauseOfType(first, EOFException::class.java))
    }

    @Test
    fun eofInCyclicCauseGraphIsStillDetected() {
        val first = IOException("first")
        val eof = EOFException("eof")
        first.initCause(eof)
        eof.initCause(first)

        assertTrue(hasCauseOfType(first, EOFException::class.java))
    }
}
