package com.nuvio.app.features.details

import kotlin.test.*

class AddonCrewIdentityTest {
    private fun meta(fields: String): MetaDetails = MetaDetailsParser.parse(
        """{"meta":{"id":"tt0133093","type":"movie","name":"Fixture",$fields}}"""
    )

    @Test fun exactStructuredCrewIdentitiesAreNotLostWhenPreservingNames() {
        val result=meta(""""director":["Director"],"writer":["Writer"],
            "app_extras":{"directors":[{"name":"Director","tmdbId":123,"photo":"https://example.test/d.jpg"}],
            "writers":[{"name":"Writer","tmdbId":456,"photo":"https://example.test/w.jpg"}]}""")
        assertEquals(listOf("Director"),result.director)
        assertEquals(listOf("Writer"),result.writer)
        assertEquals(listOf(MetaPerson("Director",photo="https://example.test/d.jpg",tmdbId=123)), result.directorCredits)
        assertEquals(listOf(MetaPerson("Writer",photo="https://example.test/w.jpg",tmdbId=456)), result.writerCredits)
    }

    @Test fun ambiguousSameNameNeverReceivesAnotherPersonsIdentityOrPhoto() {
        val result=meta(""""app_extras":{"directors":[{"name":"Same","tmdbId":1,"photo":"https://example.test/1.jpg"},
            {"name":"same","tmdbId":2,"photo":"https://example.test/2.jpg"}],
            "writers":[{"name":"Writer","tmdbId":3,"photo":"https://example.test/a.jpg"},
            {"name":"writer","tmdbId":3,"photo":"https://example.test/b.jpg"}]}""")
        assertTrue(result.directorCredits.isEmpty())
        assertEquals(listOf(MetaPerson("Writer",tmdbId=3)),result.writerCredits)
        assertTrue(result.director.isNotEmpty())
    }

    @Test fun unverifiedIdsAndUnsafeArtworkAreNotPromotedToCrewNavigation() {
        val result=meta(""""app_extras":{"directors":[{"name":"No ID","id":123},{"name":"Invalid","tmdbId":0},
            {"name":"Valid","tmdbId":7,"photo":"http://example.test/unsafe.jpg"}],
            "writers":["Plain Writer"]}""")
        assertEquals(listOf("No ID","Invalid","Valid"),result.director)
        assertEquals(listOf(MetaPerson("Valid",tmdbId=7)),result.directorCredits)
        assertEquals(listOf("Plain Writer"),result.writer)
        assertTrue(result.writerCredits.isEmpty())
    }

    @Test fun conflictingTypedAliasesAndUnknownSameNameRowsAbstain() {
        val result=meta(""""app_extras":{"directors":[{"name":"Conflict","tmdbId":1,"tmdb_id":2},
            {"name":"Unknown","tmdbId":3},"unknown"],"writers":[{"name":"Writer","tmdbId":4,"tmdb_id":4}]}""")
        assertTrue(result.directorCredits.isEmpty())
        assertEquals(listOf(MetaPerson("Writer",tmdbId=4)),result.writerCredits)
    }

    @Test fun oversizedStructuredCreditsCannotAuthorizeAnIncompleteIdentityConsensus() {
        val row="""{"name":"Director","tmdbId":1}"""
        val rows=List(129){row}.joinToString(",","[","]")
        val result=meta(""""app_extras":{"directors":$rows}""")
        assertTrue(result.directorCredits.isEmpty())
        assertEquals(listOf("Director"),result.director)
    }

    @Test fun conflictingExplicitTopLevelIdentityBlocksNavigationButPlainMirrorDoesNot() {
        val result=meta(""""director":[{"name":"Director","tmdbId":2}],"writer":["Writer"],
            "app_extras":{"directors":[{"name":"Director","tmdbId":1}],"writers":[{"name":"Writer","tmdbId":3}]},
            "credits":{"crew":[{"name":"Writer","job":"Director","tmdbId":4}]}""")
        assertTrue(result.directorCredits.isEmpty())
        assertEquals(listOf(MetaPerson("Writer",tmdbId=3)),result.writerCredits)
        assertTrue(result.director.contains("Director"))
        val aliases=meta(""""director":[{"name":"Director","tmdbId":1,"tmdb_id":2}],
            "app_extras":{"directors":[{"name":"Director","tmdbId":1}]}""")
        assertTrue(aliases.directorCredits.isEmpty())

    }
}
