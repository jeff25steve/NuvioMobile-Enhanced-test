package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbSettings
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ProgressiveMetadataTest {
    private val base = MetaDetails("tt0903747", "series", "Breaking Bad")
    private val catalog = sequenceOf(MetaPreview(base.id, base.type, base.name, banner = "https://example.org/bg"))
    private val maze = """{"id":169,"externals":{"imdb":"tt0903747"},"network":{"name":"AMC"},"language":"English"}"""
    private val wiki = """{"results":{"bindings":[
        {"item":{"value":"Q1"},"kind":{"value":"country"},"entityLabel":{"value":"USA"}},
        {"item":{"value":"Q1"},"kind":{"value":"language"},"entityLabel":{"value":"English (US)"}}]}}"""

    @Test fun fastSourcesAreVisibleBeforeSlowOnesAndPriorityIsStable() = runTest {
        val expected = base.copy(background = "https://example.org/bg", networks = listOf(MetaCompany("AMC")),
            country = "USA", language = "English", description = "Preferred", tvMazeShowId = 169)
        for (order in listOf("pwm", "pmw", "wpm", "wmp", "mpw", "mwp")) {
            val gates = order.associateWith { CompletableDeferred<Unit>() }
            val updates = mutableListOf<MetaDetails>()
            val task = async {
                progressiveMetadata(base, TmdbSettings(), catalog, { base.id },
                    { gates.getValue('p').await(); base.copy(description = "Preferred") },
                    { gates.getValue('m').await(); 169 to maze },
                    { gates.getValue('w').await(); wiki },
                    mutableMapOf(), { updates.add(it) })
            }
            testScheduler.runCurrent()
            assertEquals(expected.background, updates.single().background)
            for (step in order) {
                gates.getValue(step).complete(Unit)
                testScheduler.runCurrent()
                val visible = if (task.isCompleted) task.await() else updates.last()
                when (step) {
                    'w' -> assertEquals("USA", visible.country)
                    'm' -> assertEquals("AMC", visible.networks.single().name)
                    'p' -> assertEquals("Preferred", visible.description)
                }
                assertEquals(expected.background, visible.background)
            }
            assertEquals(expected, task.await(), order)
        }
    }

    @Test fun preferredDataDoesNotWaitForIdentityAndMissesNeverFetch() = runTest {
        val gate = CompletableDeferred<String?>()
        val updates = mutableListOf<MetaDetails>()
        val result = async {
            progressiveMetadata(base.copy(id = "tmdb:1396"), TmdbSettings(), emptySequence(), { gate.await() },
                { base.copy(description = "Preferred") }, { error("Unexpected lookup") }, { error("Unexpected query") },
                mutableMapOf(), { updates.add(it) })
        }
        testScheduler.runCurrent()
        assertEquals("Preferred", updates.single().description)
        gate.complete(null)
        assertEquals(updates.single(), result.await())
    }

    @Test fun leavingCancelsBothLookupsAndNeverPublishesLateResults() = runTest {
        val stopped = mutableSetOf<String>()
        val updates = mutableListOf<MetaDetails>()
        val request = launch {
            progressiveMetadata(base, TmdbSettings(), emptySequence(), { base.id }, { base },
                { try { awaitCancellation() } finally { stopped.add("maze") } },
                { try { awaitCancellation() } finally { stopped.add("wiki") } },
                mutableMapOf(), { updates.add(it) })
        }
        testScheduler.runCurrent()
        request.cancelAndJoin()
        assertEquals(setOf("maze", "wiki"), stopped)
        assertTrue(updates.isEmpty())
    }

    @Test fun verifiedTvdbBridgeUnlocksLocalAndWikiDataWithoutChangingPlaybackIdentity() = runTest {
        val series = base.copy(id = "tvdb:81189", tvdbId = "81189")
        val verified = maze.replace("\"imdb\":", "\"thetvdb\":81189,\"imdb\":")
        val calls = mutableListOf<String>()
        val started = CompletableDeferred<Unit>()
        val updates = mutableListOf<MetaDetails>()
        val task = async {
            progressiveMetadata(series, TmdbSettings(), catalog, { series.id }, { series },
                { 169 to verified }, { calls.add(it); started.await(); wiki }, mutableMapOf(), { updates.add(it) })
        }
        testScheduler.runCurrent()
        assertEquals(listOf(base.id), calls)
        assertEquals("AMC", updates.last().networks.single().name)
        assertEquals("https://example.org/bg", updates.last().background)
        started.complete(Unit)
        val final = task.await()
        assertEquals("USA", final.country)
        assertEquals(series.id, final.id)
        assertNull(final.imdbId)
    }

    @Test fun invalidBridgeCannotTriggerSecondaryLookup() = runTest {
        val series = base.copy(id = "tvdb:81189", tvdbId = "81189")
        val verified = maze.replace("\"imdb\":", "\"thetvdb\":81189,\"imdb\":")
        for (body in listOf(maze, verified.replace("81189", "999"), verified.replace("169", "5"),
            verified.replace(base.id, "tt0903747:1:1"))) {
            val result = progressiveMetadata(series, TmdbSettings(), catalog, { series.id }, { series },
                { 169 to body }, { error("Unverified lookup") }, mutableMapOf(), {})
            assertNull(result.background)
            assertNull(result.country)
        }
    }

    @Test fun malformedResponsesStayIsolated() = runTest {
        val result = progressiveMetadata(base, TmdbSettings(), emptySequence(), { base.id }, { base },
            { 169 to "bad" }, { wiki }, mutableMapOf(), {})
        assertEquals("USA", result.country)
    }
    @Test fun delayedWikiDoesNotRebuildAlreadyMergedEpisodeRepresentations() = runTest {
        val series = base.copy(videos = listOf(MetaVideo("tt0903747:1:1", "Pilot", season = 1, episode = 1)))
        val withEpisode = """{"id":169,"externals":{"imdb":"tt0903747"},"_embedded":{"episodes":[{"season":1,"number":1,"name":"Pilot","runtime":58,"summary":"A story"}]}}"""
        val gate = CompletableDeferred<Unit>()
        val updates = mutableListOf<MetaDetails>()
        val task = async {
            progressiveMetadata(series, TmdbSettings(), emptySequence(), { series.id }, { series },
                { 169 to withEpisode }, { gate.await(); wiki }, mutableMapOf(), { updates.add(it) })
        }
        testScheduler.runCurrent()
        val visible = updates.last()
        assertEquals(58, visible.videos.single().runtime)
        gate.complete(Unit)
        val final = task.await()
        assertEquals("USA", final.country)
        assertSame(visible.videos, final.videos)
        assertEquals(visible.videos, final.videos)
    }

    @Test fun changedPreferredBaseReconcilesEpisodesWithoutLosingItsPriority() = runTest {
        val series = base.copy(videos = listOf(MetaVideo("tt0903747:1:1", "Pilot", season = 1, episode = 1)))
        val preferred = series.copy(videos = listOf(series.videos.single().copy(runtime = 60)))
        val withEpisode = """{"id":169,"externals":{"imdb":"tt0903747"},"_embedded":{"episodes":[{"season":1,"number":1,"name":"Pilot","runtime":58,"summary":"A story"}]}}"""
        val gate = CompletableDeferred<Unit>()
        val updates = mutableListOf<MetaDetails>()
        val task = async {
            progressiveMetadata(series, TmdbSettings(), emptySequence(), { series.id },
                { gate.await(); preferred }, { 169 to withEpisode }, { wiki },
                mutableMapOf(), { updates.add(it) })
        }
        testScheduler.runCurrent()
        assertEquals(58, updates.last().videos.single().runtime)
        gate.complete(Unit)
        val final = task.await()
        assertEquals(60, final.videos.single().runtime)
        assertEquals("A story", final.videos.single().overview)
        assertEquals("USA", final.country)
    }
}
