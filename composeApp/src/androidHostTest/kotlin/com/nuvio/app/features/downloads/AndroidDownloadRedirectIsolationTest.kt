package com.nuvio.app.features.downloads

import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertFalse

class AndroidDownloadRedirectIsolationTest {
    @Test
    fun actualDownloadClientRetainsSameOriginCredentialsButNeverForwardsThemAcrossOriginOrBack() {
        MockWebServer().use { original ->
            MockWebServer().use { foreign ->
                original.enqueue(MockResponse().setResponseCode(302).setHeader("Location", original.url("/same")))
                original.enqueue(MockResponse().setResponseCode(302).setHeader("Location", foreign.url("/foreign")))
                foreign.enqueue(MockResponse().setResponseCode(302).setHeader("Location", original.url("/returned")))
                original.enqueue(MockResponse().setBody("synthetic media"))
                val providerHeaders = mapOf(
                    "Authorization" to "fixture-authorization",
                    "Cookie" to "fixture-cookie=1",
                    "X-Api-Key" to "fixture-key",
                    "Referer" to "https://private.example/fixture",
                    "User-Agent" to "fixture-custom-ua",
                    "X-Provider-Session" to "fixture-session",
                )
                val request = Request.Builder().url(original.url("/entry"))
                    .header("Accept-Encoding", "identity")
                    .apply { providerHeaders.forEach { (name, value) -> header(name, value) } }
                    .build()
                downloadHttpClient.newCall(request).execute().use { response ->
                    assertEquals(200, response.code)
                    assertEquals("synthetic media", response.body.string())
                }
                val entry = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                val same = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                val other = assertNotNull(foreign.takeRequest(5, TimeUnit.SECONDS))
                val returned = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                for (observed in listOf(entry, same)) {
                    providerHeaders.forEach { (name, value) ->
                        assertEquals(value, observed.getHeader(name), "Same-origin header $name")
                    }
                    assertEquals("identity", observed.getHeader("Accept-Encoding"))
                }
                for (observed in listOf(other, returned)) {
                    for (name in providerHeaders.keys - "User-Agent") {
                        assertNull(observed.getHeader(name), "Cross-origin provider header $name")
                    }
                    assertFalse(observed.getHeader("User-Agent") == "fixture-custom-ua")
                    assertEquals("identity", observed.getHeader("Accept-Encoding"))
                }
            }
        }
    }

    @Test
    fun derivedDownloadClientKeepsGeneratedRangeAndUsesCanonicalHostWithoutProviderHeaders() {
        MockWebServer().use { original ->
            MockWebServer().use { foreign ->
                val target = foreign.url("/signed?fixture=a%2Bb%2F")
                original.enqueue(MockResponse().setResponseCode(302).setHeader("Location", target))
                foreign.enqueue(MockResponse().setResponseCode(206).setBody("fixture"))
                val request = Request.Builder().url(original.url("/entry"))
                    .header("Host", "fixture.invalid")
                    .header("Cookie", "fixture-cookie=1")
                    .header("X-Api-Key", "fixture-key")
                    .header("Range", "bytes=5-")
                    .header("Accept-Encoding", "identity")
                    .build()
                downloadHttpClient.newBuilder().build().newCall(request).execute().use { response ->
                    assertEquals(206, response.code)
                    assertEquals("fixture", response.body.string())
                }
                val first = assertNotNull(original.takeRequest(5, TimeUnit.SECONDS))
                val second = assertNotNull(foreign.takeRequest(5, TimeUnit.SECONDS))
                assertEquals("fixture.invalid", first.getHeader("Host"))
                assertEquals("fixture-key", first.getHeader("X-Api-Key"))
                assertEquals("${target.host}:${target.port}", second.getHeader("Host"))
                assertEquals("/signed?fixture=a%2Bb%2F", second.path)
                assertEquals("bytes=5-", second.getHeader("Range"))
                assertEquals("identity", second.getHeader("Accept-Encoding"))
                assertNull(second.getHeader("Cookie"))
                assertNull(second.getHeader("X-Api-Key"))
            }
        }
    }

}
