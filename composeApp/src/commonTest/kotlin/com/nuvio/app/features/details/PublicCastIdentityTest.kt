package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicCastIdentityTest {
    private val base = MetaDetails("tt0903747","series","Synthetic")
    private val settings = TmdbSettings()
    private fun mazePerson(id:Int, role:String) =
        """{"person":{"id":$id,"name":"Alex","image":{"medium":"https://static.tvmaze.com/uploads/$id.jpg"}},"character":{"name":"$role"}}"""
    private fun maze(vararg people:String) =
        """{"id":169,"externals":{"imdb":"tt0903747"},"_embedded":{"cast":[${people.joinToString()}]}}"""
    private fun wikiPerson(id:String, role:String) =
        """{"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"cast"},"entity":{"value":"http://www.wikidata.org/entity/$id"},"entityLabel":{"value":"Alex"},"character":{"value":"$role"},"picture":{"value":"https://commons.wikimedia.org/wiki/Special:FilePath/Actor_$id.jpg"}}"""
    private fun wiki(vararg people:String) = """{"results":{"bindings":[${people.joinToString()}]}}"""

    @Test fun conflictingKnownMazeIdentityCannotBorrowAnotherPersonRoleOrPhoto() {
        val existing = MetaPerson("Alex", mazeId=1)
        val result = base.copy(cast=listOf(existing)).withMazeDetails(maze(mazePerson(2,"Wrong")),base.id,settings)
        assertEquals(listOf(existing),result.cast)
    }

    @Test fun exactIdentityFillsBlankRoleAndPhotoWithoutReplacingKnownIds() {
        val existing = MetaPerson("Alex", role=" ", photo="", mazeId=2, tmdbId=100)
        val result = base.copy(cast=listOf(existing)).withMazeDetails(maze(mazePerson(2,"Correct")),base.id,settings)
        assertEquals(listOf(existing.copy(role="Correct",photo="https://static.tvmaze.com/uploads/2.jpg")),result.cast)
    }

    @Test fun sharedNamesRequireExactIdentityWhenEitherSideIsAmbiguous() {
        val a = MetaPerson("Alex", mazeId=1)
        val b = MetaPerson("Alex", mazeId=2)
        val response = maze(mazePerson(1,"First"),mazePerson(2,"Second"))
        val result = base.copy(cast=listOf(a,b)).withMazeDetails(response,base.id,settings)
        assertEquals(listOf(a.copy(role="First",photo="https://static.tvmaze.com/uploads/1.jpg"),
            b.copy(role="Second",photo="https://static.tvmaze.com/uploads/2.jpg")),result.cast)
        val unknown = MetaPerson("Alex")
        assertEquals(listOf(unknown),base.copy(cast=listOf(unknown)).withMazeDetails(response,base.id,settings).cast)
    }

    @Test fun wikiIdentityConflictCannotBorrowRoleOrLicensedPortrait() {
        val existing = MetaPerson("Alex", wikiId="Q10")
        val pictures = mutableMapOf<Pair<String,String>,String>()
        val result = base.copy(cast=listOf(existing)).withWikiDetails(wiki(wikiPerson("Q11","Wrong")),base.id,settings,pictures)
        assertEquals(listOf(existing),result.cast)
        assertTrue(pictures.isEmpty())
        for (rows in listOf(listOf(wikiPerson("Q10","Correct"),wikiPerson("Q11","Wrong")), listOf(wikiPerson("Q11","Wrong"),wikiPerson("Q10","Correct")))) {
            pictures.clear()
            val exact = base.copy(cast=listOf(existing)).withWikiDetails(wiki(*rows.toTypedArray()),base.id,settings,pictures)
            assertEquals(listOf(existing.copy(role="Correct")),exact.cast)
            assertEquals("Actor Q10.jpg", pictures["cast" to "alex"])
        }
    }

    @Test fun ambiguousWikiNamesDoNotBorrowRoleAndUniqueProviderCanRecoverIdentity() {
        val unknown = MetaPerson("Alex")
        val ambiguous = base.copy(cast=listOf(unknown)).withWikiDetails(
            wiki(wikiPerson("Q10","First"),wikiPerson("Q11","Second")),base.id,settings)
        assertEquals(listOf(unknown),ambiguous.cast)
        val pictures = mutableMapOf<Pair<String,String>,String>()
        val unique = base.copy(cast=listOf(unknown.copy(role=" "))).withWikiDetails(wiki(wikiPerson("Q10","Correct")),base.id,settings,pictures)
        assertEquals(listOf(unknown.copy(role="Correct",wikiId="Q10")),unique.cast)
        assertEquals("Actor Q10.jpg",pictures["cast" to "alex"])
    }
}
