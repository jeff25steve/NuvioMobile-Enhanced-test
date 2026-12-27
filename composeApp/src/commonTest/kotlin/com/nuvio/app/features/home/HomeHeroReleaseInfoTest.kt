package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeHeroReleaseInfoTest {
    @Test
    fun `released-only catalogue items supply the hero year without provider hydration`() {
        val items = HomeCatalogParser.parseCatalogResponse(
            """
            {"metas": [
              {"id":"movie-a","type":"movie","name":"A","released":"2027-05-12T00:00:00.000Z"},
              {"id":"series-b","type":"series","name":"B","released":"2024-02-29"},
              {"id":"tv-c","type":"tv","name":"C","releaseInfo":" ","released":"2024-12-31T23:59:59-05:00"}
            ]}
            """.trimIndent(),
        ).items
        assertEquals(listOf("2027", "2024", "2024"), items.map { it.homeHeroReleaseInfo() })
        assertNull(items[0].releaseInfo)
        assertEquals("2027-05-12T00:00:00.000Z", items[0].rawReleaseDate)
    }

    @Test
    fun `explicit release labels and series spans retain precedence`() {
        val items = HomeCatalogParser.parseCatalogResponse(
            """
            {"metas": [
              {"id":"one","type":"movie","name":"One","releaseInfo":"2025","released":"2024-12-31"},
              {"id":"two","type":"series","name":"Two","releaseInfo":"2018-2024","released":"2018-01-01"},
              {"id":"three","type":"series","name":"Three","releaseInfo":"2023-","released":"invalid"}
            ]}
            """.trimIndent(),
        ).items
        assertEquals(listOf("2025", "2018-2024", "2023-"), items.map { it.homeHeroReleaseInfo() })
    }

    @Test
    fun `invalid and partial dates never invent a release year`() {
        val item = MetaPreview(id = "movie", type = "movie", name = "Movie")
        listOf(
            null, "", "2025", "2025-02-29", "2024-13-01",
            "2024-02-29T24:00:00Z", "2024-02-29T12:00:00+99:00",
            "not a date 2024-02-29", "2024-02-29garbage", "0000-01-01",
        ).forEach { raw ->
            assertNull(item.copy(rawReleaseDate = raw).homeHeroReleaseInfo(), raw)
        }
    }

    @Test
    fun `unrelated media categories do not gain inferred release labels`() {
        assertNull(
            MetaPreview(id = "channel", type = "channel", name = "Channel", rawReleaseDate = "2024-02-29")
                .homeHeroReleaseInfo(),
        )
    }
}
