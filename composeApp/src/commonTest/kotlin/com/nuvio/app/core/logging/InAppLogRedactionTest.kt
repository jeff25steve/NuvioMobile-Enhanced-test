package com.nuvio.app.core.logging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InAppLogRedactionTest {
    @Test fun signedPathAuthorityQueryUserInfoAndFragmentNeverSurvive() {
        val raw = "https://name:password@private.example/signed-token/title.m3u8?credential=query#fragment"
        val projected = InAppLogger.redactUrl(raw)
        assertEquals("<https remote; HLS>", projected)
        assertTrue(listOf("name", "password", "private", "signed-token", "title", "credential", "query", "fragment").none { it in projected })
    }

    @Test fun localAndProviderSourcesKeepOnlyFixedUsefulFormatClasses() {
        assertEquals("<file local; Matroska>", InAppLogger.redactUrl("file:///data/private/account/movie.mkv"))
        assertEquals("<content URI; WebVTT>", InAppLogger.redactUrl("content://private.provider/secret/sub.vtt"))
        assertEquals("<local file; MP4>", InAppLogger.redactUrl("/storage/user-private/movie.MP4"))
        assertEquals("<http remote>", InAppLogger.redactUrl("http://private.example.mp4"))
        assertEquals("<https remote; DASH>", InAppLogger.redactUrl("https://private.example/manifest.mpd#secret"))
        assertEquals("<https remote; M4A>", InAppLogger.redactUrl("https://private.example/opaque.m4a"))
        assertEquals("<https remote>", InAppLogger.redactUrl("https://private.example/stream?file=.mp4"))
        assertEquals("<inline data>", InAppLogger.redactUrl("data:video/mp4;base64,private"))
        assertEquals("<magnet source>", InAppLogger.redactUrl("magnet:?xt=private"))
    }

    @Test fun malformedUnknownUnicodeControlAndOversizedInputCannotLeak() {
        assertEquals("<unrecognized source>", InAppLogger.redactUrl("secret-scheme://private/credential"))
        assertEquals("<unrecognized source>", InAppLogger.redactUrl("https:///private/secret.mp4"))
        assertEquals("<unrecognized source>", InAppLogger.redactUrl("https://name:password@/private.mp4"))
        assertEquals("<unrecognized source>", InAppLogger.redactUrl("https://private\ncredential.example/title.mkv"))
        assertEquals("<https remote; MP4>", InAppLogger.redactUrl("https://私密.example/🔑.mp4"))
        assertEquals("<https remote>", InAppLogger.redactUrl("https://private.example/" + "x".repeat(12_000) + "/secret.mp4"))
        assertEquals("<empty>", InAppLogger.redactUrl(null))
        assertTrue(InAppLogger.redactUrl("https://private.example/secret", 6).length <= 7)
        assertTrue(InAppLogger.redactUrl("https://private.example/secret", -1).length <= 1)
    }

    @Test fun exceptionMessageCauseAndHeaderNamesOrValuesAreNotDiagnosticText() {
        val summary = InAppLogger.throwableSummary(IllegalStateException(
            "https://private.example/path/credential", IllegalArgumentException("private-token")
        ))
        assertEquals("IllegalStateException", summary)
        val headers = linkedMapOf(
            "Authorization" to "bearer-secret",
            "Cookie" to "cookie-secret",
            "Range" to "bytes=0-",
            "X-Private-Token" to "custom-secret",
            "private\nheader" to "private-value",
        )
        val names = InAppLogger.headerKeys(headers)
        assertEquals("authorization,cookie,range,other(2)", names)
        assertTrue(listOf("bearer", "secret", "private", "\n", "bytes=").none { it in names })
        assertEquals("none", InAppLogger.headerKeys(emptyMap()))
    }
}
