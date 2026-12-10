package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class DetailCommentsPaginationTest {
    @Test
    fun appendsIdsMissingFromExistingPageAndPreservesIncomingPageOrder() {
        val existing = listOf("one", "two")
        val incoming = listOf("two", "three", "three", "four")

        assertEquals(
            listOf("one", "two", "three", "three", "four"),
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
    @Test
    fun deduplicatesNumericKeysWithoutConvertingThemToStrings() {
        data class Comment(val id: Long)

        val existing = listOf(Comment(1L))
        val incoming = listOf(Comment(1L), Comment(2L), Comment(2L))

        assertEquals(
            listOf(Comment(1L), Comment(2L)),
            appendUniqueByKey(existing, incoming) { it.id },
        )
    }

}
