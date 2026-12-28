package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AddonMetaDiagnosticTest {
    @Test
    fun onlyKnownMediaCategoriesAreEmitted() {
        assertEquals("movie", addonMetaDiagnosticType(" MOVIE "))
        assertEquals("series", addonMetaDiagnosticType("tv"))
        assertEquals("anime", addonMetaDiagnosticType("anime"))
        assertEquals("other", addonMetaDiagnosticType("series/synthetic-private-path"))
        assertEquals("other", addonMetaDiagnosticType("https://example.test/secret"))
    }

    @Test
    fun exceptionMessageAndCauseNeverEnterCategory() {
        val error = IllegalStateException("synthetic-private-url", IllegalArgumentException("synthetic-private-cause"))
        val category = addonMetaDiagnosticError(error)
        assertEquals("IllegalStateException", category)
        assertFalse(category.contains("synthetic"))
    }
}
