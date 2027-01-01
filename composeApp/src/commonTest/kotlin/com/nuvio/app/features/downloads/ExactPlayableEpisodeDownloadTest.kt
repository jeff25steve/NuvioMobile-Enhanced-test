package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class ExactPlayableEpisodeDownloadTest {
    private data class Row(
        val key: String,
        val identity: ExactDownloadEpisodeIdentity,
        val playable: Boolean = true,
    )

    private fun row(
        key: String,
        parent: String = "show",
        type: String = "series",
        season: Int? = 1,
        episode: Int? = 2,
        video: String = "target",
        playable: Boolean = true,
    ) = Row(key, ExactDownloadEpisodeIdentity(parent, type, season, episode, video), playable)

    private fun find(
        rows: List<Row>,
        parent: String = "show",
        type: String = "series",
        season: Int? = 1,
        episode: Int? = 2,
        video: String? = "target",
        checked: MutableList<String>? = null,
    ) = findExactPlayableEpisodeDownload(
        rows, parent, type, season, episode, video, Row::identity,
    ) { checked?.add(it.key); it.playable }

    @Test
    fun reusedVideoIdCannotEscapeTypedParentOrEpisode() {
        val invalid = listOf(
            row("wrong-title", parent = "other"),
            row("wrong-kind", type = "anime"),
            row("wrong-season", season = 9),
            row("wrong-episode", episode = 1),
            row("missing-coordinate", season = null),
        )
        val checked = mutableListOf<String>()
        assertNull(find(invalid, checked = checked))
        assertEquals(emptyList(), checked) // no unrelated local-file resolution
    }

    @Test
    fun exactVideoPreferredWithinTypedEpisodeWithoutProbingAliases() {
        val alias = row("alias", video = "alternate")
        val exact = row("exact", type = "TV")
        val checked = mutableListOf<String>()
        assertEquals("exact", find(listOf(alias, exact), checked = checked)?.key)
        assertEquals(listOf("exact"), checked)
    }

    @Test
    fun sameEpisodePlayableAliasSurvivesUnavailableExactVideo() {
        val unrelated = row("unrelated", parent = "other")
        val exactMissing = row("missing-file", playable = false)
        val alias = row("alias", type = "tv show", video = "alternate")
        val checked = mutableListOf<String>()
        assertEquals("alias", find(listOf(unrelated, exactMissing, alias), checked = checked)?.key)
        assertEquals(listOf("missing-file", "alias"), checked)
    }

    @Test
    fun missingCoordinatesNeverGuessAnotherVideoId() {
        val alias = row("alias", season = null, episode = null, video = "alternate")
        val exact = row("exact", season = null, episode = null)
        assertNull(find(listOf(alias), season = null, episode = null))
        assertEquals("exact", find(listOf(alias, exact), season = null, episode = null)?.key)
        assertNull(find(listOf(row("partial", season = 1, episode = null, video = "alternate")), episode = null))
    }

    @Test
    fun deletedOrReplacedAdmissionCannotClaimAnEqualNewRow() {
        val admitted = row("admitted")
        val unrelated = row("other")
        val equalReplacement = admitted.copy()
        assertTrue(isCurrentExactDownloadSelection(admitted, listOf(unrelated.copy(), admitted)))
        assertFalse(isCurrentExactDownloadSelection(admitted, listOf(unrelated)))
        assertEquals(admitted, equalReplacement)
        assertFalse(isCurrentExactDownloadSelection(admitted, listOf(equalReplacement)))
    }

    @Test
    fun blankIdentityAndUnplayableRowsDoNotSelectLocalFiles() {
        assertNull(find(listOf(row("blank-parent", parent = "")), parent = ""))
        assertNull(find(listOf(row("blank-type", type = "")), type = ""))
        assertNull(find(listOf(row("missing-file", playable = false))))
        assertEquals("coordinate-only", find(listOf(row("coordinate-only", video = "")))?.key)
    }
}
