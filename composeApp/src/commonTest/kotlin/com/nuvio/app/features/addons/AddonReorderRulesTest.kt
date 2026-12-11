package com.nuvio.app.features.addons

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AddonReorderRulesTest {
    @Test
    fun movesAnItemDownWithoutChangingOtherItemOrder() {
        assertEquals(
            listOf("first", "third", "fourth", "second"),
            moveListItem(listOf("first", "second", "third", "fourth"), 1, 3),
        )
    }

    @Test
    fun movesAnItemUpWithoutChangingOtherItemOrder() {
        assertEquals(
            listOf("first", "fourth", "second", "third"),
            moveListItem(listOf("first", "second", "third", "fourth"), 3, 1),
        )
    }

    @Test
    fun rejectsInvalidAndNoOpIndices() {
        val items = listOf("first", "second", "third")

        assertNull(moveListItem(items, -1, 1))
        assertNull(moveListItem(items, 1, 3))
        assertNull(moveListItem(items, 1, 1))
        assertNull(moveListItem(emptyList<String>(), 0, 0))
        assertEquals(listOf("first", "second", "third"), items)
    }
}
