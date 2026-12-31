package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PersonPagedCreditClassesTest {
    @Test
    fun pagedPersonUsesWholeFilmAndSeriesClassFamiliesWithoutChangingLegacyQuery() {
        val legacy = assertNotNull(creditQuery("Q42", CreditKind.PERSON, "en"))
        assertFalse("wdt:P31/wdt:P279*" in legacy)
        assertFalse("wd:Q506240" in legacy)
        assertFalse("wd:Q1983062" in legacy)
        val paged = assertNotNull(creditQuery("Q42", CreditKind.PERSON, "en", page = PublicCreditPageRequest(300)))
        assertTrue("wdt:P31/wdt:P279* ?class" in paged)
        assertTrue("(wd:Q506240 \"movie\")" in paged)
        assertTrue("(wd:Q526877 \"series\")" in paged)
        assertTrue("wd:Q1983062" in paged && "wd:Q21191270" in paged &&
            "wd:Q3464665" in paged && "wd:Q61704031" in paged && "wd:Q24856" in paged)
        assertTrue("FILTER NOT EXISTS { ?otherWork" in paged)
        assertTrue("COUNT(DISTINCT ?candidateType) = 1" in paged)
        assertTrue("LIMIT 301" in paged)
    }

    @Test
    fun allPagedMediaRetainTypedCursorAndGenericEpisodeExclusion() {
        val cursor = PublicCreditPageCursor("", "Q100")
        for (kind in CreditKind.entries) {
            val query = assertNotNull(creditQuery("Q42", kind, "en",
                page = PublicCreditPageRequest(100, PublicCreditMedia.SERIES, cursor)))
            assertTrue("wd:Q1983062" in query)
            assertTrue("FILTER(?type = \"series\")" in query)
            assertTrue(query.indexOf("FILTER(?type =") > query.indexOf("HAVING"))
            assertTrue("STR(?work) > \"http://www.wikidata.org/entity/Q100\"" in query)
            assertTrue("LIMIT 101" in query)
        }
    }
}
