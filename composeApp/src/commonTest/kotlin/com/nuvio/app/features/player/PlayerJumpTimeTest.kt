package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerJumpTimeTest {
    @Test
    fun acceptsSecondsMinutesAndHoursWithinTheVideo() {
        for ((text, seconds) in mapOf("0" to 0, "90" to 90, " 02:05 " to 125, "72:34" to 4354, "1:12:34" to 4354)) {
            assertEquals(seconds * 1000L, parseJumpTimeMs(text, 5_000_000L), text)
        }
    }

    @Test
    fun rejectsInvalidIncompleteOrOutOfRangeTimes() {
        for (text in listOf("", ":", "1:", ":12", "1:60", "1:99:10", "0:0:0:0", "-2", "1.5", "1 5", "9999999999999999999")) {
            assertNull(parseJumpTimeMs(text, Long.MAX_VALUE), text)
        }
        assertNull(parseJumpTimeMs("0", 0))
        assertNull(parseJumpTimeMs("2:00", 120_000L))
        assertNull(parseJumpTimeMs("2:01", 120_000L))
        assertEquals(119_000L, parseJumpTimeMs("1:59", 120_000L))
    }
}
