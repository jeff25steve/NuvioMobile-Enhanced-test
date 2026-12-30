package com.nuvio.app.features.library

import com.nuvio.app.core.time.parseZonedIsoDateTimeToEpochMs
import com.nuvio.app.features.tracking.TrackingListStatus
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException

class LibraryPickCandidatesTest {
    private val now = checkNotNull(parseZonedIsoDateTimeToEpochMs("2026-12-30T12:00:00Z"))
    private fun item(id: String, type: String = "movie", status: TrackingListStatus? = null,
                     year: String? = "2024") =
        LibraryItem(id, type, "Title $id", releaseInfo = year, savedAtEpochMs = 1, status = status)

    @Test
    fun onlyEligibleVisiblePlanToWatchTitlesIncludingLegacySavedItemsAreChosen() {
        val movie = item("same")
        val series = item("same", "series", TrackingListStatus.PLAN_TO_WATCH)
        val eligibleUnknownRelease = item("unknown", year = null)
        val input = LibraryPickInput(
            listOf(movie, series, eligibleUnknownRelease,
                item("watched"), item("started"), item("future", year = "2027"),
                item("watching", status = TrackingListStatus.WATCHING),
                item("dropped", status = TrackingListStatus.DROPPED),
                item("held", status = TrackingListStatus.ON_HOLD),
                item("completed", status = TrackingListStatus.COMPLETED),
                item("bad-type", type = "other"), item("", "movie"), item("bad-name").copy(name = "bad\u0000")),
            excluded = setOf(LibraryPickIdentity("movie", "started")),
            isPosterWatched = { it.id == "watched" },
            current = { true },
        )
        val result = buildLibraryPickCandidates(input, "2026-12-30", now, Random(83))
        assertEquals(setOf(movie, series, eligibleUnknownRelease), result.toSet())
        assertEquals(3, result.size)
    }

    @Test
    fun releaseLabelNeverDisplaysControlOrSpoofingCharacters() {
        assertEquals("2024 – 2025", safeLibraryPickReleaseLabel("2024 – 2025"))
        assertNull(safeLibraryPickReleaseLabel("2024\u202e2025"))
        assertNull(safeLibraryPickReleaseLabel("2024\u20662025"))
        assertNull(safeLibraryPickReleaseLabel("2024\n2025"))
        assertNull(safeLibraryPickReleaseLabel("x".repeat(65)))
    }

    @Test
    fun samplingIsDeterministicBoundedAndNeverRepeatsAnOutputRoute() {
        val input = LibraryPickInput(
            List(2_000) { item("movie-$it") }, emptySet(), { false }, { true },
        )
        val first = buildLibraryPickCandidates(input, "2026-12-30", now, Random(52), limit = 1_000)
        val second = buildLibraryPickCandidates(input, "2026-12-30", now, Random(52), limit = 1_000)
        assertEquals(128, first.size)
        assertEquals(first, second)
        assertEquals(128, first.map(LibraryItem::pickIdentity).toSet().size)
        assertTrue(first.any { it.id.substringAfter('-').toInt() > 128 })
        assertTrue(buildLibraryPickCandidates(input, "2026-12-30", now, Random(1), limit = 0).isEmpty())
    }

    @Test
    fun emptyAndCancelledProjectionCannotProduceAnAction() {
        val empty = LibraryPickInput(listOf(item("watched")), emptySet(), { true }, { true })
        assertTrue(buildLibraryPickCandidates(empty, "2026-12-30", now).isEmpty())
        val many = LibraryPickInput(List(500) { item("movie-$it") }, emptySet(), { false }, { true })
        var checks = 0
        assertFailsWith<CancellationException> {
            buildLibraryPickCandidates(many, "2026-12-30", now, checkCancellation = {
                if (++checks == 3) throw CancellationException("fixture")
            })
        }
        assertEquals(3, checks)
    }

    @Test
    fun explicitDetailsActionUsesExactSelectedItemAndRejectsRetiredScope() {
        var current = true
        val first = item("one")
        val second = item("two", "series")
        val opened = mutableListOf<LibraryItem>()
        val batch = LibraryPickBatch(listOf(first, second)) { current }
        assertTrue(batch.openIfCurrent(1, { opened.add(it) }))
        assertEquals(listOf(second), opened)
        assertFalse(batch.openIfCurrent(2, { opened.add(it) }))
        current = false
        assertFalse(batch.openIfCurrent(0, { opened.add(it) }))
        assertEquals(listOf(second), opened)
    }
}
