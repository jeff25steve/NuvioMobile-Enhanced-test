package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PersonCreditSourcesTest {
    @Test
    fun onlyVerifiedPositivePersonIdCreatesFixedAttributionLinks() {
        assertTrue(tvMazePersonCreditLinks(null).isEmpty())
        assertTrue(tvMazePersonCreditLinks(0).isEmpty())
        assertTrue(tvMazePersonCreditLinks(-1).isEmpty())
        assertEquals(
            listOf(
                "TVmaze" to "https://www.tvmaze.com/people/123",
                "CC BY-SA 4.0" to "https://creativecommons.org/licenses/by-sa/4.0/",
            ),
            tvMazePersonCreditLinks(123),
        )
    }
}
