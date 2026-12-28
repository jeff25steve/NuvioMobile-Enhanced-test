package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class SharedCatalogPayloadTest {
    @Test
    fun mixedLimitsKeepTheirOriginalSemanticsAndOnlyTwoProjectionsAreRetained() {
        val payload = """
            {"metas":[
              {"id":"a","type":"movie","name":"First","genres":["Drama"]},
              {"id":"a","type":"movie","name":"Duplicate"},
              {"id":"b","type":"series","name":"Second","aliases":["Alias"]},
              {"id":"c","type":"movie","name":"Third"}
            ]}
        """.trimIndent()
        for (limits in listOf(listOf(1, null), listOf(null, 1))) {
            val shared = HomeCatalogParser.SharedPayload(payload)
            for (limit in limits) {
                val projection = shared.project(limit)
                assertEquals(HomeCatalogParser.parseCatalogResponse(payload, limit), projection)
                assertSame(projection, shared.project(limit))
            }
            for (limit in listOf(-1, 0, 2, 9)) {
                val projection = shared.project(limit)
                assertEquals(HomeCatalogParser.parseCatalogResponse(payload, limit), projection)
                assertNotSame(projection, shared.project(limit))
            }
        }
    }

    @Test
    fun malformedRootRemainsInvalidForEveryLimit() {
        val payload = """["not a catalog"]"""
        val shared = HomeCatalogParser.SharedPayload(payload)
        for (limit in listOf(0, 1, null)) {
            assertFails { HomeCatalogParser.parseCatalogResponse(payload, limit) }
            assertFails { shared.project(limit) }
        }
    }
}
