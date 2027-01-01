package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class BatchDownloadPlanOwnershipTest {
    private val meta = MetaDetails(id = "show", type = "series", name = "Show")
    private val episode = MetaVideo(id = "show:1:1", title = "Episode", season = 1, episode = 1)

    private fun freshPlan() = BatchDownloadPlan(
        meta = meta,
        availableSeasons = listOf(1),
        episodesBySeason = mapOf(1 to listOf(episode)),
        seasonPlans = mapOf(1 to PlannedSeasonEpisodes(
            season = 1,
            episodes = listOf(PlannedEpisodeItem(episode, EpisodePlanStatus.Loading)),
            isPlanning = true,
        )),
    )

    @Test
    fun `closed plan cannot mark a reopened same title episode unavailable`() {
        val old = freshPlan()
        val reopened = freshPlan()
        val updated = updateBatchSeasonPlan(reopened, old, 1) { season ->
            season?.copy(episodes = season.episodes.map { it.copy(status = EpisodePlanStatus.NoSourceFound) })
        }

        assertSame(reopened, updated)
        assertEquals(EpisodePlanStatus.Loading, updated?.seasonPlans?.getValue(1)?.episodes?.single()?.status)
    }

    @Test
    fun `old plan completion cannot stop a reopened same title lookup`() {
        val old = freshPlan()
        val reopened = freshPlan()
        val updated = updateBatchSeasonPlan(reopened, old, 1) { it?.copy(isPlanning = false) }

        assertSame(reopened, updated)
        assertEquals(true, updated?.seasonPlans?.getValue(1)?.isPlanning)
    }

    @Test
    fun `copies of the current open plan continue receiving source updates`() {
        val opened = freshPlan()
        val current = opened.copy(selectedEpisodeKeys = setOf("1_1"))
        val updated = updateBatchSeasonPlan(current, opened, 1) { it?.copy(isPlanning = false) }

        assertEquals(false, updated?.seasonPlans?.getValue(1)?.isPlanning)
        assertEquals(current.selectedEpisodeKeys, updated?.selectedEpisodeKeys)
    }

    @Test
    fun `closed or different title plan ignores old results`() {
        val old = freshPlan()
        val other = freshPlan().copy(meta = meta.copy(id = "other"))
        assertEquals(null, updateBatchSeasonPlan(null, old, 1) { error("closed plan") })
        assertSame(other, updateBatchSeasonPlan(other, old, 1) { error("different plan") })
    }

    @Test
    fun `unchanged season projection retains exact open plan reference`() {
        val opened = freshPlan()
        assertSame(opened, updateBatchSeasonPlan(opened, opened, 1) { it })
    }
}
