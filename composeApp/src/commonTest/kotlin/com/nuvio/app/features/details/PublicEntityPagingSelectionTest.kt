package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.*
import kotlin.test.*

class PublicEntityPagingSelectionTest {
    @Test fun explicitPublicPagingAdmitsShortAndMissingTypedRailsButNotOrdinaryLocalOrCredentialRails() {
        val movie = MetaPreview("tt1000001","movie","Movie")
        val featured = TmdbEntityRail(TmdbEntityMediaType.MOVIE,TmdbEntityRailType.POPULAR,listOf(movie))
        val recent = TmdbEntityRail(TmdbEntityMediaType.MOVIE,TmdbEntityRailType.RECENT,listOf(movie))
        val data = TmdbEntityBrowseData(TmdbEntityHeader(0,TmdbEntityKind.COMPANY,"Studio",null,null,null,null),listOf(featured,recent))
        val catalogue = PublicEntityCatalogue(
            CreditSource(wikiId="Q42"),CreditKind.COMPANY,
            PublicCreditMedia.entries.associateWith { PublicEntityWindow.initial(PublicCreditPageInfo(PublicCreditPageCursor("2025","Q10"))) },
        )
        val paged = catalogue.featuredData(data)
        assertSame(featured,paged.rails.first())
        val movieRail=paged.rails.single{it.mediaType==TmdbEntityMediaType.MOVIE&&it.railType==TmdbEntityRailType.RECENT}
        val missing=paged.rails.single{it.mediaType==TmdbEntityMediaType.TV}
        assertTrue(missing.items.isEmpty()&&missing.hasMore)
        assertNull(findAdmittedEntityCreditRail(paged,movieRail.creditRailKey(),true,true))
        assertSame(movieRail,findAdmittedEntityCreditRail(paged,movieRail.creditRailKey(),true,true,true))
        assertSame(missing,findAdmittedEntityCreditRail(paged,missing.creditRailKey(),true,true,true))
        assertNull(findAdmittedEntityCreditRail(paged,missing.creditRailKey(),true,false,true))
        assertNull(findAdmittedEntityCreditRail(paged.copy(header=paged.header.copy(id=42)),movieRail.creditRailKey(),true,true,true))
        assertSame(movie,admitEntityCreditRailItem(paged,movieRail.creditRailKey(),movieRail,movie,true,true,true))
        assertNull(admitEntityCreditRailItem(paged,movieRail.creditRailKey(),movieRail,movie.copy(),true,true,true))
    }

    @Test fun repeatedOrWrongTypedProviderPageCannotReplaceCurrentWindowOrAdvance() {
        val after=PublicCreditPageCursor("2025","Q10")
        val initial=PublicEntityCatalogue(
            CreditSource(wikiId="Q42"),CreditKind.NETWORK,
            mapOf(PublicCreditMedia.SERIES to PublicEntityWindow.initial(PublicCreditPageInfo(after))),
        )
        val admitted=initial.begin(PublicCreditMedia.SERIES,PublicEntityPageAction.NEXT)!!
        val request=admitted.request!!
        val repeated=admitted.catalogue.finish(request,PublicCreditPage(PublicCredits(emptyList()),after))
        assertTrue(repeated.windows.getValue(PublicCreditMedia.SERIES).failed)
        val wrong=admitted.catalogue.finish(request,PublicCreditPage(PublicCredits(listOf(MetaPreview("tt1000001","movie","Wrong"))),null))
        assertTrue(wrong.windows.getValue(PublicCreditMedia.SERIES).failed)
        assertNull(wrong.windows.getValue(PublicCreditMedia.SERIES).items)
    }
}
