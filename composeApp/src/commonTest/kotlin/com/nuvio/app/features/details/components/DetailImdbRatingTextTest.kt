package com.nuvio.app.features.details.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DetailImdbRatingTextTest {
    @Test
    fun rejectsOutOfRangeNonFiniteAndMalformedRawRatings() {
        for (rating in listOf(null, "", "0", "-1", "10.01", "11.0", "Infinity", "-Infinity", "NaN", "not a rating")) {
            assertNull(detailImdbRatingText(rating, true), rating)
        }
    }

    @Test
    fun retainsExistingOneDecimalFormattingAndVisibilityGate() {
        assertEquals("7.2", detailImdbRatingText("7.24", true))
        assertEquals("10.0", detailImdbRatingText("10.0", true))
        assertEquals("0.1", detailImdbRatingText("0.1", true))
        assertNull(detailImdbRatingText("8.5", false))
    }
}
