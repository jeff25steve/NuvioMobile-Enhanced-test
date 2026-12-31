package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbEntityKind
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class PublicCreditIdentityTest {
    private val source = CreditSource(
        artwork = "https://example.test/private-art",
        role = "private-role",
        titleId = "tt1234567",
        titleType = "series",
        titleName = "private-title",
        titlePoster = "private-poster",
    )

    @Test
    fun exactProviderPropertiesDoNotUseTitleOrPersonNames() {
        for ((kind, property) in listOf(
            CreditKind.PERSON to "P4985", CreditKind.COMPANY to "P11806", CreditKind.NETWORK to "P13128",
        )) {
            val request = assertNotNull(creditIdentityRequest(source, kind, 42))
            assertTrue(request.query.contains("wdt:$property"))
            assertTrue(request.query.contains("VALUES ?lookup { \"42\" }"))
            assertFalse(request.query.contains("private-"))
            assertFalse(request.query.contains("tt1234567"))
            assertTrue(request.query.contains("LIMIT 2"))
        }
        assertNull(creditIdentityRequest(source, CreditKind.PERSON, 0))
        assertNull(creditIdentityRequest(source, CreditKind.COMPANY, -1))
    }

    @Test
    fun existingTvmazePersonMapsByExactTvmazeIdBeforeTmdbHint() = runTest {
        val original = source.copy(mazeId = 123)
        val resolved = resolveCreditIdentity(original, CreditKind.PERSON, 42) { query ->
            assertTrue(query.contains("wdt:P11449"))
            assertFalse(query.contains("wdt:P4985"))
            result(row("Q100", lookup = "123", maze = "123"))
        }
        assertEquals(original.copy(wikiId = "Q100"), resolved)
    }

    @Test
    fun tmdbPersonCompanyAndNetworkResolveOnlyMatchingExactIdentity() = runTest {
        for (kind in CreditKind.entries) {
            val resolved = resolveCreditIdentity(source, kind, 42) { result(row("Q100", lookup = "42", maze = "123")) }
            assertEquals(source.copy(wikiId = "Q100", mazeId = if (kind == CreditKind.PERSON) 123 else null), resolved)
        }
    }

    @Test
    fun knownWikiPersonCanDiscoverTvmazeIdButKnownIdentityNeedsNoRequest() = runTest {
        val original = source.copy(wikiId = "Q100")
        assertEquals(original.copy(mazeId = 123), resolveCreditIdentity(original, CreditKind.PERSON, 42) {
            assertTrue(it.contains("VALUES ?subject { wd:Q100 }"))
            result(row("Q100", maze = "123"))
        })
        assertEquals(original, resolveCreditIdentity(original, CreditKind.COMPANY, 42) { error("must not query") })
        val both = original.copy(mazeId = 123)
        assertEquals(both, resolveCreditIdentity(both, CreditKind.PERSON, 42) { error("must not query") })
    }

    @Test
    fun ambiguousSubjectOrWrongResponseIdentifierCannotSelectPerson() = runTest {
        for (body in listOf(
            result(row("Q100", lookup = "42"), row("Q101", lookup = "42")),
            result(row("Q100", lookup = "41")),
            result(row("not-a-qid", lookup = "42")),
            """{"results":{"bindings":[{"subject":{"value":"https://other.example/entity/Q100"},"lookup":{"value":"42"}}]}}""",
            "not-json",
        )) {
            assertEquals(source, resolveCreditIdentity(source, CreditKind.PERSON, 42) { body })
        }
        val original = source.copy(wikiId = "Q100")
        assertEquals(original, resolveCreditIdentity(original, CreditKind.PERSON, 42) {
            result(row("Q101", maze = "123"))
        })
    }

    @Test
    fun ambiguousMazeClaimKeepsConfirmedWikiIdentityWithoutGuessing() = runTest {
        assertEquals(source.copy(wikiId = "Q100"), resolveCreditIdentity(source, CreditKind.PERSON, 42) {
            result(row("Q100", lookup = "42", maze = "123"), row("Q100", lookup = "42", maze = "456"))
        })
    }

    @Test
    fun cancellationPropagatesWithoutReturningAStaleIdentity() = runTest {
        assertFailsWith<CancellationException> {
            resolveCreditIdentity(source, CreditKind.PERSON, 42) { throw CancellationException() }
        }
    }

    @Test
    fun nameOnlyCompanyUsesExactOriginTitleAndRelationButNeverTransmitsName() = runTest {
        val name = "Studio Exact"
        val resolved = resolveCreditIdentity(source, CreditKind.COMPANY, null, name, "ga-IE") { query ->
            assertTrue(query.contains("wdt:P345"))
            assertTrue(query.contains("wdt:P272"))
            assertTrue(query.contains("tt1234567"))
            assertTrue(query.contains("LANGMATCHES(LANG(?label), \"ga\")"))
            assertFalse(query.contains(name))
            assertFalse(query.contains(source.titleName!!))
            result(
                titleRow("Q100", "Q200", "Studio Exact"),
                titleRow("Q100", "Q201", "Other Studio"),
            )
        }
        assertEquals(source.copy(wikiId = "Q200"), resolved)
    }

    @Test
    fun exactOriginTmdbTypeControlsLookupAndCastOrNetworkRelation() = runTest {
        val tv = source.copy(titleId = "tmdb:77")
        val network = resolveCreditIdentity(tv, CreditKind.NETWORK, null, "Channel") { query ->
            assertTrue(query.contains("wdt:P4983"))
            assertTrue(query.contains("wdt:P449"))
            assertFalse(query.contains("Channel"))
            result(titleRow("Q100", "Q201", "Channel", lookup = "77"))
        }
        assertEquals(tv.copy(wikiId = "Q201"), network)
        val actor = resolveCreditIdentity(source, CreditKind.PERSON, null, "Actor") { query ->
            assertTrue(query.contains("wdt:P161"))
            assertFalse(query.contains("wdt:P57"))
            assertFalse(query.contains("wdt:P58"))
            result(titleRow("Q100", "Q200", "Actor", maze = "123"))
        }
        assertEquals(source.copy(wikiId = "Q200", mazeId = 123), actor)
        assertNull(creditIdentityRequest(source.copy(titleId = "private:addon"), CreditKind.PERSON, null, "Actor"))
        assertNull(creditIdentityRequest(source.copy(titleId = "tt1234567:1:2"), CreditKind.PERSON, null, "Actor"))
        val imdbAlias = assertNotNull(creditIdentityRequest(source.copy(titleId = "imdb:tt1234567"), CreditKind.PERSON, null, "Actor"))
        assertEquals("tt1234567", imdbAlias.expectedLookup)
        val tvdbOrigin = assertNotNull(creditIdentityRequest(source.copy(titleId = "tvdb:79488"), CreditKind.PERSON, null, "Actor"))
        assertTrue(tvdbOrigin.query.contains("wdt:P4835"))
        assertEquals("79488", tvdbOrigin.expectedLookup)
        assertNull(creditIdentityRequest(source.copy(titleId = "tvdb:79488", titleType = "movie"), CreditKind.PERSON, null, "Actor"))
        assertNull(creditIdentityRequest(source.copy(titleType = "other"), CreditKind.PERSON, null, "Actor"))
    }

    @Test
    fun nameOnlyCastCannotResolveSameNameDirectorOrWriter() = runTest {
        val noActor = resolveCreditIdentity(source, CreditKind.PERSON, null, "Same Name") { query ->
            // The public fixture has only a matching director, no matching cast relationship.
            if (query.contains("wdt:P57") || query.contains("wdt:P58")) {
                result(titleRow("Q100", "Q200", "Same Name"))
            } else result()
        }
        assertEquals(source, noActor)
        // An explicitly known person ID can still identify a crew member without name matching.
        assertEquals(source.copy(wikiId = "Q200"), resolveCreditIdentity(source, CreditKind.PERSON, 42, "Same Name") {
            result(row("Q200", lookup = "42"))
        })
    }

    @Test
    fun originRelationAmbiguityAndTruncationFailClosed() = runTest {
        val name = "Studio"
        for (body in listOf(
            result(titleRow("Q100", "Q200", name), titleRow("Q100", "Q201", name)),
            result(titleRow("Q100", "Q200", name), titleRow("Q101", "Q200", name)),
            result(titleRow("Q100", "Q200", name, lookup = "tt7654321")),
            result(*Array(251) { titleRow("Q100", "Q200", name) }),
            result(titleRow("Q100", "Q200", "Another label")),
        )) {
            assertEquals(source, resolveCreditIdentity(source, CreditKind.COMPANY, null, name) { body })
        }
        val request = assertNotNull(creditIdentityRequest(source, CreditKind.COMPANY, null, "Private Studio"))
        assertFalse(request.toString().contains("Private Studio"))
    }

    @Test
    fun repeatedAliasesForOneConfirmedWorkDoNotCreateFalseAmbiguity() = runTest {
        val resolved = resolveCreditIdentity(source, CreditKind.PERSON, null, "Actor") {
            result(
                titleRow("Q100", "Q200", "Actor", maze = "123", aliases = listOf(" Alternate name ")),
            )
        }
        assertEquals(source.copy(wikiId = "Q200", mazeId = 123), resolved)
    }

    @Test
    fun clickedOriginUsesExactRouteAndNeverAnotherTitleSharingCredit() = runTest {
        val person = MetaPerson("Actor", mazeId = 123)
        val company = MetaCompany("Studio")
        val network = MetaCompany("Channel")
        val meta = MetaDetails(
            "tt1234567", "series", "Title", cast = listOf(person),
            productionCompanies = listOf(company), networks = listOf(network),
        )
        val another = meta.copy(id = "tt7654321")
        assertNull(another.personCreditOrigin("series", "tt1234567", person))
        assertNull(another.companyCreditOrigin("series", "tt1234567", company, TmdbEntityKind.COMPANY))
        assertNull(meta.companyCreditOrigin("series", "tt1234567", company, TmdbEntityKind.NETWORK))
        assertNull(meta.personCreditOrigin("movie", "tt1234567", person))

        val actorOrigin = assertNotNull(meta.personCreditOrigin("series", "tt1234567", person))
        val actorSource = actorOrigin.creditSource(person.wikiId, person.mazeId, person.photo, person.role)
        assertEquals("tt1234567", actorSource.titleId)
        assertEquals(actorSource.copy(wikiId = "Q200"), resolveCreditIdentity(actorSource, CreditKind.PERSON, null, person.name) {
            result(row("Q200", lookup = "123", maze = "123"))
        })

        val companyOrigin = assertNotNull(meta.companyCreditOrigin("series", "tt1234567", company, TmdbEntityKind.COMPANY))
        val companySource = companyOrigin.creditSource(company.wikiId, null, company.logo)
        assertEquals(companySource.copy(wikiId = "Q201"), resolveCreditIdentity(companySource, CreditKind.COMPANY, null, company.name) {
            assertFalse(it.contains(company.name))
            result(titleRow("Q100", "Q201", "Studio"))
        })
    }

    @Test
    fun customAddonRouteUsesVerifiedPublicAliasWithoutChangingCardIdentity() = runTest {
        val company = MetaCompany("Studio")
        val meta = MetaDetails(
            "addon:custom-title", "series", "Title", imdbId = "tt1234567",
            productionCompanies = listOf(company),
        )
        val clicked = assertNotNull(meta.companyCreditOrigin("series", "addon:custom-title", company, TmdbEntityKind.COMPANY))
            .creditSource(company.wikiId, null, company.logo)
        assertEquals("addon:custom-title", clicked.titleId)
        assertEquals("tt1234567", clicked.verifiedOriginImdbId)
        val resolved = resolveCreditIdentity(clicked, CreditKind.COMPANY, null, company.name) { query ->
            assertTrue(query.contains("wdt:P345"))
            assertTrue(query.contains("tt1234567"))
            assertFalse(query.contains("addon:custom-title"))
            assertFalse(query.contains(company.name))
            result(titleRow("Q100", "Q200", "Studio"))
        }
        assertEquals(clicked.copy(wikiId = "Q200"), resolved)
        assertEquals("addon:custom-title", resolved.titleId)
    }

    @Test
    fun contradictoryOrMalformedAliasCannotOverrideCanonicalOrigin() {
        assertNull(creditIdentityRequest(source.copy(verifiedOriginImdbId = "tt7654321"), CreditKind.PERSON, null, "Actor"))
        assertNull(creditIdentityRequest(source.copy(titleId = "addon:a", verifiedOriginImdbId = "tt1234567:1"), CreditKind.PERSON, null, "Actor"))
        for (malformed in listOf("imdb:tt1234567:1", "tmdb:77:1:2", "tvdb:7:1:2", "tt1234567:1:2", "IMDB:tt7654321", "tmdb")) {
            assertNull(creditIdentityRequest(source.copy(titleId = malformed, verifiedOriginImdbId = "tt1234567"), CreditKind.PERSON, null, "Actor"))
        }
        assertNull(creditIdentityRequest(
            source.copy(titleId = "tvdb:7", titleType = "movie", verifiedOriginImdbId = "tt1234567"), CreditKind.PERSON, null, "Actor",
        ))
        val uppercaseNamespace = assertNotNull(creditIdentityRequest(
            source.copy(titleId = "IMDB:tt1234567", verifiedOriginImdbId = "tt1234567"), CreditKind.PERSON, null, "Actor",
        ))
        assertEquals("tt1234567", uppercaseNamespace.expectedLookup)
        val native = assertNotNull(creditIdentityRequest(
            source.copy(titleId = "tmdb:77", verifiedOriginImdbId = "tt1234567"), CreditKind.NETWORK, null, "Channel",
        ))
        assertTrue(native.query.contains("wdt:P4983"))
        assertFalse(native.query.contains("tt1234567"))
        val conflicting = MetaDetails("tt1234567", "series", "Title", imdbId = "tt7654321")
        assertNull(conflicting.creditSource(null, null, null).verifiedOriginImdbId)
    }

    @Test
    fun legacySerializedCreditSourceRetainsOriginalRouteWithAbsentAlias() {
        val old = Json.decodeFromString<CreditSource>("""{"titleId":"addon:legacy","titleType":"series"}""")
        assertEquals("addon:legacy", old.titleId)
        assertNull(old.verifiedOriginImdbId)
    }

    private fun titleRow(
        title: String, subject: String, label: String, lookup: String = "tt1234567", maze: String? = null,
        aliases: List<String> = emptyList(),
    ): String = buildString {
        val labels = (listOf(label) + aliases).distinct()
        val packed = labels.joinToString("|") { it.encodedGroupFixture() }
        append("""{"title":{"value":"http://www.wikidata.org/entity/$title"},"subject":{"value":"http://www.wikidata.org/entity/$subject"},"labels":{"value":"$packed"},"labelCount":{"value":"${labels.size}"},"lookup":{"value":"$lookup"}""")
        append(""","mazeIds":{"value":"${maze?.encodedGroupFixture() ?: "!"}"},"mazeCount":{"value":"1"}}""")
    }

    private fun String.encodedGroupFixture(): String = buildString {
        val hex = "0123456789ABCDEF"
        for (byte in this@encodedGroupFixture.encodeToByteArray()) {
            val value = byte.toInt() and 0xff
            val c = value.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-._~") append(c)
            else { append('%'); append(hex[value shr 4]); append(hex[value and 15]) }
        }
    }

    private fun row(subject: String, lookup: String? = null, maze: String? = null): String = buildString {
        append("""{"subject":{"value":"http://www.wikidata.org/entity/$subject"}""")
        lookup?.let { append(""","lookup":{"value":"$it"}""") }
        maze?.let { append(""","maze":{"value":"$it"}""") }
        append("}")
    }
    private fun result(vararg rows: String) = """{"results":{"bindings":[${rows.joinToString(",")}]}}"""
}
