package com.nuvio.app.core.poster

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CustomPosterPatternDiagnosticTest {
    @Test
    fun supportedLiteralOptionalAndPipePatternsDoNotWarn() {
        for (pattern in listOf(
            "",
            "https://example.invalid/static.jpg",
            "https://example.invalid/poster?id={id}&kind={id_type}&type={type}&shape={shape}",
            "https://example.invalid/art/{typed_id}/{imdb_id?}",
            "https://example.invalid/art/%7Bimdb_id%7Ctmdb_id%7D",
            "https://example.invalid/art/{tvdb_id|kitsu_id|anilist_id|mal_id|anidb_id}",
            "file:///local/fixed-art.jpg",
            "https://example.invalid/poster?next=https://{id}.invalid",
        )) assertNull(CustomPosterUrlResolver.patternWarning(pattern), pattern)
    }

    @Test
    fun parsedUnknownTokensWarnWithoutChangingResolverCompatibility() {
        assertEquals(CustomPosterPatternWarning.UnknownPlaceholder,
            CustomPosterUrlResolver.patternWarning("https://example.invalid/{imbd_id}"))
        assertEquals(CustomPosterPatternWarning.UnknownPlaceholder,
            CustomPosterUrlResolver.patternWarning("https://example.invalid/%7Bother_id%7D"))
        assertEquals(CustomPosterPatternWarning.UnknownPlaceholder,
            CustomPosterUrlResolver.patternWarning("https://example.invalid/{imdb_id|other_id?}"))
        assertEquals("https://example.invalid/{imbd_id}",
            CustomPosterUrlResolver.resolve("https://example.invalid/{imbd_id}",
                CustomPosterUrlResolver.extractIds("tt1234567"), "movie"))
    }

    @Test
    fun recognizedTokensInWebAuthorityWarnEvenWhenEncodedOrOptional() {
        for (pattern in listOf(
            "https://{id}.example.invalid/p",
            "  HTTP://%7Bid_type%7D.example.invalid/p  ",
            "https://example.invalid:{id?}/p",
            "https://{unknown_id|id}.example.invalid/p",
        )) assertEquals(CustomPosterPatternWarning.DynamicAuthority,
            CustomPosterUrlResolver.patternWarning(pattern), pattern)
        assertEquals("https://other.invalid/path.example.invalid/p",
            CustomPosterUrlResolver.resolve("https://{id}.example.invalid/p",
                CustomPosterUrlResolver.extractIds("other.invalid/path"), "movie"))
    }

    @Test
    fun unsupportedLiteralBracesAndVeryLongDraftsAreNotTreatedAsValidated() {
        // The resolver deliberately leaves non-token syntax literal; diagnostics
        // should not turn accepted opaque URLs into a new save restriction.
        assertNull(CustomPosterUrlResolver.patternWarning("https://example.invalid/{123}"))
        assertNull(CustomPosterUrlResolver.patternWarning("https://example.invalid/{UNSUPPORTED}"))
        assertNull(CustomPosterUrlResolver.patternWarning("x".repeat(16_385)))
    }
}
