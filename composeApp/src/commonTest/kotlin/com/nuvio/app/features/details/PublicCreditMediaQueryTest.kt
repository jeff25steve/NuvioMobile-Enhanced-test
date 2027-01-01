package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PublicCreditMediaQueryTest {
    @Test
    fun onlyMissingTypeIsRequestedAfterExactTypedAmbiguityProof() {
        for (media in PublicCreditMedia.entries) {
            val query = requireNotNull(creditQuery("Q42", CreditKind.PERSON, "en", media))
            val filter = """FILTER(?type = "${media.type}")"""
            assertTrue(query.indexOf(filter) > query.indexOf("COUNT(DISTINCT ?candidateType) = 1"))
            assertTrue(query.indexOf("LIMIT", query.indexOf(filter)) > query.indexOf(filter))
            assertEquals(1, Regex(Regex.escape(filter)).findAll(query).count())
        }
        assertFalse(requireNotNull(creditQuery("Q42", CreditKind.PERSON, "en")).contains("FILTER(?type ="))
        assertNull(creditQuery("Q42} UNION {", CreditKind.PERSON, "en", PublicCreditMedia.MOVIE))
    }
}
