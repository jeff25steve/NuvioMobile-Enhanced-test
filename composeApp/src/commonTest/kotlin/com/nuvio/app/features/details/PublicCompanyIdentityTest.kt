package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicCompanyIdentityTest {
    private val movie=MetaDetails("tt0133093","movie","Synthetic")
    private val settings=TmdbSettings()
    private fun row(kind:String,name:String,id:String) =
        """{"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"$kind"},"entity":{"value":"http://www.wikidata.org/entity/$id"},"entityLabel":{"value":"$name"},"picture":{"value":"https://commons.wikimedia.org/wiki/Special:FilePath/Logo_$id.jpg"}}"""
    private fun body(vararg rows:String) = """{"results":{"bindings":[${rows.joinToString()}]}}"""

    @Test fun existingProviderCompanyDoesNotSuppressVerifiedAdditionalCompanies() {
        val existing = MetaCompany("Studio One", logo="https://existing.example/logo",wikiId="Q10")
        val raw = body(row("studio","Studio One","Q10"),row("studio","Studio Two","Q20"),row("studio","Alias One","Q10"),
            row("studio","Ambiguous","Q30"),row("studio","Ambiguous","Q31"))
        val result = movie.copy(productionCompanies=listOf(existing)).withWikiDetails(raw,movie.id,settings)
        assertEquals(listOf(existing,MetaCompany("Studio Two",wikiId="Q20")),result.productionCompanies)
    }

    @Test fun networkUnionFillsIdentityAndKeepsProviderOrderButNotConflicts() {
        val first = MetaCompany("Network One",tmdbId=100)
        val second = MetaCompany("Network Two",wikiId="Q20")
        val raw = body(row("network","Network One","Q10"),row("network","Network Two","Q21"),row("network","Network Three","Q30"))
        val pictures = mutableMapOf<Pair<String,String>,String>()
        val result = movie.copy(type="series",networks=listOf(first,second)).withWikiDetails(raw,movie.id,settings,pictures)
        assertEquals(listOf(first.copy(wikiId="Q10"),second,MetaCompany("Network Three",wikiId="Q30")),result.networks)
        assertFalse(("network" to "network two") in pictures)
        assertEquals("Logo Q10.jpg", pictures["network" to "network one"])
    }

    @Test fun ambiguousExistingNameDoesNotAcquireOneIdentityOrLogo() {
        val a = MetaCompany("Studio",tmdbId=1)
        val b = MetaCompany("Studio",tmdbId=2)
        val pictures = mutableMapOf<Pair<String,String>,String>()
        val result = movie.copy(productionCompanies=listOf(a,b)).withWikiDetails(
            body(row("studio","Studio","Q10")),movie.id,settings,pictures)
        assertEquals(listOf(a,b),result.productionCompanies)
        assertTrue(pictures.isEmpty())
    }

    @Test fun unionIsBoundedWithoutTruncatingExistingProviderItemsOrIgnoringOptOut() {
        val rows=(1..30).map { row("studio","Company $it","Q$it") }.toTypedArray()
        val known=MetaCompany("Existing",wikiId="Q100")
        val withExisting=movie.copy(productionCompanies=listOf(known))
        val filled=withExisting.withWikiDetails(body(*rows),movie.id,settings)
        assertEquals(12,filled.productionCompanies.size)
        assertEquals(known,filled.productionCompanies.first())
        val many=movie.copy(productionCompanies=(101..115).map { MetaCompany("Existing $it",wikiId="Q$it") })
        assertEquals(many,many.withWikiDetails(body(*rows),movie.id,settings))
        assertEquals(withExisting,withExisting.withWikiDetails(body(*rows),movie.id,settings.copy(useProductions=false)))
    }
}
