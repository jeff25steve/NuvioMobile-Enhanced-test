package com.nuvio.app.features.plugins

import org.junit.Assert.assertEquals
import org.junit.Test

class PluginProviderTestLogicTest {
    @Test
    fun `recent titles keep the latest six and move repeated titles to the front`() {
        val titles = (1..7).map { id ->
            PluginTestTitle(
                tmdbId = id.toString(),
                isSeries = false,
                title = "Movie $id",
                year = null,
                posterUrl = null,
            )
        }

        titles.forEach(PluginTestRecentTitles::remember)
        assertEquals(
            listOf("movie:7", "movie:6", "movie:5", "movie:4", "movie:3", "movie:2"),
            PluginTestRecentTitles.snapshot().take(6).map(PluginTestTitle::key),
        )

        PluginTestRecentTitles.remember(titles[4])
        assertEquals("movie:5", PluginTestRecentTitles.snapshot().first().key)
        assertEquals(6, PluginTestRecentTitles.snapshot().size)
    }
}
