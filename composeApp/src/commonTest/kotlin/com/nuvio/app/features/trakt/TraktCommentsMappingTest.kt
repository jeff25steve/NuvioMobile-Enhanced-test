package com.nuvio.app.features.trakt

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TraktCommentsMappingTest {
    @Test
    fun preservesOrderAuthorPriorityAndReviewFieldsWithoutAnonymousLookup() = runTest {
        val comments = listOf(
            TraktCommentDto(id = 1, comment = "  A\n  [SPOILER]secret[/spoiler]  title ",
                spoiler = false, review = true, likes = 7, createdAt = "created", updatedAt = "updated",
                userStats = TraktCommentUserStatsDto(rating = 9),
                user = TraktCommentUserDto(username = "display-user", name = " Display Name ")),
            TraktCommentDto(id = 2, comment = "  \t", user = null),
            TraktCommentDto(id = 3, comment = " second ", spoiler = true,
                user = TraktCommentUserDto(username = "fallback-user", name = "  ")),
            TraktCommentDto(id = 4, comment = "[spoiler][/spoiler]", user = TraktCommentUserDto(name = "Name")),
            TraktCommentDto(id = 5, comment = null),
        )
        val actual = mapDisplayableTraktComments(comments) { error("No anonymous author in displayed rows") }
        assertEquals(listOf(
            TraktCommentReview(1, " Display Name ", "display-user", "A secret title",
                spoiler = false, containsInlineSpoilers = true, review = true, likes = 7, rating = 9,
                createdAt = "created", updatedAt = "updated"),
            TraktCommentReview(3, "fallback-user", "fallback-user", "second", spoiler = true),
            TraktCommentReview(4, "Name", comment = "", containsInlineSpoilers = true),
        ), actual)
        assertTrue(actual.all { it.hasSpoilerContent })
    }

    @Test
    fun oneHundredAnonymousReviewsResolveFallbackOnce() = runTest {
        val comments = List(100) { i -> TraktCommentDto(id = i.toLong(), comment = "Review $i") }
        var lookups = 0
        val actual = mapDisplayableTraktComments(comments) {
            lookups++
            delay(10)
            "Localized author"
        }
        assertEquals(1, lookups)
        assertEquals(comments.map { TraktCommentReview(it.id, "Localized author", comment = requireNotNull(it.comment)) }, actual)
    }

    @Test
    fun anonymousLabelDoesNotLeakAcrossPages() = runTest {
        val comments = listOf(TraktCommentDto(comment = "Review"))
        assertEquals("First locale", mapDisplayableTraktComments(comments) { "First locale" }.single().authorDisplayName)
        assertEquals("Second locale", mapDisplayableTraktComments(comments) { "Second locale" }.single().authorDisplayName)
    }

    @Test
    fun cancellationDuringLocalizedLookupPropagates() = runTest {
        val comments = listOf(TraktCommentDto(comment = "Review"))
        assertFailsWith<CancellationException> {
            mapDisplayableTraktComments(comments) { throw CancellationException("Synthetic cancellation") }
        }
    }
}
