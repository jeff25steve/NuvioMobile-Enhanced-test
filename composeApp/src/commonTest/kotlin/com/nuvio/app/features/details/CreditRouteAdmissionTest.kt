package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.navigation.PersonDetailRoute
import com.nuvio.app.navigation.EntityBrowseRoute
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CreditRouteAdmissionTest {
    private fun access(key: String, current: () -> Boolean) = MetadataAccessOwner(key) { action ->
        if (current()) { action(); true } else false
    }

    @Test
    fun revokedOriginCannotBecomeReplacementRouteOwnerBeforeFirstComposition() {
        var current = true
        val first = access("first-private-account") { current }
        val source = CreditSource(wikiId = "Q42")
        val captured = assertNotNull(captureCreditRouteOrigin(first, { true }, 1L) { source })
        assertSame(source, captured.second)
        assertSame(first, captured.first.ownerIfCurrent())
        current = false
        val replacement = access("replacement") { true }
        val initial = initialCreditPageOwner(captured.first) { replacement }
        assertNull(initial.owner)
        assertTrue(initial.admitted)
        assertSame(initial, refreshCreditPageOwner(initial) { replacement })
        assertFalse(captured.first.toString().contains("first-private-account"))
    }

    @Test
    fun staleRouteOrOwnerAfterReadingCannotLaunchCreditPage() {
        var ownerCurrent = true
        var routeCurrent = true
        val owner = access("first") { ownerCurrent }
        var reads = 0
        assertNull(captureCreditRouteOrigin(owner, { false }, 1L) { reads++; "old" })
        assertEquals(0, reads)
        assertNull(captureCreditRouteOrigin(owner, { routeCurrent }, 1L) { routeCurrent = false; "old" })
        routeCurrent = true
        assertNull(captureCreditRouteOrigin(owner, { routeCurrent }, 1L) { ownerCurrent = false; "old" })
    }

    @Test
    fun currentDisplayedCreditMembershipIsRequiredEvenForExplicitIds() {
        val known = MetaPerson("Known", tmdbId = 42, wikiId = "Q42")
        val unknown = MetaPerson("Name-only")
        val studio = MetaCompany("Studio", tmdbId = 66)
        val network = MetaCompany("Network", wikiId = "Q99")
        val meta = MetaDetails("tt1234567", "movie", "Title", cast = listOf(known, unknown),
            productionCompanies = listOf(studio), networks = listOf(network))
        assertEquals("tt1234567", assertNotNull(meta.personCreditSourceForRoute("movie", "tt1234567", unknown)).titleId)
        assertNull(meta.personCreditSourceForRoute("movie", "tt1234567", MetaPerson("Retired", tmdbId = 99)))
        assertNull(meta.companyCreditSourceForRoute("movie", "tt1234567", studio, TmdbEntityKind.NETWORK))
        assertNull(meta.companyCreditSourceForRoute("movie", "tt1234567", MetaCompany("Retired", wikiId = "Q99"), TmdbEntityKind.NETWORK))
        // A displayed exact pinned cache can have a different routing alias. Its
        // explicit credit identity still works, but never invent the title origin.
        val explicit = assertNotNull(meta.personCreditSourceForRoute("movie", "tmdb:77", known))
        assertEquals("Q42", explicit.wikiId)
        assertNull(explicit.titleId)
        assertNull(meta.personCreditSourceForRoute("movie", "tmdb:77", unknown))
        val explicitNetwork = assertNotNull(meta.companyCreditSourceForRoute("movie", "tmdb:77", network, TmdbEntityKind.NETWORK))
        assertEquals("Q99", explicitNetwork.wikiId)
        assertNull(explicitNetwork.titleId)
    }
    @Test
    fun savedRoutesRecoverOnlyOriginalSameProcessAdmittedEpochWithoutOwnerIdentity() {
        var current = true
        var epoch = 0L
        val slot = MetadataOwnerSlot()
        val first = access("same-index-private-account-revision-one") { current }
        assertTrue(slot.admit(first) { epoch++ })
        val grant = assertNotNull(captureCreditRouteOrigin(first, { true }, epoch) { CreditSource(wikiId = "Q42") }).first
        val person = PersonDetailRoute(0, "Actor", creditSource = CreditSource(wikiId = "Q42"),
            creditRouteOwner = grant, creditRestoreWitness = grant.witness)
        val company = EntityBrowseRoute("company", 0, "Studio", creditRouteOwner = grant, creditRestoreWitness = grant.witness)
        val json = Json { encodeDefaults = true }
        val personPayload = json.encodeToString(person)
        val companyPayload = json.encodeToString(company)
        assertFalse(personPayload.contains("same-index-private-account"))
        assertFalse(personPayload.contains("creditRouteOwner"))
        assertFalse(companyPayload.contains("creditRouteOwner"))
        val restoredPerson = json.decodeFromString<PersonDetailRoute>(personPayload)
        val restoredCompany = json.decodeFromString<EntityBrowseRoute>(companyPayload)
        assertNull(restoredPerson.creditRouteOwner)
        assertNull(restoredCompany.creditRouteOwner)
        fun exact(expected: Long) = slot.currentIfValidWhen { epoch == expected }
        assertSame(first, restoredPerson.creditRestoreWitness?.restore(::exact)?.ownerIfCurrent())
        assertSame(first, restoredCompany.creditRestoreWitness?.restore(::exact)?.ownerIfCurrent())
        val restarted = CreditRouteRestoreWitness("different-process", epoch)
        assertNull(restarted.restore { error("must not inspect replacement process owner") })
        current = false
        val replacement = access("same-index-private-account-revision-two") { true }
        assertTrue(slot.admit(replacement) { epoch++ })
        assertNull(restoredPerson.creditRestoreWitness?.restore(::exact))
        assertNull(restoredCompany.creditRestoreWitness?.restore(::exact))
        assertNull(CreditRouteRestoreWitness.issue(0L))
    }

}
