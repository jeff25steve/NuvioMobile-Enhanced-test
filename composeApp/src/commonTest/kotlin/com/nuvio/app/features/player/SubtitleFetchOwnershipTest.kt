package com.nuvio.app.features.player

import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleFetchOwnershipTest {
    private fun requests(type: String, video: String, extras: SubtitleRequestExtras?) =
        listOf(SubtitleAddonRequest("https://example.test/$video", video, video))

    private fun subtitle(id: String) = AddonSubtitle(id, "https://example.test/$id.srt", "en", id, id)

    @Test
    fun clearedRequestCannotRepublishLateSubtitles() = runTest {
        lateinit var resumeOld: Continuation<Unit>
        val coordinator = SubtitleFetchCoordinator(
            scope = this,
            requestsFor = ::requests,
            load = { requests, onLoaded ->
                suspendCoroutine<Unit> { resumeOld = it }
                val result = listOf(subtitle("old"))
                onLoaded(requests.single(), result)
                result
            },
            noSubtitlesMessage = { "No subtitles" },
        )
        coordinator.fetchAddonSubtitles("series", "old")
        runCurrent()
        assertTrue(coordinator.isLoading.value)
        coordinator.clear()
        resumeOld.resume(Unit)
        runCurrent()
        assertEquals(emptyList(), coordinator.addonSubtitles.value)
        assertFalse(coordinator.isLoading.value)
        assertNull(coordinator.loadingProgress.value)
        assertNull(coordinator.error.value)
    }

    @Test
    fun latePreviousResultCannotOverwriteNewEpisode() = runTest {
        lateinit var resumeOld: Continuation<Unit>
        val coordinator = SubtitleFetchCoordinator(
            scope = this,
            requestsFor = ::requests,
            load = { requests, onLoaded ->
                val request = requests.single()
                if (request.addonId == "old") suspendCoroutine<Unit> { resumeOld = it }
                val result = listOf(subtitle(request.addonId))
                onLoaded(request, result)
                result
            },
            noSubtitlesMessage = { "No subtitles" },
        )
        coordinator.fetchAddonSubtitles("series", "old")
        runCurrent()
        coordinator.fetchAddonSubtitles("series", "new")
        runCurrent()
        assertEquals(listOf("new"), coordinator.addonSubtitles.value.map { it.id })
        resumeOld.resume(Unit)
        runCurrent()
        assertEquals(listOf("new"), coordinator.addonSubtitles.value.map { it.id })
        assertEquals(1, coordinator.loadingProgress.value?.completed)
        assertNull(coordinator.error.value)
        assertFalse(coordinator.isLoading.value)
    }

    @Test
    fun delayedOldErrorCannotOverwriteNewEpisode() = runTest {
        lateinit var resumeError: Continuation<String>
        val coordinator = SubtitleFetchCoordinator(
            scope = this,
            requestsFor = ::requests,
            load = { requests, _ ->
                if (requests.single().addonId == "old") emptyList() else listOf(subtitle("new"))
            },
            noSubtitlesMessage = { suspendCoroutine { resumeError = it } },
        )
        coordinator.fetchAddonSubtitles("series", "old")
        runCurrent()
        coordinator.fetchAddonSubtitles("series", "new")
        runCurrent()
        resumeError.resume("No subtitles")
        runCurrent()
        assertEquals(listOf("new"), coordinator.addonSubtitles.value.map { it.id })
        assertNull(coordinator.error.value)
        assertFalse(coordinator.isLoading.value)
    }

    @Test
    fun lateHashCannotStartLookupForReplacedEpisode() = runTest {
        lateinit var resumeHash: Continuation<Pair<String, Long>?>
        val requested = mutableListOf<String>()
        val deliveredExtras = mutableListOf<SubtitleRequestExtras>()
        val coordinator = SubtitleFetchCoordinator(
            scope = this,
            requestsFor = { type, id, extras ->
                requested += id
                requests(type, id, extras)
            },
            load = { requests, _ -> listOf(subtitle(requests.single().addonId)) },
            hashFor = { _, _ -> suspendCoroutine { resumeHash = it } },
            noSubtitlesMessage = { "No subtitles" },
        )
        coordinator.fetchAddonSubtitlesWithHashComputation(
            "series", "old", null, "https://example.test/old", emptyMap(), { deliveredExtras += it },
        )
        runCurrent()
        coordinator.fetchAddonSubtitles("series", "new")
        runCurrent()
        resumeHash.resume("old-hash" to 123L)
        runCurrent()
        assertEquals(listOf("new"), requested)
        assertEquals(emptyList(), deliveredExtras)
        assertEquals(listOf("new"), coordinator.addonSubtitles.value.map { it.id })
    }

    @Test
    fun currentRequestStillPublishesProgressivelyAndFinishesInPriorityOrder() = runTest {
        lateinit var finish: Continuation<Unit>
        val primary = SubtitleAddonRequest("https://example.test/primary", "primary", "primary")
        val secondary = SubtitleAddonRequest("https://example.test/secondary", "secondary", "secondary")
        val coordinator = SubtitleFetchCoordinator(
            scope = this,
            requestsFor = { _, _, _ -> listOf(primary, secondary) },
            load = { _, onLoaded ->
                onLoaded(secondary, listOf(subtitle("secondary")))
                suspendCoroutine<Unit> { finish = it }
                onLoaded(primary, listOf(subtitle("primary")))
                listOf(subtitle("primary"), subtitle("secondary"))
            },
            noSubtitlesMessage = { "No subtitles" },
        )
        coordinator.fetchAddonSubtitles("series", "current")
        runCurrent()
        assertTrue(coordinator.isLoading.value)
        assertEquals(listOf("secondary"), coordinator.addonSubtitles.value.map { it.id })
        assertEquals(1, coordinator.loadingProgress.value?.completed)
        finish.resume(Unit)
        runCurrent()
        assertFalse(coordinator.isLoading.value)
        assertEquals(listOf("primary", "secondary"), coordinator.addonSubtitles.value.map { it.id })
        assertEquals(2, coordinator.loadingProgress.value?.completed)
    }

    @Test
    fun `prepared hash callback keeps original generation through suspension`() = runTest {
        lateinit var resumePublication: Continuation<Unit>
        val calls = mutableListOf<String>()
        val coordinator = SubtitleFetchCoordinator(
            scope = this,
            requestsFor = ::requests,
            load = { requests, _ -> listOf(subtitle(requests.single().addonId)) },
            hashFor = { _, _ -> calls += "hash"; "hash" to 123L },
            noSubtitlesMessage = { "No subtitles" },
        )
        coordinator.fetchAddonSubtitlesWithHashComputation(
            "series", "old", null, "https://example.test/old", emptyMap(),
            prepareExtrasUpdate = {
                calls += "prepare"
                val publish: suspend (SubtitleRequestExtras, () -> Boolean) -> Unit = { _, isCurrent ->
                    suspendCoroutine<Unit> { resumePublication = it }
                    if (isCurrent()) calls += "publish"
                }
                publish
            },
        )
        runCurrent()
        assertEquals(listOf("prepare", "hash"), calls)
        coordinator.fetchAddonSubtitles("series", "new")
        runCurrent()
        resumePublication.resume(Unit)
        runCurrent()
        assertEquals(listOf("prepare", "hash"), calls)
        assertEquals(listOf("new"), coordinator.addonSubtitles.value.map { it.id })
    }

    @Test
    fun `optional hash cache failures do not discard subtitle lookup hash`() = runTest {
        for (captureFails in listOf(true, false)) {
            var usedHash: String? = null
            val coordinator = SubtitleFetchCoordinator(
                scope = this,
                requestsFor = { type, id, extras ->
                    usedHash = extras?.videoHash
                    requests(type, id, extras)
                },
                load = { requests, _ -> listOf(subtitle(requests.single().addonId)) },
                hashFor = { _, _ -> "real-hash" to 123L },
                noSubtitlesMessage = { "No subtitles" },
            )
            coordinator.fetchAddonSubtitlesWithHashComputation(
                "series", "video", null, "https://example.test/video", emptyMap(),
                prepareExtrasUpdate = {
                    if (captureFails) error("capture failed")
                    val publish: suspend (SubtitleRequestExtras, () -> Boolean) -> Unit = { _, _ ->
                        error("cache write failed")
                    }
                    publish
                },
            )
            runCurrent()
            assertEquals("real-hash", usedHash)
            assertEquals(listOf("video"), coordinator.addonSubtitles.value.map { it.id })
        }
    }
}
