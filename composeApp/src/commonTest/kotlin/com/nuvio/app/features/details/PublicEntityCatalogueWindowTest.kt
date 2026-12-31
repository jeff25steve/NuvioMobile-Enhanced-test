package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.*

class PublicEntityCatalogueWindowTest {
    private val source=CreditSource(wikiId="Q42")
    private val a=PublicCreditPageCursor("2025","Q10")
    private val b=PublicCreditPageCursor("2024","Q20")
    private fun item(id:String,type:String="movie")=MetaPreview(id,type,id)
    private fun seed(next:PublicCreditPageCursor?=a)=PublicEntityCatalogue(
        source,CreditKind.COMPANY,PublicCreditMedia.entries.associateWith { PublicEntityWindow.initial(PublicCreditPageInfo(next)) },
    )

    @Test fun explicitNextPreviousAndFirstRetainOneWindowPerType() {
        var catalogue=seed()
        val first=assertNotNull(catalogue.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.NEXT))
        val request=assertNotNull(first.request)
        assertEquals(a,request.page.after)
        assertNull(first.catalogue.begin(PublicCreditMedia.SERIES,PublicEntityPageAction.NEXT))
        val one=item("tt0000001")
        catalogue=first.catalogue.finish(request,PublicCreditPage(PublicCredits(listOf(one)),b))
        assertSame(one,catalogue.windows.getValue(PublicCreditMedia.MOVIE).items!!.single())
        val second=assertNotNull(catalogue.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.NEXT))
        val two=item("tt0000002")
        catalogue=second.catalogue.finish(assertNotNull(second.request),PublicCreditPage(PublicCredits(listOf(two)),null))
        val window=catalogue.windows.getValue(PublicCreditMedia.MOVIE)
        assertEquals(listOf(two),window.items)
        assertFalse(window.canNext)
        assertEquals(listOf(a),window.history)
        assertTrue(window.canPrevious)
        val prev=assertNotNull(catalogue.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.PREVIOUS))
        assertEquals(a,prev.request!!.page.after)
        catalogue=prev.catalogue.finish(prev.request,PublicCreditPage(PublicCredits(listOf(one)),b))
        val initial=assertNotNull(catalogue.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.PREVIOUS))
        assertNull(initial.request)
        assertNull(initial.catalogue.windows.getValue(PublicCreditMedia.MOVIE).items)
        assertEquals(a,initial.catalogue.windows.getValue(PublicCreditMedia.MOVIE).nextCursor)
    }

    @Test fun failureAndCancellationPreserveCurrentWindowAndExactRetryCursor() {
        val starting=seed()
        val action=starting.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.NEXT)!!
        val request=action.request!!
        val failed=action.catalogue.finish(request,null)
        assertNull(failed.windows.getValue(PublicCreditMedia.MOVIE).items)
        assertTrue(failed.windows.getValue(PublicCreditMedia.MOVIE).failed)
        val retry=failed.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.RETRY)!!
        assertEquals(request.page,retry.request!!.page)
        assertSame(retry.catalogue,retry.catalogue.finish(request,PublicCreditPage(PublicCredits(),null)))
        val cancelled=retry.catalogue.cancel(retry.request)
        assertNull(cancelled.inFlight)
        assertFalse(cancelled.windows.getValue(PublicCreditMedia.MOVIE).failed)
        assertTrue(cancelled.windows.getValue(PublicCreditMedia.MOVIE).canNext)
    }

    @Test fun initialUnknownIsBrowseableButConfirmedExhaustionIsNot() {
        val unknown=PublicEntityWindow.initial(null)
        assertTrue(unknown.canNext)
        assertNull(unknown.nextCursor)
        assertFalse(unknown.exhausted)
        val known=PublicEntityWindow.initial(PublicCreditPageInfo(null))
        assertFalse(known.canNext)
        assertTrue(known.exhausted)
    }

    @Test fun boundedHistoryStillOffersExplicitFirstAndExactCurrentItemAdmission() {
        var catalogue=seed()
        var cursor=a
        repeat(140) { i ->
            val start=catalogue.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.NEXT)!!
            val request=start.request!!
            assertEquals(cursor,request.page.after)
            cursor=PublicCreditPageCursor("2024","Q${1000+i}")
            catalogue=start.catalogue.finish(request,PublicCreditPage(PublicCredits(listOf(item("tt${1000000+i}"))),cursor))
        }
        val window=catalogue.windows.getValue(PublicCreditMedia.MOVIE)
        assertTrue(window.history.size<=128)
        assertTrue(window.historyTruncated)
        val current=window.items!!.single()
        assertSame(current,admitPublicEntityWindowItem(window,window,current))
        assertNull(admitPublicEntityWindowItem(window,window,current.copy()))
        val first=catalogue.begin(PublicCreditMedia.MOVIE,PublicEntityPageAction.FIRST)!!
        assertNull(first.request)
        assertNull(first.catalogue.windows.getValue(PublicCreditMedia.MOVIE).items)
        assertNull(admitPublicEntityWindowItem(first.catalogue.windows.getValue(PublicCreditMedia.MOVIE),window,current))
    }
}
