package com.nuvio.app.features.details

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PublicCreditIdentityGroupedTest {
    private val source = CreditSource(titleId = "tt1234567", titleType = "series")

    private fun row(
        subject: String? = "Q200",
        labels: String = "Actor",
        count: Int = 1,
        title: String = "Q100",
        mazeIds: String = "",
        mazeCount: Int = 0,
    ): String = buildString {
        append("""{"title":{"value":"http://www.wikidata.org/entity/$title"},"lookup":{"value":"tt1234567"}""")
        subject?.let { append(""","subject":{"value":"http://www.wikidata.org/entity/$it"}""") }
        append(""","labels":{"value":"${if (count == 0) "!" else labels}"},"labelCount":{"value":"${if (count == 0) 1 else count}"},"mazeIds":{"value":"${if (mazeCount == 0) "!" else mazeIds}"},"mazeCount":{"value":"${if (mazeCount == 0) 1 else mazeCount}"}}""")
    }
    private fun result(rows: List<String>) = """{"results":{"bindings":[${rows.joinToString(",")}]}}"""

    @Test
    fun crowdedAliasGraphUsesSubjectBudgetAndNeverSendsClickedName() = runTest {
        val name = "Actor Alias 5"
        val rows = List(60) { index ->
            val aliases = List(6) { alias -> if (index == 12 && alias == 5) "Actor%20Alias%205" else "Actor${index}%20Alt${alias}" }
            row(subject = "Q${200+index}", labels = aliases.joinToString("|"), count = aliases.size,
                mazeIds = if (index == 12) "123" else "", mazeCount = if (index == 12) 1 else 0)
        }
        val original = assertNotNull(creditIdentityRequest(source, CreditKind.PERSON, null, name))
        assertTrue(original.query.contains("GROUP_CONCAT"))
        assertTrue(original.query.contains("ENCODE_FOR_URI"))
        assertTrue(original.query.contains("GROUP BY ?title ?lookup ?subject"))
        assertTrue(original.query.contains("LIMIT 251"))
        assertFalse(original.query.contains(name))
        val resolved = resolveCreditIdentity(source, CreditKind.PERSON, null, name) { result(rows) }
        assertEquals(source.copy(wikiId = "Q212", mazeId = 123), resolved)
    }

    @Test
    fun encodedUnicodeAndLiteralDelimitersRemainOneAlias() = runTest {
        val name = "João | 100% +"
        val exact = source.copy(wikiId = "Q200")
        val response = result(listOf(row(labels = "Other|Jo%C3%A3o%20%7C%20100%25%20%2B", count = 2)))
        assertEquals(exact, resolveCreditIdentity(source, CreditKind.COMPANY, null, name) { response })
        assertEquals(source, resolveCreditIdentity(source, CreditKind.COMPANY, null, "João") { response })
        assertEquals(source, resolveCreditIdentity(source, CreditKind.COMPANY, null, "100% +") { response })
        val companyResponse = response.replace(""","mazeIds":{"value":"!"},"mazeCount":{"value":"1"}""", "")
        assertEquals(exact, resolveCreditIdentity(source, CreditKind.COMPANY, null, name) { companyResponse })
        assertEquals(exact, resolveCreditIdentity(source, CreditKind.COMPANY, null, "!") { result(listOf(row(labels = "%21"))) })
        assertEquals(source, resolveCreditIdentity(source, CreditKind.COMPANY, null, "!") { result(listOf(row(labels = "!", count = 0))) })
    }

    @Test
    fun groupedCountsAmbiguityAndMalformedEncodingStillFailClosed() = runTest {
        val name = "Actor"
        val bad = listOf(
            result(listOf(row(), row(subject = "Q201"))),
            result(listOf(row(), row(subject = null, title = "Q101", labels = "", count = 0))),
            result(listOf(row(), row(labels = "Other"))),
            result(listOf(row(labels = "Actor", count = 2))),
            result(listOf(row(labels = "Actor|Actor", count = 2))),
            result(listOf(row(labels = "Actor|!", count = 2))),
            result(listOf(row(labels = "Actor|%FF", count = 2))),
            result(listOf(row(labels = "Actor|%ZZ", count = 2))),
            result(listOf(row(labels = "Actor|Bad name", count = 2))),
            result(List(251) { row(subject = "Q${200+it}") }),
            result(listOf(row(mazeIds = "123", mazeCount = 2))),
            result(listOf("""{"title":{"value":"http://www.wikidata.org/entity/Q100"},"lookup":{"value":"tt1234567"},"subject":{"value":"http://www.wikidata.org/entity/Q200"},"label":{"value":"Actor"}}""")),
            result(listOf(row(), """{"title":{"value":"http://www.wikidata.org/entity/Q100"},"lookup":{"value":"tt1234567"},"subject":{"value":"http://www.wikidata.org/entity/Q201"},"label":{"value":"Actor"}}""")),
        )
        for (body in bad) {
            assertEquals(source, resolveCreditIdentity(source, CreditKind.PERSON, null, name) { body })
        }
    }

    @Test
    fun tvmazeAmbiguityRetainsExactWikiSubjectButNeverAGuessedSecondaryId() = runTest {
        val ambiguous = row(mazeIds = "123|456", mazeCount = 2)
        assertEquals(source.copy(wikiId = "Q200"), resolveCreditIdentity(source, CreditKind.PERSON, null, "Actor") {
            result(listOf(ambiguous))
        })
        assertEquals(source.copy(wikiId = "Q200", mazeId = 123), resolveCreditIdentity(source, CreditKind.PERSON, null, "Actor") {
            result(listOf(row(mazeIds = "123", mazeCount = 1)))
        })
    }
}
