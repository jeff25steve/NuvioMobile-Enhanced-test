package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class PublicCreditGroupedQueryTest {
    private val subject = "Q42"

    @Test
    fun eachCreditKindCapsDistinctWorksAfterGroupingIndependentHeaderFacts() {
        for ((kind, relation) in listOf(
            CreditKind.PERSON to "(wdt:P161|wdt:P57|wdt:P58)",
            CreditKind.COMPANY to "wdt:P272",
            CreditKind.NETWORK to "wdt:P449",
        )) {
            val query = requireNotNull(creditQuery(subject, kind, "en-IE"))
            assertTrue(query.contains("?work $relation ?subject"))
            assertTrue(query.contains("GROUP BY ?subject ?work"))
            assertTrue(query.contains("COUNT(DISTINCT ?candidateCode) = 1"))
            assertTrue(query.contains("COUNT(DISTINCT ?candidateType) = 1"))
            assertTrue(query.contains("FILTER NOT EXISTS { ?otherWork wdt:P345 ?code."))
            assertTrue(query.indexOf("GROUP BY ?subject ?work") < query.indexOf("LIMIT 300"))
            assertTrue(query.contains("ORDER BY DESC("))
            assertTrue(query.contains("UNION"))
            assertEquals(1, Regex("SERVICE wikibase:label").findAll(query).count())
            assertFalse(query.contains("en-IE"))
        }
        assertNull(creditQuery("Q42 } UNION {", CreditKind.COMPANY, "en"))
    }

    @Test
    fun groupedReleaseKeysRetainExactDayAndYearOnlyPrecisionWithoutInventingDates() {
        val result = parseCredits(response(
            work("Q100", "tt1000000", "movie", "2024-06-07"),
            work("Q101", "tt1000001", "series", "2024-99-99"),
            work("Q102", "tt1000002", "movie", null),
            work("Q103", "tt1000003", "series", "2024-02-30"),
            work("Q104", "tt1000004", "movie", "0999-99-99"),
        ), subject)
        val byId = result.titles.associateBy { it.id }
        assertEquals(5, byId.size)
        assertEquals("2024", byId.getValue("tt1000000").releaseInfo)
        assertEquals("2024-06-07", byId.getValue("tt1000000").rawReleaseDate)
        assertEquals("2024", byId.getValue("tt1000001").releaseInfo)
        assertNull(byId.getValue("tt1000001").rawReleaseDate)
        for (code in listOf("tt1000002", "tt1000003", "tt1000004")) {
            assertNull(byId.getValue(code).releaseInfo)
            assertNull(byId.getValue(code).rawReleaseDate)
        }
        assertEquals(listOf("tt1000000","tt1000001"), result.titles.take(2).map { it.id })
    }

    @Test
    fun independentHeaderAndAllValidWorksRemainVisibleWithoutBorrowingOtherSubjects() {
        val header = """{"subject":{"value":"http://www.wikidata.org/entity/Q42"},"subjectDescription":{"value":"Verified header"},"born":{"value":"1970-02-03T00:00:00Z"},"placeLabel":{"value":"Verified place"}}"""
        val wrongHeader = header.replace("Q42", "Q43").replace("Verified header", "Wrong header")
        val works = (0 until 200).map { index ->
            work("Q${100000 + index}", "tt${1000000 + index}", if (index % 2 == 0) "movie" else "series", "2024-99-99")
        }
        val result = parseCredits(response(*(listOf(header, wrongHeader) + works).toTypedArray()), subject)
        assertEquals(200, result.titles.size)
        assertEquals(100, result.titles.count { it.type == "movie" })
        assertEquals(100, result.titles.count { it.type == "series" })
        assertEquals("Verified header", result.description)
        assertEquals("1970-02-03", result.born)
        assertEquals("Verified place", result.place)
    }

    @Test
    fun conflictingIdsTypesAndGroupedDatesDoNotBecomeInventedFacts() {
        val first = work("Q100", "tt1000000", "movie", "2024-06-07")
        val conflictingId = work("Q100", "tt1000001", "movie", "2024-06-07")
        val conflictingWork = work("Q101", "tt1000000", "movie", "2024-06-07")
        val conflictingType = work("Q100", "tt1000000", "series", "2024-06-07")
        for (other in listOf(conflictingId, conflictingWork, conflictingType)) {
            assertTrue(parseCredits(response(first, other), subject).titles.isEmpty())
        }
        val conflictingDate = work("Q100", "tt1000000", "movie", "2025-06-07")
        val retainedWork = parseCredits(response(first, conflictingDate), subject).titles.single()
        assertNull(retainedWork.releaseInfo)
        assertNull(retainedWork.rawReleaseDate)

        // Existing legacy precision-bearing responses still decode faithfully.
        val legacy = first.replace(",\"releaseKey\":{\"value\":\"2024-06-07\"}",
            ",\"release\":{\"value\":\"2024-01-01T00:00:00Z\"},\"precision\":{\"value\":\"9\"}")
        val old = parseCredits(response(legacy), subject).titles.single()
        assertEquals("2024", old.releaseInfo)
        assertNull(old.rawReleaseDate)
    }

    private fun work(qid: String, code: String, type: String, releaseKey: String?): String =
        """{"subject":{"value":"http://www.wikidata.org/entity/Q42"},"work":{"value":"http://www.wikidata.org/entity/$qid"},"code":{"value":"$code"},"type":{"value":"$type"},"workLabel":{"value":"Work $qid"}""" +
            (releaseKey?.let { ""","releaseKey":{"value":"$it"}""" } ?: "") + "}"

    private fun response(vararg rows: String) = """{"results":{"bindings":[${rows.joinToString(",")}]}}"""
}
