package com.nuvio.app.features.streams

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressiveAddonAvailabilityTest {
    private val direct = StreamItem(name = "direct", url = "https://example.test/video.mkv", addonName = "Mixed", addonId = "addon:mixed")
    private val torrent = StreamItem(name = "torrent", infoHash = "ab".repeat(20), addonName = "Mixed", addonId = "addon:mixed")
    private val debrid = StreamItem(name = "resolver", addonName = "Mixed", addonId = "addon:mixed",
        clientResolve = StreamClientResolve(type = "debrid", service = "provider", isCached = true))
    private val magnet = torrent.copy(name = "magnet", url = "magnet:?xt=urn:btih:${"cd".repeat(20)}")
    private val external = StreamItem(name = "external", externalUrl = "https://example.test/open", addonName = "Mixed", addonId = "addon:mixed")
    private val group = AddonStreamGroup("Mixed", "addon:mixed", listOf(torrent, direct, debrid, magnet, external))

    @Test
    fun directRowsAreAvailableDuringSuspendedCacheCheckAndFinalOrderIsExact() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val emissions = mutableListOf<StreamLoadCompletion.Addon>()
        val readyTorrent = torrent.copy(debridCacheStatus = StreamDebridCacheStatus("provider", "Provider", StreamDebridCacheState.CACHED))
        val final = group.copy(streams = listOf(readyTorrent, direct, debrid, magnet, external))
        var checks = 0
        val job = launch {
            emitProgressiveAddonAvailability(group, hasPendingAvailability = true, finishAvailability = {
                checks++
                entered.complete(Unit)
                release.await()
                final
            }, emit = { emissions += it })
        }
        runCurrent()
        assertTrue(entered.isCompleted)
        assertEquals(1, checks)
        assertEquals(0L, testScheduler.currentTime)
        assertEquals(1, emissions.size, "Direct row must not wait for unrelated availability network")
        assertTrue(emissions.single().availabilityPreview)
        assertTrue(emissions.single().group.isLoading, "All-source policy still waits for final group")
        assertEquals(listOf(direct), emissions.single().group.streams, "No unfinished resolver routes")
        assertSame(direct, emissions.single().group.streams.single())
        advanceTimeBy(8_000)
        runCurrent()
        assertEquals(1, emissions.size)
        release.complete(Unit)
        job.join()
        assertEquals(2, emissions.size)
        assertEquals(8_000L, testScheduler.currentTime)
        assertFalse(emissions.last().availabilityPreview)
        assertSame(final, emissions.last().group)
        assertEquals(listOf(readyTorrent, direct, debrid, magnet, external), emissions.last().group.streams)
        assertEquals(1, checks)
    }

    @Test
    fun noPendingAvailabilityPublishesOriginalOnceWithoutAnyCheck() = runTest {
        val emissions = mutableListOf<StreamLoadCompletion.Addon>()
        emitProgressiveAddonAvailability(group, hasPendingAvailability = false,
            finishAvailability = { error("No cache check needed") }, emit = { emissions += it })
        assertEquals(1, emissions.size)
        assertSame(group, emissions.single().group)
        assertFalse(emissions.single().availabilityPreview)
    }

    @Test
    fun noIndependentlyDirectRowsKeepsOriginalSingleCompletionPolicy() = runTest {
        val unresolved = group.copy(streams = listOf(torrent, debrid, magnet, external,
            debrid.copy(url = "https://example.test/possibly-resolved.mkv")))
        val emissions = mutableListOf<StreamLoadCompletion.Addon>()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val job = launch {
            emitProgressiveAddonAvailability(unresolved, hasPendingAvailability = true, finishAvailability = {
                entered.complete(Unit)
                release.await()
                unresolved
            }, emit = { emissions += it })
        }
        runCurrent()
        assertTrue(entered.isCompleted)
        assertTrue(emissions.isEmpty())
        release.complete(Unit)
        job.join()
        assertEquals(listOf(StreamLoadCompletion.Addon(unresolved)), emissions)
    }

    @Test
    fun cancellationDuringAvailabilityDoesNotPublishFinalCompletion() = runTest {
        val release = CompletableDeferred<Unit>()
        val emissions = mutableListOf<StreamLoadCompletion.Addon>()
        val job = launch {
            emitProgressiveAddonAvailability(group, hasPendingAvailability = true,
                finishAvailability = { release.await(); group }, emit = { emissions += it })
        }
        runCurrent()
        assertEquals(1, emissions.size)
        job.cancelAndJoin()
        release.complete(Unit)
        runCurrent()
        assertEquals(1, emissions.size)
        assertTrue(emissions.single().availabilityPreview)
    }

    @Test
    fun completedOrInvalidatedSessionNeverReplaysObsoletePreview() {
        val preview = StreamLoadCompletion.Addon(group.copy(streams = listOf(direct), isLoading = true, availabilityPreview = true))
        val other = StreamLoadCompletion.Addon(AddonStreamGroup("Other", "addon:other", listOf(direct)))
        val final = StreamLoadCompletion.Addon(group)
        val live = listOf(preview, other)
        assertTrue(live.shouldReplayStreamCompletion(0, invalidated = false))
        assertTrue(live.shouldReplayStreamCompletion(1, invalidated = false))
        assertFalse(live.shouldReplayStreamCompletion(0, invalidated = true))
        assertTrue(live.shouldReplayStreamCompletion(1, invalidated = true))
        val completed = live + final
        assertFalse(completed.shouldReplayStreamCompletion(0, invalidated = false))
        assertTrue(completed.shouldReplayStreamCompletion(1, invalidated = false))
        assertTrue(completed.shouldReplayStreamCompletion(2, invalidated = false))
    }
    @Test
    fun invalidatedSearchRejectsLateFinalEvenWhenAvailabilityReturns() = runTest {
        val progress = MutableStateFlow(StreamSearchProgress())
        val release = CompletableDeferred<Unit>()
        val job = launch {
            emitProgressiveAddonAvailability(group, hasPendingAvailability = true,
                finishAvailability = { release.await(); group },
                emit = { completion -> progress.update { it.append(completion) } })
        }
        runCurrent()
        assertTrue(progress.value.completions.single().let { (it as StreamLoadCompletion.Addon).availabilityPreview })
        progress.update { it.invalidate() }
        val invalidated = progress.value
        release.complete(Unit)
        job.join()
        assertSame(invalidated, progress.value, "Retired session rejects even a returned final result")
        assertTrue(invalidated.isComplete)
        assertFalse(invalidated.completions.shouldReplayStreamCompletion(0, invalidated.invalidated))
    }
    @Test
    fun suspendedCatchUpSkipsPreviewWhenFinalArrivesBeforeReplayResumes() = runTest {
        val other = StreamLoadCompletion.Addon(AddonStreamGroup("Other", "addon:other", listOf(direct)))
        val preview = StreamLoadCompletion.Addon(group.copy(streams = listOf(direct), isLoading = true, availabilityPreview = true))
        val final = StreamLoadCompletion.Addon(group)
        val progress = MutableStateFlow(StreamSearchProgress(completions = listOf(other, preview)))
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val emissions = mutableListOf<StreamLoadCompletion>()
        val collector = launch {
            progress.completionsForCollector().collect {
                emissions += it
                if (it === other) {
                    entered.complete(Unit)
                    release.await()
                }
            }
        }
        runCurrent()
        assertTrue(entered.isCompleted)
        progress.update { it.append(final).copy(isComplete = true) }
        release.complete(Unit)
        collector.join()
        assertEquals(listOf<StreamLoadCompletion>(other, final), emissions, "Do not replay an obsolete preview from an earlier snapshot")
    }

    @Test
    fun previewKeepsAllSourceWaitAndDoesNotChangeFinalGroupRanking() {
        val other = AddonStreamGroup("Other", "addon:other", listOf(debrid.copy(addonName = "Other", addonId = "addon:other")))
        val initial = listOf(group.copy(streams = emptyList(), isLoading = true), other.copy(streams = emptyList(), isLoading = true))
        val installed = listOf("Mixed", "Other")
        val ids = setOf("addon:mixed", "addon:other")
        val oldOrder = StreamGroupOrder(installed, emptySet())
        val newOrder = StreamGroupOrder(installed, emptySet())
        fun replace(order: StreamGroupOrder, groups: List<AddonStreamGroup>, result: AddonStreamGroup) =
            order.order(groups.map { if (it.addonId == result.addonId) result else it })
        val oldAfterOther = replace(oldOrder, oldOrder.order(initial), other)
        val newAfterOther = replace(newOrder, newOrder.order(initial), other)
        val preview = group.copy(streams = listOf(direct), isLoading = true)
        val newAfterPreview = replace(newOrder, newAfterOther, preview)
        assertFalse(newAfterPreview.areAutoPlaySourcesLoaded(StreamAutoPlaySource.ALL_SOURCES, ids))
        assertEquals(listOf("addon:other", "addon:mixed"), newAfterPreview.map { it.addonId })
        val oldFinal = replace(oldOrder, oldAfterOther, group)
        val newFinal = replace(newOrder, newAfterPreview, group)
        assertEquals(oldFinal, newFinal)
        assertTrue(newFinal.areAutoPlaySourcesLoaded(StreamAutoPlaySource.ALL_SOURCES, ids))
    }
    @Test
    fun boundedTimeoutCannotSettleNullFromNonmatchingPreviewWhileResolverIsPending() {
        val preview = group.copy(streams = listOf(direct), isLoading = true, availabilityPreview = true)
        val noMatch = StreamAutoPlayEvaluation()
        val directMatch = StreamAutoPlayEvaluation(stream = direct, readyStreams = listOf(direct))
        val checked = torrent.copy(debridCacheStatus = StreamDebridCacheStatus("provider", "Provider", StreamDebridCacheState.CACHED))
        val final = group.copy(streams = listOf(checked, direct))
        val resolverMatch = StreamAutoPlayEvaluation(stream = checked, readyStreams = listOf(checked))

        assertFalse(shouldSettleTimedOutAutoPlay(noMatch, listOf(preview)))
        assertTrue(shouldSettleTimedOutAutoPlay(directMatch, listOf(preview)), "An actual direct match still wins at timeout")
        assertTrue(shouldSettleTimedOutAutoPlay(resolverMatch, listOf(final)))
        assertTrue(shouldSettleTimedOutAutoPlay(noMatch, listOf(final)))
        assertTrue(shouldSettleTimedOutAutoPlay(noMatch, listOf(preview), StreamAutoPlaySource.ENABLED_PLUGINS_ONLY),
            "An excluded add-on cannot delay the plugin-only policy")
        assertTrue(shouldSettleTimedOutAutoPlay(noMatch, listOf(preview), selectedAddons = setOf("Other")),
            "An explicitly excluded add-on cannot delay timeout")
        assertTrue(shouldSettleTimedOutAutoPlay(noMatch, listOf(preview.copy(isLoading = false))),
            "Retired previews cannot extend the wait forever")
    }
}
