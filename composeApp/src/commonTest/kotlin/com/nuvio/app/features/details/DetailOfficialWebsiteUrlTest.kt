package com.nuvio.app.features.details

import kotlin.test.*

class DetailOfficialWebsiteUrlTest {
    @Test fun rejectsBrowserParserDisagreementBeforeExternalNavigation() {
        val unsafe = listOf(
            "https://example.org\\path",
            "https://example.org/a\u0000b",
            "https://example.org/a\u007fb",
            "https://example.org/a\u0085b",
            "https://example.org/a\u202eb",
            "https://éxample.org/path",
            "https://example.org%5cpath",
            "https://example.org%2fpath",
            "https://example.org%40other.org/path",
            "https://example.org/a%00b",
            "https://example.org/a%1Fb",
            "https://example.org/a%7Fb",
            "https://example.org/a%5Cb",
        )
        unsafe.forEach { assertNull(detailOfficialWebsiteUrl(it), "Unsafe URL was admitted") }
    }

    @Test fun retainsBoundedExplicitHttpsWithoutCredentialsOrQueryOrFragment() {
        assertEquals("https://example.org/a%20b", detailOfficialWebsiteUrl("  https://example.org/a%20b  "))
        assertEquals("https://example.org/path", detailOfficialWebsiteUrl("https://example.org/path"))
        assertEquals("https://example.org:8443/path", detailOfficialWebsiteUrl("https://example.org:8443/path"))
        assertEquals("https://xn--exmple-cua.org/path", detailOfficialWebsiteUrl("https://xn--exmple-cua.org/path"))
        assertNull(detailOfficialWebsiteUrl("https://user:password@example.org/path"))
        assertNull(detailOfficialWebsiteUrl("https://example.org/path?token=redacted"))
        assertNull(detailOfficialWebsiteUrl("https://example.org/path#private"))
        assertNull(detailOfficialWebsiteUrl("http://example.org/path"))
        assertNull(detailOfficialWebsiteUrl("https://example.org/" + "x".repeat(513)))
    }
}

