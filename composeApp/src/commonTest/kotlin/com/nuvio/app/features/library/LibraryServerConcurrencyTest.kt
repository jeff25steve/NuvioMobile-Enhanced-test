package com.nuvio.app.features.library

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryServerConcurrencyTest {
    @Test
    fun shelfLoadingRespectsTheConfiguredConcurrencyLimitAndInputOrder() = runTest {
        var active = 0
        var maxActive = 0

        val results = mapLibraryServerShelves(
            refs = (1..9).toList(),
            maxConcurrent = 3,
        ) { value ->
            active += 1
            maxActive = maxOf(maxActive, active)
            try {
                delay(10)
                value * 2
            } finally {
                active -= 1
            }
        }

        assertTrue(maxActive <= 3)
        assertEquals(listOf(2, 4, 6, 8, 10, 12, 14, 16, 18), results)
    }
}
