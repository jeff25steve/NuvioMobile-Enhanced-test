package com.nuvio.app.features.details

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EntityCreditIdentityFallbackTest {
    private val source = CreditSource(titleId = "tt1234567", titleType = "series", titleName = "private title")
    private val empty = """{"head":{"vars":["subject","lookup","maze"]},"results":{"bindings":[]}}"""
    private fun result(vararg rows: String) = """{"results":{"bindings":[${rows.joinToString(",")}]}}"""
    private fun direct(subject: String = "Q300", lookup: String = "42") =
        """{"subject":{"value":"http://www.wikidata.org/entity/$subject"},"lookup":{"value":"$lookup"}}"""
    private fun related(subject: String = "Q200", title: String = "Q100", lookup: String = "tt1234567") =
        """{"title":{"value":"http://www.wikidata.org/entity/$title"},"subject":{"value":"http://www.wikidata.org/entity/$subject"},"lookup":{"value":"$lookup"},"label":{"value":"Exact Company"}}"""
    private fun groupedRelated(subject: String = "Q200", title: String = "Q100", lookup: String = "tt1234567") =
        """{"title":{"value":"http://www.wikidata.org/entity/$title"},"subject":{"value":"http://www.wikidata.org/entity/$subject"},"lookup":{"value":"$lookup"},"labels":{"value":"Exact%20Company"},"labelCount":{"value":"1"}}"""
    private fun relation(query: String, subject: String = "Q200", title: String = "Q100", lookup: String = "tt1234567") =
        if ("GROUP_CONCAT" in query) groupedRelated(subject, title, lookup) else related(subject, title, lookup)

    @Test fun verifiedEmptyCompanyAndNetworkUseOneExactOriginQueryOnly() = runTest {
        for ((kind, mapping, relationship) in listOf(
            Triple(CreditKind.COMPANY, "P11806", "P272"),
            Triple(CreditKind.NETWORK, "P13128", "P449"),
        )) {
            val requests = mutableListOf<String>()
            val before = testScheduler.currentTime
            val resolved = resolveCreditIdentity(source, kind, 42, "Exact Company") { query ->
                requests += query
                delay(if (requests.size == 1) 100 else 200)
                if (requests.size == 1) empty else result(relation(query))
            }
            assertEquals(source.copy(wikiId = "Q200"), resolved)
            assertEquals(2, requests.size)
            assertEquals(300, testScheduler.currentTime - before)
            assertContains(requests[0], mapping)
            assertContains(requests[1], relationship)
            assertContains(requests[1], "tt1234567")
            assertTrue(requests.none { "Exact Company" in it || "private title" in it })
        }
    }

    @Test fun explicitSuccessAndAllNonemptyOrInvalidResponsesNeverFallBack() = runTest {
        val bodies = listOf(null, "broken", "{}", """{"results":{"bindings":[]}}""",
            """{"head":{"vars":["subject"]},"results":{"bindings":[]}}""",
            """{"head":{"vars":["subject","lookup","maze"]},"boolean":false,"results":{"bindings":[]}}""",
            result(direct("Q300"), direct("Q301")), result(direct(lookup = "43")), result("{}"))
        for (body in bodies) {
            var count = 0
            assertEquals(source, resolveCreditIdentity(source, CreditKind.COMPANY, 42, "Exact Company") { count++; body })
            assertEquals(1, count)
        }
        var count = 0
        assertEquals(source.copy(wikiId = "Q300"), resolveCreditIdentity(source, CreditKind.COMPANY, 42, "Exact Company") {
            count++; result(direct())
        })
        assertEquals(1, count)
    }

    @Test fun noOriginProofOrPersonOrContradictoryWikiHintNeverFallBack() = runTest {
        for ((s, kind, name) in listOf(
            Triple(source.copy(titleId = "addon:opaque"), CreditKind.COMPANY, "Exact Company"),
            Triple(source.copy(verifiedOriginImdbId = "tt7654321"), CreditKind.NETWORK, "Exact Company"),
            Triple(source.copy(wikiId = "invalid"), CreditKind.COMPANY, "Exact Company"),
            Triple(source, CreditKind.COMPANY, null),
            Triple(source, CreditKind.PERSON, "Exact Company"),
        )) {
            var count = 0
            assertEquals(s, resolveCreditIdentity(s, kind, 42, name) { count++; empty })
            assertEquals(1, count)
        }
    }

    @Test fun ambiguousOriginOrDeniedSecondTransportNeverAdmit() = runTest {
        for (response in listOf("twoCompanies", "twoTitles", "wrongLookup", "denied")) {
            var count = 0
            val resolved = resolveCreditIdentity(source, CreditKind.NETWORK, 42, "Exact Company") { query ->
                count++
                if (count == 1) empty else when (response) {
                    "twoCompanies" -> result(relation(query), relation(query, subject = "Q201"))
                    "twoTitles" -> result(relation(query), relation(query, title = "Q101"))
                    "wrongLookup" -> result(relation(query, lookup = "tt7654321"))
                    else -> null
                }
            }
            assertEquals(source, resolved)
            assertEquals(2, count)
        }
    }

    @Test fun cancellationDuringFallbackPropagates() = runTest {
        var count = 0
        assertFailsWith<CancellationException> {
            resolveCreditIdentity(source, CreditKind.COMPANY, 42, "Exact Company") {
                count++
                if (count == 1) empty else throw CancellationException("fixture")
            }
        }
        assertEquals(2, count)
    }
}
