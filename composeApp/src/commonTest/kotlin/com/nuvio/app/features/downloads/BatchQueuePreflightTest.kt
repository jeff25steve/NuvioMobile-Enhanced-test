package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BatchQueuePreflightTest {
    private val sourceA = StreamItem(name = "Fixture A", addonName = "Fixture", addonId = "fixture-a")
    private val sourceB = StreamItem(name = "Fixture B", addonName = "Fixture", addonId = "fixture-b")
    private val meta = MetaDetails(id = "fixture-series", type = "series", name = "Fixture series")

    private fun episode(season: Int, number: Int) =
        MetaVideo(id = "fixture:$season:$number", title = "Episode $number", season = season, episode = number)

    private fun item(
        season: Int,
        number: Int,
        bytes: Long?,
        source: StreamItem? = sourceA,
        status: EpisodePlanStatus = EpisodePlanStatus.Ready,
    ) = PlannedEpisodeItem(episode(season, number), status, streamCandidate = source, sizeBytes = bytes)

    @Test
    fun finalPreviewUsesExactlyTheSelectedSourceItemsAcrossSeasonsInQueueOrder() {
        val selected = item(1, 2, 200L, sourceB)
        val earlier = item(1, 1, 100L)
        val later = item(2, 1, null)
        val unselected = item(1, 3, 900L)
        val unavailable = item(2, 2, 700L, source = null, status = EpisodePlanStatus.NoSourceFound)
        val plan = BatchDownloadPlan(
            meta = meta,
            seasonsToSource = listOf(2, 1),
            selectedEpisodeKeys = setOf("1_1", "1_2", "2_1", "2_2", "3_1"),
            seasonPlans = mapOf(
                1 to PlannedSeasonEpisodes(1, listOf(selected, unselected, earlier)),
                2 to PlannedSeasonEpisodes(2, listOf(unavailable, later)),
                3 to PlannedSeasonEpisodes(3, listOf(item(3, 1, 800L))),
            ),
        )
        val preview = buildBatchQueuePreflight(plan)
        assertEquals(listOf(earlier.episode, selected.episode, later.episode), preview.items.map { it.episode })
        assertEquals(listOf(1, 1, 2), preview.items.map { it.season })
        assertSame(sourceB, preview.items[1].stream)
        assertEquals(300L, preview.knownDeclaredBytes)
        assertEquals(1, preview.unknownSizeCount)
        assertFalse(preview.hasOverflow)
        // The queue's existing selection admits an explicit stream candidate;
        // it does not invent a status-based removal in the preview.
        val explicitCandidate = selected.copy(status = EpisodePlanStatus.Loading)
        val withCandidate = plan.copy(seasonPlans = mapOf(1 to PlannedSeasonEpisodes(1, listOf(explicitCandidate))))
        assertEquals(listOf(selected.episode), buildBatchQueuePreflight(withCandidate).items.map { it.episode })
    }

    @Test
    fun singleMovieDoesNotRequireEpisodeSelectionAndUsesLatestChosenSize() {
        val movie = MetaVideo(id = "fixture-movie", title = "Fixture movie")
        val item = PlannedEpisodeItem(movie, EpisodePlanStatus.Ready, streamCandidate = sourceA, sizeBytes = 50L)
        val plan = BatchDownloadPlan(
            meta = MetaDetails("fixture-movie", "movie", "Fixture movie"),
            seasonsToSource = listOf(0),
            isSingleTitle = true,
            seasonPlans = mapOf(0 to PlannedSeasonEpisodes(0, listOf(item))),
        )
        val before = buildBatchQueuePreflight(plan)
        assertEquals(listOf(movie), before.items.map { it.episode })
        assertSame(sourceA, before.items.single().stream)
        assertEquals(50L, before.knownDeclaredBytes)
        val updated = plan.copy(seasonPlans = mapOf(0 to PlannedSeasonEpisodes(0, listOf(item.copy(streamCandidate = sourceB, sizeBytes = 25L)))))
        val after = buildBatchQueuePreflight(updated)
        assertSame(sourceB, after.items.single().stream)
        assertEquals(25L, after.knownDeclaredBytes)
        assertEquals(50L, before.knownDeclaredBytes)
    }

    @Test
    fun nonpositiveAndMissingDeclarationsRemainUnknownNotZeroSizedDownloads() {
        val plan = BatchDownloadPlan(
            meta = meta, seasonsToSource = listOf(1),
            selectedEpisodeKeys = setOf("1_1", "1_2", "1_3"),
            seasonPlans = mapOf(1 to PlannedSeasonEpisodes(1, listOf(item(1, 1, 0), item(1, 2, -1), item(1, 3, null)))),
        )
        val preview = buildBatchQueuePreflight(plan)
        assertEquals(3, preview.items.size)
        assertEquals(3, preview.unknownSizeCount)
        assertEquals(0L, preview.knownDeclaredBytes)
        assertFalse(preview.hasOverflow)
        val empty = buildBatchQueuePreflight(plan.copy(selectedEpisodeKeys = emptySet()))
        assertTrue(empty.items.isEmpty())
        assertEquals(0, empty.unknownSizeCount)
        assertEquals(0L, empty.knownDeclaredBytes)
    }

    @Test
    fun extremeDeclarationsSaturateInsteadOfWrappingOrHidingUnknownItems() {
        val plan = BatchDownloadPlan(
            meta = meta, seasonsToSource = listOf(1),
            selectedEpisodeKeys = setOf("1_1", "1_2", "1_3"),
            seasonPlans = mapOf(1 to PlannedSeasonEpisodes(1, listOf(item(1, 1, Long.MAX_VALUE), item(1, 2, 1L), item(1, 3, null)))),
        )
        val preview = buildBatchQueuePreflight(plan)
        assertEquals(Long.MAX_VALUE, preview.knownDeclaredBytes)
        assertTrue(preview.hasOverflow)
        assertEquals(1, preview.unknownSizeCount)
        assertEquals(3, preview.items.size)
    }

    @Test
    fun changedPlanBetweenPreviewAndCommitCannotBeClaimedOrReplaceTheCurrentPlan() {
        val first = item(1, 1, 100L)
        val rendered = BatchDownloadPlan(
            meta = meta, seasonsToSource = listOf(1), selectedEpisodeKeys = setOf("1_1"),
            seasonPlans = mapOf(1 to PlannedSeasonEpisodes(1, listOf(first))),
        )
        val preview = buildBatchQueuePreflight(rendered)
        val active = MutableStateFlow<BatchDownloadPlan?>(rendered)
        // Model the background source override completing after the UI preview
        // was built and before the user commits it. Use the actual flow CAS.
        val replaced = rendered.copy(seasonPlans = mapOf(1 to PlannedSeasonEpisodes(1,
            listOf(first.copy(streamCandidate = sourceB, sizeBytes = 50L)))))
        active.value = replaced
        assertFalse(active.claimBatchQueuePlan(rendered))
        assertSame(replaced, active.value)
        assertSame(sourceA, preview.items.single().stream)
        assertEquals(100L, preview.knownDeclaredBytes)
        val currentPreview = buildBatchQueuePreflight(replaced)
        assertTrue(active.claimBatchQueuePlan(replaced))
        assertEquals(null, active.value)
        assertSame(sourceB, currentPreview.items.single().stream)
        assertEquals(50L, currentPreview.knownDeclaredBytes)
        assertFalse(active.claimBatchQueuePlan(replaced))
    }

    @Test
    fun reopenedEqualTitleIsAnotherPlanAndCannotBeClaimedByOldPreview() {
        val rendered = BatchDownloadPlan(meta)
        val reopened = BatchDownloadPlan(meta)
        val active = MutableStateFlow<BatchDownloadPlan?>(reopened)
        assertFalse(active.claimBatchQueuePlan(rendered))
        assertSame(reopened, active.value)
        assertTrue(active.claimBatchQueuePlan(reopened))
        assertEquals(null, active.value)
    }

}
