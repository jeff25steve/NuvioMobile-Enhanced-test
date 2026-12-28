package com.nuvio.app.features.details

import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.tmdb.TmdbSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class CompletedMetadataGapsTest {
    private val preferred = MetaDetails(
        id = "tt0133093", type = "movie", name = "Preferred title", imdbId = "tt0133093",
        description = "Preferred description", defaultVideoId = "preferred-video",
        videos = listOf(MetaVideo("preferred-video", "Film", streams = listOf(
            StreamItem(url = "https://synthetic.invalid/preferred", addonName = "Preferred", addonId = "preferred"),
        ))),
    )
    private val settings = TmdbSettings()
    private val rich = MetaDetails(
        preferred.id, preferred.type, "Alternative title", imdbId = preferred.imdbId,
        poster = "https://synthetic.invalid/poster", background = "https://synthetic.invalid/backdrop",
        description = "Alternative description", releaseInfo = "1999", imdbRating = "8.7",
        genres = listOf("Action"), runtime = "136m", status = "Released", language = "English",
        country = "USA", director = listOf("Director"), cast = listOf(MetaPerson("Actor", tmdbId = 1)),
        productionCompanies = listOf(MetaCompany("Studio",tmdbId = 2)),
        networks = listOf(MetaCompany("Network",tmdbId = 3)),
        defaultVideoId = "alternative-video",
        videos = listOf(MetaVideo("alternative-video","Wrong",streams=listOf(
            StreamItem(url = "https://synthetic.invalid/other",addonName="Other",addonId="other"),
        ))),
        tvdbId = "other-id", hasScheduledVideos = true, website = "https://synthetic.invalid/site",
        lastAirDate = "2024-01-01",
    )

    @Test fun readyExactAlternativesFillPresentationOnlyAndNeverWaitForPending() = runTest {
        val pending = CompletableDeferred<MetaDetails?>()
        val ready = CompletableDeferred<MetaDetails?>(rich)
        val task = async(start=CoroutineStart.UNDISPATCHED) {
            mergeCompletedPresentationGaps(preferred,listOf(pending,ready),settings)
        }
        assertTrue(task.isCompleted)
        val result = task.await()
        assertFalse(pending.isCompleted)
        assertEquals(preferred.copy(
            poster=rich.poster, background=rich.background, releaseInfo=rich.releaseInfo, imdbRating=rich.imdbRating,
            genres=rich.genres, runtime=rich.runtime, status=rich.status, language=rich.language, country=rich.country,
            director=rich.director, cast=rich.cast, productionCompanies=rich.productionCompanies, networks=rich.networks,
        ),result)
        pending.cancel()
    }

    @Test fun manifestPriorityNotCompletionOrderDeterminesEachMissingField() = runTest {
        val first=CompletableDeferred<MetaDetails?>()
        val second=CompletableDeferred<MetaDetails?>()
        second.complete(rich.copy(poster="https://synthetic.invalid/second",runtime="140m"))
        first.complete(rich.copy(poster="https://synthetic.invalid/first",runtime=null))
        val result=mergeCompletedPresentationGaps(preferred,listOf(first,second),settings)
        assertEquals("https://synthetic.invalid/first",result.poster)
        assertEquals("140m",result.runtime)
        assertEquals(preferred.description,result.description)
    }

    @Test fun mismatchedTitleTypeOrKnownSecondaryIdentityNeverSuppliesFields() = runTest {
        val alternatives=listOf(
            rich.copy(id="tt0000000",tvdbId="known"),
            rich.copy(type="series",tvdbId="known"),
            rich.copy(imdbId="tt0000000",tvdbId="known"),
            rich.copy(tvdbId="different"),
        ).map{CompletableDeferred<MetaDetails?>(it)}
        val base=preferred.copy(tvdbId="known")
        assertSame(base,mergeCompletedPresentationGaps(base,alternatives,settings))
        val noImdb=preferred.copy(imdbId=null)
        assertSame(noImdb,mergeCompletedPresentationGaps(noImdb,listOf(CompletableDeferred(rich.copy(imdbId="tt0000000"))),settings))
        val alias=preferred.copy(imdbId="imdb:tt0133093")
        assertEquals(rich.poster, mergeCompletedPresentationGaps(alias,listOf(CompletableDeferred(rich)),settings).poster)
    }

    @Test fun fieldSettingsAndExistingProviderValuesStayAuthoritative() = runTest {
        val ready=listOf(CompletableDeferred<MetaDetails?>(rich))
        val disabled=TmdbSettings(enabled=false)
        assertSame(preferred,mergeCompletedPresentationGaps(preferred,ready,disabled))
        val basicOnly=settings.copy(useArtwork=false,useDetails=false,useCredits=false,useProductions=false,useNetworks=false)
        val result=mergeCompletedPresentationGaps(preferred,ready,basicOnly)
        assertEquals(preferred.copy(releaseInfo=rich.releaseInfo,imdbRating=rich.imdbRating,genres=rich.genres),result)
        val complete=preferred.copy(poster="provider",runtime="100m",imdbRating="9.0",cast=listOf(MetaPerson("Existing")))
        val enriched=mergeCompletedPresentationGaps(complete,ready,settings)
        assertEquals(complete.poster,enriched.poster)
        assertEquals(complete.runtime,enriched.runtime)
        assertEquals(complete.imdbRating,enriched.imdbRating)
        assertEquals(complete.cast,enriched.cast)
    }

    @Test fun failedOrRetiredWorkCannotContributeAndPublicAdditionsStayBounded() = runTest {
        val cancelled=CompletableDeferred<MetaDetails?>().also { it.cancel() }
        val failed=CompletableDeferred<MetaDetails?>().also { it.completeExceptionally(IllegalStateException("synthetic")) }
        val ready=CompletableDeferred<MetaDetails?>(rich.copy(imdbRating="not a rating",
            cast=List(60){MetaPerson("Actor $it")},productionCompanies=List(30){MetaCompany("Studio $it")},
            networks=List(30){MetaCompany("Network $it")}))
        assertSame(preferred,mergeCompletedPresentationGaps(preferred,listOf(cancelled,failed,ready),settings){false})
        val result=mergeCompletedPresentationGaps(preferred,listOf(cancelled,failed,ready),settings)
        assertEquals(40,result.cast.size)
        assertEquals(12,result.productionCompanies.size)
        assertEquals(12,result.networks.size)
        assertNull(result.imdbRating)
        var checks=0
        assertSame(preferred,mergeCompletedPresentationGaps(preferred,listOf(ready),settings){++checks<3})
    }
    @Test fun alternateArtworkAndTrailersReuseOnlyValidSupportedUrls() = runTest {
        val youtube=MetaTrailer("ABCDEFGHIJK","ABCDEFGHIJK","Teaser","YouTube")
        val direct=MetaTrailer("direct","direct","Trailer","Direct",url="https://synthetic.invalid/trailer.mp4")
        val malformed=listOf(
            MetaTrailer("bad","not-video!","Bad","YouTube"),
            MetaTrailer("file","file","Bad","Direct",url="file:///private/trailer"),
            MetaTrailer("unknown","ABCDEFGHIJK","Bad","Unknown"),
        )
        val alternate=rich.copy(
            poster="file:///private/poster",
            background="https://user:password@synthetic.invalid/background",
            logo="https://synthetic.invalid/logo",
            cast=listOf(MetaPerson("Actor",photo="content://private/photo")),
            productionCompanies=listOf(MetaCompany("Studio",logo="http://synthetic.invalid/logo")),
            trailers=malformed + listOf(youtube,direct),
        )
        val ready=listOf(CompletableDeferred<MetaDetails?>(alternate))
        val result=mergeCompletedPresentationGaps(preferred,ready,settings)
        assertNull(result.poster)
        assertNull(result.background)
        assertEquals(alternate.logo,result.logo)
        assertNull(result.cast.single().photo)
        assertNull(result.productionCompanies.single().logo)
        assertEquals(listOf(youtube,direct),result.trailers)
        assertTrue(mergeCompletedPresentationGaps(preferred,ready,settings.copy(useTrailers=false)).trailers.isEmpty())
        val existing=preferred.copy(trailers=listOf(youtube))
        assertEquals(existing.trailers,mergeCompletedPresentationGaps(existing,ready,settings).trailers)
    }

    @Test fun opaqueSameRouteRequiresCommonCanonicalExternalIdentity() = runTest {
        val opaque=preferred.copy(id="addon:123",imdbId=null,tvdbId=null)
        val unproven=rich.copy(id=opaque.id,imdbId=null,tvdbId=null)
        assertSame(opaque,mergeCompletedPresentationGaps(opaque,listOf(CompletableDeferred(unproven)),settings))
        val oneHint=unproven.copy(imdbId="tt0133093")
        assertSame(opaque,mergeCompletedPresentationGaps(opaque,listOf(CompletableDeferred(oneHint)),settings))
        val both=opaque.copy(imdbId="imdb:tt0133093")
        assertEquals(rich.poster,mergeCompletedPresentationGaps(both,listOf(CompletableDeferred(oneHint)),settings).poster)
        val native=opaque.copy(id="tmdb:603")
        assertEquals(rich.poster,mergeCompletedPresentationGaps(native,listOf(CompletableDeferred(unproven.copy(id=native.id))),settings).poster)
        val numeric=opaque.copy(id="603")
        assertSame(numeric,mergeCompletedPresentationGaps(numeric,listOf(CompletableDeferred(unproven.copy(id=numeric.id))),settings))
        val series=opaque.copy(type="series",tvdbId="81189")
        val verifiedSeries=unproven.copy(type="series",tvdbId="tvdb:81189")
        assertEquals(rich.poster,mergeCompletedPresentationGaps(series,listOf(CompletableDeferred(verifiedSeries)),settings).poster)
    }

}
