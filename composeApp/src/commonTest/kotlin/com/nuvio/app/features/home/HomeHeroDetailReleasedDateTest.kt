package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetailsParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeHeroDetailReleasedDateTest {
    private fun details(type: String = "movie", fields: String = "") = MetaDetailsParser.parse(
        """{"meta":{"id":"fixture","type":"$type","name":"Fixture"$fields}}""",
    )

    @Test
    fun fullMetaReleasedDateSuppliesMissingHeroYearInProviderCalendar() {
        val valid = listOf(
            "2024-02-29" to "2024",
            "2024-12-31T23:59:59.999-05:00" to "2024",
            "2025-01-01T00:00:00+14:00" to "2025",
        )
        for ((raw, expected) in valid) {
            val meta = details(fields = ""","released":"$raw"""")
            val preview = HomeCatalogParser.parseCatalogResponse(
                """{"metas":[{"id":"fixture","type":"movie","name":"Fixture"}]}""",
            ).items.single()
            assertNull(preview.releaseInfo)
            assertNull(preview.rawReleaseDate)
            assertEquals(expected, meta.releaseInfo, raw)
            assertEquals(expected, preview.withHeroMeta(HomeHeroMeta(details = meta), false).homeHeroReleaseInfo(), raw)
            // Preserve the established detail-over-raw and explicit catalogue label precedence.
            assertEquals(expected, preview.copy(rawReleaseDate = "2010-01-01")
                .withHeroMeta(HomeHeroMeta(details = meta), false).homeHeroReleaseInfo())
            assertEquals("2010", preview.copy(releaseInfo = "2010")
                .withHeroMeta(HomeHeroMeta(details = meta), false).homeHeroReleaseInfo())
        }
    }

    @Test
    fun fullMetaReleasedPreservesExistingValidYearAndProviderRange() {
        val cases = listOf(
            ""","releaseInfo":"2018-2024","released":"2017-01-01"""" to "2018-2024",
            ""","releaseInfo":"2018-","released":"2017-01-01"""" to "2018-",
            ""","releaseInfo":2019,"released":"2017-01-01"""" to "2019",
            ""","year":2020,"released":"2017-01-01"""" to "2020",
        )
        for ((fields, expected) in cases) assertEquals(expected, details("series", fields).releaseInfo)
        val meta = details("series", ""","released":"2017-01-01","status":"Ended"""")
        val preview = MetaPreview("fixture", "series", "Fixture")
        assertEquals("2017", preview.withHeroMeta(HomeHeroMeta(details = meta), false).homeHeroReleaseInfo())
        assertEquals("2016-2023", preview.copy(releaseInfo = "2016-2023")
            .withHeroMeta(HomeHeroMeta(details = meta), false).homeHeroReleaseInfo())
    }

    @Test
    fun fullMetaReleasedDoesNotInventYearsFromMalformedOrUnrelatedValues() {
        for (raw in listOf(
            "2025", "2025-02-29", "2024-13-01", "2024-02-29T24:00:00Z",
            "2024-01-01T12:00:00+99:00", "2024-01-01T12:00:00", "text 2024-01-01",
            "2024-01-01garbage", "0000-01-01", "0999-12-31", " ".repeat(65) + "2024-01-01",
        )) assertNull(details(fields = ""","released":"$raw"""").releaseInfo, raw)
        for (raw in listOf("null", "2024", "true", "[]", "{}")) {
            assertNull(details(fields = ""","released":$raw""").releaseInfo, raw)
        }
        assertNull(details("channel", ""","released":"2024-01-01"""").releaseInfo)
        assertNull(details("tv", ""","released":"2024-01-01"""").releaseInfo)
        assertNull(details(fields = ""","releaseInfo":true,"year":2021""").releaseInfo)
        // An independent valid released date may supply the missing year, not the rejected alias.
        assertEquals("2024", details(fields = ""","releaseInfo":true,"year":2021,"released":"2024-01-01"""").releaseInfo)
        assertEquals("2024", details(fields = ""","releaseInfo":null,"released":"2024-01-01"""").releaseInfo)
        assertEquals("2024", details(fields = ""","releaseInfo":" ","released":"2024-01-01"""").releaseInfo)
    }
}
