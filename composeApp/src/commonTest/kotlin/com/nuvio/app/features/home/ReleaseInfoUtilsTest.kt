package com.nuvio.app.features.home

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.catalog.CatalogTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ReleaseInfoUtilsTest {
    private val nowEpochMs = requireNotNull(parseEpisodeReleaseEpochMs("2026-05-06T12:00:00Z"))

    @Test
    fun `raw released date after today is unreleased`() {
        val item = preview(rawReleaseDate = "2026-06-15T00:00:00.000Z", releaseInfo = "2026")

        assertTrue(item.isUnreleased(todayIsoDate = "2026-05-06", nowEpochMs = nowEpochMs))
    }

    @Test
    fun `release info full date after today is unreleased`() {
        val item = preview(rawReleaseDate = null, releaseInfo = "2026-06-15")

        assertTrue(item.isUnreleased(todayIsoDate = "2026-05-06", nowEpochMs = nowEpochMs))
    }

    @Test
    fun `future release info year is unreleased`() {
        val item = preview(rawReleaseDate = null, releaseInfo = "Coming in 2027")

        assertTrue(item.isUnreleased(todayIsoDate = "2026-05-06"))
    }

    @Test
    fun `released and unknown dates are kept`() {
        assertFalse(preview(rawReleaseDate = "2026-05-06", releaseInfo = "2026").isUnreleased("2026-05-06", nowEpochMs))
        assertFalse(preview(rawReleaseDate = "2026-05-05", releaseInfo = "2026").isUnreleased("2026-05-06", nowEpochMs))
        assertFalse(preview(rawReleaseDate = null, releaseInfo = null).isUnreleased("2026-05-06"))
    }

    @Test
    fun `catalog section filters unreleased items`() {
        val section = HomeCatalogSection(
            key = "addon:movie:popular",
            title = "Popular",
            subtitle = "Addon",
            addonName = "Addon",
            target = CatalogTarget.Addon(
                manifestUrl = "https://example.com/manifest.json",
                contentType = "movie",
                catalogId = "popular",
            ),
            items = listOf(
                preview(id = "released", rawReleaseDate = "2026-05-01", releaseInfo = "2026"),
                preview(id = "future", rawReleaseDate = "2026-07-01", releaseInfo = "2026"),
            ),
            availableItemCount = 2,
        )

        val result = section.filterReleasedItems(todayIsoDate = "2026-05-06", nowEpochMs = nowEpochMs)

        assertEquals(listOf("released"), result.items.map { it.id })
        assertEquals(2, result.availableItemCount)
    }

    @Test
    fun `a fully visible list is reused and wall clock changes are still observed`() {
        val premiere = preview(rawReleaseDate = "2026-05-06T12:00:00Z", releaseInfo = "2027")
        val unknown = preview(rawReleaseDate = null, releaseInfo = null)
        val rows = listOf(unknown, premiere, unknown)
        val before = requireNotNull(parseEpisodeReleaseEpochMs("2026-05-01T12:00:00Z"))
        val after = requireNotNull(parseEpisodeReleaseEpochMs("2026-05-10T12:00:00Z"))
        assertSame(rows, rows.filterReleasedItems("2026-05-10", after))
        assertEquals(listOf(unknown, unknown), rows.filterReleasedItems("2026-05-01", before))
        assertSame(rows, rows.filterReleasedItems("2026-05-10", after))
    }

    @Test
    fun `release filtering keeps the exact reference order for every visibility mask`() {
        val shown = preview("shown", null, "2024")
        val hidden = preview("hidden", "2027-01-01", "2024")
        val unknown = preview("unknown", null, null)
        val empty = emptyList<MetaPreview>()
        assertSame(empty, empty.filterReleasedItems("2026-05-06", nowEpochMs))
        for (mask in 0 until 256) {
            val rows = List(8) { pos ->
                when {
                    (mask and (1 shl pos)) != 0 -> hidden
                    pos % 2 == 0 -> shown
                    else -> unknown
                }
            }
            val expected = rows.filterNot { it === hidden }
            val actual = rows.filterReleasedItems("2026-05-06", nowEpochMs)
            assertEquals(expected.size, actual.size)
            for (index in expected.indices) assertSame(expected[index], actual[index])
            if (mask == 0) assertSame(rows, actual)
        }
    }

    private fun preview(
        id: String = "tt1",
        rawReleaseDate: String?,
        releaseInfo: String?,
    ): MetaPreview = MetaPreview(
        id = id,
        type = "movie",
        name = id,
        rawReleaseDate = rawReleaseDate,
        releaseInfo = releaseInfo,
    )
}
