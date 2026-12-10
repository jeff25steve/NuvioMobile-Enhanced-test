package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class DetailCommentsPaginationTest {
    @Test
    fun appendsOnlyNewIdsAndKeepsFirstIncomingOccurrence() {
        val existing = listOf("one", "two")
        val incoming = listOf("two", "three", "three", "four")

        assertEquals(
            listOf("one", "two", "three", "four"),
            appendUniqueByKey(existing, incoming) { it },
        )
    }

    @Test
    fun returnsExistingListWhenIncomingPageAddsNoNewIds() {
        val existing = listOf("one", "two")

        val result = appendUniqueByKey(existing, listOf("one", "two", "one")) { it }

        assertSame(existing, result)
    }

    @Test
    fun emptyIncomingPageReturnsExistingListUnchanged() {
        val existing = listOf("one", "two")

        assertSame(existing, appendUniqueByKey(existing, emptyList()) { it })
    }

    @Test
    fun deduplicatesIdsWithinAnInitiallyEmptyPage() {
        assertEquals(
            listOf("one", "two"),
            appendUniqueByKey(emptyList(), listOf("one", "one", "two")) { it },
        )
    }
}
