package com.nuvio.app.features.player

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackUrlCredentialsTest {
    @Test
    fun movesPercentEncodedHttpCredentialsToBasicAuthorizationHeader() {
        val result = moveUrlCredentialsToHeader(
            url = "https://al%40ice:p%40ss%3Aword@example.com:8443/live/master.m3u8?token=x#part",
            headers = emptyMap(),
        )

        assertEquals(
            "https://example.com:8443/live/master.m3u8?token=x#part",
            result.url,
        )
        assertEquals(
            "Basic " + Base64.encode("al@ice:p@ss:word".encodeToByteArray()),
            result.headers["Authorization"],
        )
    }

    @Test
    fun existingAuthorizationHeaderTakesPrecedenceAndUrlIsSanitized() {
        val headers = mapOf("authorization" to "Bearer supplied-token")
        val result = moveUrlCredentialsToHeader(
            url = "https://user:password@example.com/video.m3u8",
            headers = headers,
        )

        assertEquals("https://example.com/video.m3u8", result.url)
        assertEquals(headers, result.headers)
    }

    @Test
    fun leavesNonHttpSchemesAndUrlsWithoutUserInfoUnchanged() {
        val nonHttp = "smb://user:password@example.com/share/video.mkv"
        val plainHttp = "https://example.com/video.m3u8"

        assertEquals(
            PlaybackUrlWithCredentials(nonHttp, emptyMap()),
            moveUrlCredentialsToHeader(nonHttp, emptyMap()),
        )
        assertEquals(
            PlaybackUrlWithCredentials(plainHttp, emptyMap()),
            moveUrlCredentialsToHeader(plainHttp, emptyMap()),
        )
    }

    @Test
    fun malformedPercentEncodingIsNotConvertedToAnInvalidHeader() {
        val url = "https://user%GG:password@example.com/video.m3u8"
        assertEquals(
            PlaybackUrlWithCredentials(url, emptyMap()),
            moveUrlCredentialsToHeader(url, emptyMap()),
        )
    }

    @Test
    fun encodedColonInUserIdIsRejectedAccordingToBasicAuthRules() {
        val url = "https://user%3Aid:password@example.com/video.m3u8"
        assertEquals(
            PlaybackUrlWithCredentials(url, emptyMap()),
            moveUrlCredentialsToHeader(url, emptyMap()),
        )
    }
}
