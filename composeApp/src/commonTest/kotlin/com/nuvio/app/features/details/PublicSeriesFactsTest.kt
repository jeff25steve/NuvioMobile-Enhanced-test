package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicSeriesFactsTest {
    private val id="tt0903747"
    private val series=MetaDetails(id,"series","Fixture",description=" ",status="",language=" ",runtime="",releaseInfo=" ")
    private val settings=TmdbSettings()
    private val show="""{"id":169,"externals":{"imdb":"tt0903747"},"summary":"<p>Series summary.</p>","status":"Ended","language":"English","premiered":"2008-01-20","ended":"2019-10-11","averageRuntime":60,"runtime":50,"genres":["Drama","Crime","Crime",true,123]}"""
    private val noEmbeds=settings.copy(useCredits=false,useSeasonPosters=false,useEpisodes=false,useEpisodeRatings=false,useNetworks=false,useArtwork=false,useProductions=false,useCollections=false,useMoreLikeThis=false)

    @Test fun exactShowFillsBlankFieldsAndPremiereWithoutInventingCanonicalEndDate() {
        val result=series.withMazeDetails(show,id,settings)
        assertEquals(series.copy(description="Series summary.",status="Ended",language="English",runtime="60 min",
            releaseInfo="2008",genres=listOf("Drama","Crime"),tvMazeShowId=169),result)
        assertNull(result.lastAirDate)
    }

    @Test fun detailsOnlyCanRecoverTypicalRuntimeAndPreservesLegacyBasicInfoGate() {
        val details=series.withMazeDetails(show,id,noEmbeds.copy(useBasicInfo=false))
        assertEquals(series.copy(status="Ended",language="English",runtime="60 min",tvMazeShowId=169),details)
        val basic=series.withMazeDetails(show,id,noEmbeds.copy(useDetails=false))
        assertEquals(series.copy(description="Series summary.",runtime="60 min",releaseInfo="2008",
            genres=listOf("Drama","Crime"),tvMazeShowId=169),basic)
        assertEquals("50 min",series.withMazeDetails(show.replace("\"averageRuntime\":60","\"averageRuntime\":null"),id,settings).runtime)
    }

    @Test fun existingFieldsAndMalformedProviderValuesRemainSafe() {
        val known=series.copy(status="Returning Series",language="French",description="Known",runtime="48m",
            releaseInfo="2008–2013",genres=listOf("Existing"),lastAirDate="2013-09-29")
        assertEquals(known,known.withMazeDetails(show,id,noEmbeds))
        val bad=show.replace("2008-01-20","2008-02-31").replace("\"averageRuntime\":60","\"averageRuntime\":999999").replace("\"runtime\":50","\"runtime\":0")
        val result=series.withMazeDetails(bad,id,noEmbeds)
        assertEquals(series.runtime,result.runtime)
        assertEquals(series.releaseInfo,result.releaseInfo)
        assertNull(result.lastAirDate)
        assertEquals(series,series.copy(imdbId="tt0000000").withMazeDetails(show,id,noEmbeds).copy(imdbId=null))
    }

    @Test fun malformedScalarShowTextDoesNotReplaceMissingFields() {
        val malformed = """{"id":169,"externals":{"imdb":"tt0903747"},"summary":42,"status":true,"language":123}"""
        assertEquals(series,series.withMazeDetails(malformed,id,noEmbeds))
    }

    @Test fun missingBlankShowFactsRequestExistingEndpointEvenWhenNoEmbedsNeeded() {
        assertEquals("",OpenMetadata.mazeQuery(series,noEmbeds))
        assertEquals("",OpenMetadata.mazeQuery(series,noEmbeds.copy(useBasicInfo=false)))
        val complete=series.copy(description="Known",status="Ended",language="English",runtime="60m",releaseInfo="2008",genres=listOf("Drama"))
        assertNull(OpenMetadata.mazeQuery(complete,noEmbeds))
        assertEquals("",OpenMetadata.mazeQuery(complete.copy(releaseInfo=" "),noEmbeds.copy(useDetails=false)))
        assertNull(OpenMetadata.mazeQuery(series,noEmbeds.copy(useBasicInfo=false,useDetails=false)))
    }

    @Test fun wikiLanguageAndCountryBlankGapsCanRecoverWithoutReplacingExisting() {
        val raw="""{"results":{"bindings":[
            {"item":{"value":"Q1"},"kind":{"value":"language"},"entityLabel":{"value":"English"}},
            {"item":{"value":"Q1"},"kind":{"value":"country"},"entityLabel":{"value":"United States"}}
        ]}}"""
        val result=series.copy(country=" ").withWikiDetails(raw,id,settings)
        assertEquals("English",result.language)
        assertEquals("United States",result.country)
        assertEquals("French",series.copy(language="French").withWikiDetails(raw,id,settings).language)
        assertEquals(series,series.withWikiDetails(raw,id,settings.copy(useDetails=false)))
    }
}
