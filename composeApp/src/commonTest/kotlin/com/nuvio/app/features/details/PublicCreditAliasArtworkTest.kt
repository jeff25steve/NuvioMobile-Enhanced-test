package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicCreditAliasArtworkTest {
    private val id = "tt5753856"
    private val settings = TmdbSettings()
    private fun row(kind: String, label: String, entity: String, file: String, role: String = "") = """
        {"item":{"value":"Q1"},"kind":{"value":"$kind"},"entity":{"value":"http://www.wikidata.org/entity/$entity"},
        "entityLabel":{"value":"$label"},"picture":{"value":"https://commons.wikimedia.org/wiki/Special:FilePath/$file"},
        "character":{"value":"$role"}}
    """.trimIndent()
    private fun wiki(vararg rows: String) = """{"results":{"bindings":[${rows.joinToString(",")}]}}"""

    @Test fun exactKnownWikiIdentityRetainsProviderNameAndRecoversAliasedPortrait() {
        val original = MetaDetails(id,"series","Fixture",cast=listOf(MetaPerson("Provider Display",wikiId="Q12")))
        val pictures = mutableMapOf<Pair<String,String>,String>()
        val result = original.withWikiDetails(wiki(row("cast","Localized Alias","Q12","Actor_Portrait.jpg","Role")),id,settings,pictures)
        assertEquals(listOf(MetaPerson("Provider Display",role="Role",wikiId="Q12")),result.cast)
        assertEquals(mapOf(("cast" to "provider display") to "Actor Portrait.jpg"),pictures)
        assertEquals(mapOf(("cast" to "Provider Display") to "Actor Portrait.jpg"),result.missingPictures(settings,pictures))
    }

    @Test fun exactKnownCompanyAliasRecoversLogoWithoutDuplicateOrNameGuess() {
        val original = MetaDetails(id,"series","Fixture",productionCompanies=listOf(MetaCompany("Provider Studio",wikiId="Q30")))
        val pictures = mutableMapOf<Pair<String,String>,String>()
        val result = original.withWikiDetails(wiki(row("studio","Localized Studio","Q30","Studio_Logo.svg")),id,settings,pictures)
        assertEquals(original.productionCompanies,result.productionCompanies)
        assertEquals(mapOf(("studio" to "Provider Studio") to "Studio Logo.svg"),result.missingPictures(settings,pictures))
    }

    @Test fun explicitIdentityTakesPrecedenceOverSameNameAndNameOnlyAliasCannotClaimItAgain() {
        val first = MetaPerson("Provider Display",wikiId="Q12")
        val unrelated = MetaPerson("Returned Alias",wikiId="Q99")
        val source = MetaDetails(id,"series","Fixture",cast=listOf(first,unrelated))
        val data = wiki(row("cast","Returned Alias","Q12","Actor.jpg","Role"))
        val pictures = mutableMapOf<Pair<String,String>,String>()
        val result = source.withWikiDetails(data,id,settings,pictures)
        assertEquals(listOf(first.copy(role="Role"),unrelated),result.cast)
        assertEquals(mapOf(("cast" to "Provider Display") to "Actor.jpg"),result.missingPictures(settings,pictures))

        val unverified = MetaPerson("Returned Alias")
        val nameOnly = source.copy(cast=listOf(first,unverified))
        val result2 = nameOnly.withWikiDetails(data,id,settings,mutableMapOf())
        assertEquals(listOf(first.copy(role="Role"),unverified),result2.cast)
    }

    @Test fun ambiguousAliasesCannotClaimExistingNameOnlyCardsOrMultipleKnownPortraitTargets() {
        val data = wiki(row("cast","One","Q12","Actor.jpg"),row("cast","Two","Q12","Actor.jpg"))
        val source = MetaDetails(id,"series","Fixture",cast=listOf(MetaPerson("One"),MetaPerson("Two")))
        val pictures = mutableMapOf<Pair<String,String>,String>()
        assertEquals(source.cast,source.withWikiDetails(data,id,settings,pictures).cast)
        assertTrue(pictures.isEmpty())

        val duplicateKnown = source.copy(cast=listOf(MetaPerson("One",wikiId="Q12"),MetaPerson("Two",wikiId="Q12")))
        val pictures2 = mutableMapOf<Pair<String,String>,String>()
        val knownResult = duplicateKnown.withWikiDetails(wiki(row("cast","Third Alias","Q12","Actor.jpg")),id,settings,pictures2)
        assertEquals(duplicateKnown.cast,knownResult.cast)
        assertTrue(pictures2.isEmpty())

        val empty = source.copy(cast=emptyList())
        val result = empty.withWikiDetails(data,id,settings)
        assertEquals(listOf(MetaPerson("One",role="",wikiId="Q12")).map { it.name to it.wikiId },
            result.cast.map { it.name to it.wikiId })
    }

    @Test fun explicitTvmazePersonIdCanRetainDisplayAliasAndFillPhotoWithoutAppendingDuplicate() {
        val source = MetaDetails(id,"series","Fixture",cast=listOf(MetaPerson("Provider Display",mazeId=12)))
        val raw = """{"id":1,"externals":{"imdb":"$id"},"_embedded":{"cast":[
            {"person":{"id":12,"name":"Other Alias","image":{"medium":"https://static.tvmaze.com/uploads/actor.jpg"}},
             "character":{"name":"Role"}}]}}"""
        val result = source.withMazeDetails(raw,id,settings)
        assertEquals(listOf(MetaPerson("Provider Display",role="Role",photo="https://static.tvmaze.com/uploads/actor.jpg",mazeId=12)),result.cast)
    }
}
