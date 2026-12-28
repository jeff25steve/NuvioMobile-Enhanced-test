package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalRelatedIdentityTest {
    private val source = MetaDetails("tmdb:1396", "series", "Localized title", genres = listOf("Drama"))
    private val alias = MetaPreview("imdb:tt0903747", "series", "Original translated title", poster = "p", genres = listOf("Drama"))
    private val other = alias.copy(id = "tt5753856", name = "Dark")

    @Test
    fun verifiedMappedRequestExcludesSameTitleUnderDifferentNativeRouteAndName() {
        val verifiedImdbId = source.publicTitleId("tt0903747")
        val related = source.withLocalRelated(sequenceOf(alias, other), verifiedImdbId = verifiedImdbId)
        assertEquals(listOf(other), related.moreLikeThis)
        assertEquals(source.id, related.id)
    }

    @Test
    fun unverifiedOrInvalidIdentityDoesNotGuessAnExclusion() {
        assertEquals(listOf(alias, other), source.withLocalRelated(sequenceOf(alias, other)).moreLikeThis)
        assertEquals(listOf(alias, other), source.withLocalRelated(
            sequenceOf(alias, other), verifiedImdbId = "tt0903747:1:1",
        ).moreLikeThis)
    }

    @Test
    fun existingDirectImdbAliasAndCollectionExclusionsRemainStable() {
        val direct = source.copy(id = "tt0903747", collectionItems = listOf(other))
        assertEquals(emptyList(), direct.withLocalRelated(sequenceOf(alias, other)).moreLikeThis)
    }
}
