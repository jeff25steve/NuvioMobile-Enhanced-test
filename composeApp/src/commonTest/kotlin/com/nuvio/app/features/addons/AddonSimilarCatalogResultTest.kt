package com.nuvio.app.features.addons

import kotlin.test.*

class AddonSimilarCatalogResultTest {
    private val manifest = AddonManifest(
        "fixture","Fixture","","1",
        resources=listOf(AddonResource("catalog",listOf("movie","series")),
            AddonResource("meta",listOf("movie"),listOf("tt"))),
        types=listOf("movie","series"),transportUrl="https://example.test/manifest.json",
    )
    private fun parse(payload:String, type:String="movie") = parseAddonSimilarCatalog(
        payload,type,setOf("tmdb:603","tt0133093"),manifest
    )

    @Test fun exactSelfAliasesExcludedButMixedTypedCreditsRemainInProviderOrder() {
        val result=parse("""{"metas":[
            {"id":"tmdb:603","type":"movie","name":"Self"},
            {"id":"tt0133093","type":"movie","name":"Self alias"},
            {"id":"tt0133093","type":"series","name":"Wrong-type self alias"},
            {"id":"tmdb:603","type":"series","name":"Different series"},
            {"id":"tt0000001","type":"movie","name":"Movie"},
            {"id":"tvdb:169","type":"series","name":"Series"},
            {"id":"tt0000001","type":"movie","name":"Duplicate"},
            {"id":"opaque:1","type":"movie","name":"Unsupported"},
            {"id":"tmdb:603:1:2","type":"series","name":"Episode"},
            {"id":"tt0000002","type":"other","name":"Other"}
        ]}""")
        assertEquals(listOf("series:tmdb:603","movie:tt0000001","series:tvdb:169"),result.map{"${it.type}:${it.id}"})
    }

    @Test fun onlySafeDeclaredProviderPinsAndArtworkArePreserved() {
        val result=parse("""{"metas":[
            {"id":"tt0000001","type":"movie","name":"Movie","poster":"https://example.test/poster.png?size=large",
                "background":"http://example.test/back.jpg","logo":"https://user@example.test/logo.png"},
            {"id":"tvdb:169","type":"series","name":"Series","poster":"https://example%2f.invalid/p.jpg",
                "background":"https://example.test/back.jpg"}
        ]}""")
        assertEquals(2,result.size)
        val key=manifest.voiceSearchProviderKey()
        assertTrue(result.all{it.catalogMetaProviderKey==key})
        assertEquals(key,result.first().preferredMetaProviderKey)
        assertNull(result.last().preferredMetaProviderKey)
        assertEquals("https://example.test/poster.png?size=large",result.first().poster)
        assertNull(result.first().banner)
        assertNull(result.first().logo)
        assertNull(result.last().poster)
        assertEquals("https://example.test/back.jpg",result.last().banner)
    }

    @Test fun invalidRequestTypeAndLongDisplayValuesAreRejected() {
        assertTrue(parse("""{"metas":[{"id":"tt0000001","type":"movie","name":"Movie"}]}""","person").isEmpty())
        val longName="x".repeat(513)
        assertTrue(parse("""{"metas":[{"id":"tt0000001","type":"movie","name":"$longName"}]}""").isEmpty())
    }

    @Test fun malformedNamesDoNotSuppressLaterValidCards() {
        val result = parse("""{"metas":[
            {"id":"tt0000001","type":"movie","name":true},
            {"id":"tt0000002","type":"movie","name":42},
            {"id":"tt0000001","type":"movie","name":"Real title"},
            {"id":"tt0000002","type":"movie","name":"Second title"}
        ]}""")
        assertEquals(listOf("Real title", "Second title"), result.map { it.name })
    }

    @Test fun malformedDisplayAndArtworkCannotMaskLaterValidCards() {
        val longName = "x".repeat(513)
        val result = parse("""{"metas":[
            {"id":"tt0000001","type":"movie","name":"$longName"},
            {"id":"tt0000002","type":"movie","name":"Bad\u202e"},
            {"id":"tt0000001","type":"movie","name":"Valid","poster":"https://example.test/a%5c.png"},
            {"id":"tt0000002","type":"movie","name":"Second","poster":"https://example.test/a%2f.png?token=abc"},
            {"id":"tt0000003","type":"movie","name":"Third","poster":"https://éxample.test/p.png"}
        ]}""")
        assertEquals(listOf("Valid", "Second", "Third"),result.map { it.name })
        assertNull(result[0].poster)
        assertEquals("https://example.test/a%2f.png?token=abc",result[1].poster)
        assertNull(result[2].poster)
    }

    @Test fun resultProjectionIsBoundedTo64Rows() {
        val rows=List(100){i->"""{"id":"tt${(i+1).toString().padStart(7,'0')}","type":"movie","name":"Title $i"}"""}
        assertEquals(64,parse("""{"metas":[${rows.joinToString(",")}]}""").size)
    }
}
