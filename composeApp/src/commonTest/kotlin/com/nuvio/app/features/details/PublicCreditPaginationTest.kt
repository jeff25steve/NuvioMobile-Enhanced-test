package com.nuvio.app.features.details

import kotlin.test.*
import kotlinx.serialization.json.*

class PublicCreditPaginationTest {
    private fun binding(value: String) = buildJsonObject { put("value",value) }
    private fun header() = buildJsonObject {
        put("subject",binding("http://www.wikidata.org/entity/Q42"))
        put("subjectDescription",binding("Company"))
    }
    private fun row(work:String,code:String,type:String,key:String? = null,name:String="Title $work",subject:String="Q42")=buildJsonObject {
        put("subject",binding("http://www.wikidata.org/entity/$subject"))
        put("work",binding("http://www.wikidata.org/entity/$work"))
        put("code",binding(code));put("type",binding(type));put("workLabel",binding(name))
        if(key!=null)put("releaseKey",binding(key))
    }
    private fun body(vararg rows: JsonObject)=buildJsonObject {
        put("results",buildJsonObject { put("bindings",JsonArray(rows.toList())) })
    }.toString()

    @Test fun sentinelAndCursorUseRawOrderedWorksNotLabelsOrServerRowOrder() {
        val request=PublicCreditPageRequest(size=2)
        val page=assertNotNull(parsePublicCreditPage(body(header(),
            row("Q30","tt0000003","series","2024-99-99",name="Q30"),
            row("Q10","tt0000001","movie","2025-01-02"),
            row("Q20","tt0000002","series","2024-06-02")), "Q42",request))
        assertEquals(listOf("tt0000001","tt0000002"),page.credits.titles.map{it.id})
        assertEquals(PublicCreditPageCursor("2024-06-02","Q20"),page.nextCursor)
        assertEquals("Company",page.credits.description)
        // The extra raw row is never exposed or used as the preceding page cursor.
        val next=PublicCreditPageRequest(size=2,media=PublicCreditMedia.SERIES,after=page.nextCursor)
        val tail=assertNotNull(parsePublicCreditPage(body(
            row("Q30","tt0000003","series","2024-99-99","Series"),
            row("Q4","tt0000004","series",null,"No release date")), "Q42",next))
        assertEquals(listOf("tt0000003","tt0000004"),tail.credits.titles.map{it.id})
        assertNull(tail.credits.titles.last().releaseInfo)
        assertNull(tail.nextCursor)
    }

    @Test fun malformedSubjectTypeCursorAndOversizedResponseFailClosed() {
        val request=PublicCreditPageRequest(1, PublicCreditMedia.SERIES, PublicCreditPageCursor("2025","Q10"))
        assertNull(parsePublicCreditPage(body(row("Q20","tt0000001","movie","2024-01-02")), "Q42",request))
        assertNull(parsePublicCreditPage(body(row("Q20","tt0000001","series",subject="Q77")), "Q42",request))
        assertNull(parsePublicCreditPage(body(row("Q10","tt0000001","series","2025-99-99")), "Q42",request))
        assertNull(parsePublicCreditPage(body(row("Q20","tt0000001","series","2024-01-99")), "Q42",request))
        assertNull(parsePublicCreditPage(body(row("Q20","tt0000001","series"),row("Q30","tt0000002","series"),row("Q40","tt0000003","series")), "Q42",request))
        assertNull(creditQuery("Q42",CreditKind.COMPANY,"en",page=PublicCreditPageRequest(10,after=PublicCreditPageCursor("x\" }","Q20"))))
    }

    @Test fun conflictingCodesAcrossSentinelAndMissingLabelCannotLeakOrStopCursor() {
        val page=assertNotNull(parsePublicCreditPage(body(
            row("Q10","tt0000001","movie","2025-05-01"),
            row("Q20","tt0000002","movie","2024-05-01",name="Q20"),
            row("Q30","tt0000001","movie","2023-05-01")), "Q42",PublicCreditPageRequest(2)))
        assertTrue(page.credits.titles.isEmpty())
        assertEquals(PublicCreditPageCursor("2024-05-01","Q20"),page.nextCursor)
        val twoCodes=assertNotNull(parsePublicCreditPage(body(
            row("Q10","tt0000001","movie","2025-05-01"),row("Q10","tt0000004","movie","2025-05-01"),
            row("Q20","tt0000001","movie","2024-05-01")), "Q42",PublicCreditPageRequest(1)))
        assertTrue(twoCodes.credits.titles.isEmpty())
    }

    @Test fun typedCursorRunsAfterGlobalIdentityProofAndKeepsUnknownDates() {
        val cursor=PublicCreditPageCursor("","Q100")
        val company=assertNotNull(creditQuery("Q42",CreditKind.COMPANY,"en",page=PublicCreditPageRequest(100,PublicCreditMedia.MOVIE,cursor)))
        assertTrue("wdt:P272" in company)
        assertTrue("FILTER(?type = \"movie\")" in company)
        assertTrue(company.indexOf("FILTER(?type =") > company.indexOf("HAVING"))
        assertTrue(company.indexOf("FILTER(?type =") > company.indexOf("FILTER NOT EXISTS { ?otherWork"))
        assertTrue("LIMIT 101" in company && "LIMIT 300" !in company)
        assertTrue("STR(?work) > \"http://www.wikidata.org/entity/Q100\"" in company)
        val network=assertNotNull(creditQuery("Q42",CreditKind.NETWORK,"en",page=PublicCreditPageRequest(100,PublicCreditMedia.SERIES,cursor)))
        assertTrue("wdt:P449" in network && "wdt:P272" !in network)
        assertTrue("FILTER(?type = \"series\")" in network)
    }
}
