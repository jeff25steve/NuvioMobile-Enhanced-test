package com.nuvio.bench

import com.nuvio.app.features.home.HomeNextUpHistory
import com.nuvio.app.features.tracking.TrackingProgressSnapshot
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watchprogress.*
import java.util.function.Supplier
import java.util.function.ToIntFunction

/** Only the provider boundary is synthetic. No accounts, clock, networking or disk. */
internal class HomeFixture(
    size: Int,
    private val titles: Int,
    val remote: Boolean = true,
    private val mapEpisodes: Boolean = remote,
) {
    val source = if (remote) WatchProgressSource.TRAKT else WatchProgressSource.NUVIO_SYNC
    val overlay = ProviderProgressMetadataOverlay()
    private val rows = List(size) { i ->
        val id = "show${i % titles}"
        WatchProgressEntry(
            contentType = "series", parentMetaId = id, parentMetaType = "series",
            videoId = "$id:1:${i / titles + 1}", title = "Show $id",
            seasonNumber = 1, episodeNumber = i / titles + 1,
            lastPositionMs = if (i % 3 == 0) 300_000 else 2_400_000, durationMs = 2_400_000,
            isCompleted = i % 3 != 0, lastUpdatedEpochMs = 1_780_000_000_000L + i % 23,
            poster = if (i % 5 == 0) null else "poster", background = "backdrop",
        )
    }
    private val snapshot = TrackingProgressSnapshot(rows, setOf("hidden"), hasLoadedRemoteProgress = true)

    fun provider() = if (remote) snapshot else null
    fun local() = rows.toMutableList()

    fun run(candidates: Int, capture: MutableList<String>? = null): Int {
        val (entries, missing, provider) = publish()
        val visible = entries.continueWatchingEntries()
        capture?.add(listOf(entries, missing, provider?.hiddenContentIds, visible).toString())
        var checksum = 31 * visible.hashCode() + missing.hashCode() + provider?.hiddenContentIds.hashCode()
        if (candidates == 0) return checksum
        val history = HomeNextUpHistory(entries, emptyList())
        repeat(candidates) { index ->
            val id = "show$index"
            val input = mappingInput(history, entries, id)
            // Deterministic substitute for a provider's episode-number lookup.
            val mapped = if (mapEpisodes) input.map { row ->
                if (row.parentMetaId == id) row.copy(episodeNumber = row.episodeNumber!! + 1) else row
            } else input
            val progress = history.progressFor(id, mapped)
            capture?.add(progress.toString())
            checksum = 31 * checksum + progress.hashCode()
            if (!remote && history.isCompleted("$id:1:1", mapped)) checksum++
        }
        return checksum
    }
}

class Workloads : ToIntFunction<String>, Supplier<List<String>> {
    private val picker = PickerJourney()
    private val cases = mapOf(
        "home" to (HomeFixture(480, 60) to 60),
        "local" to (HomeFixture(480, 60, remote = false) to 60),
        "few" to (HomeFixture(24, 6) to 3),
        "oneTitle" to (HomeFixture(480, 1) to 1),
        "noMapping" to (HomeFixture(480, 60, mapEpisodes = false) to 60),
        "publish" to (HomeFixture(480, 60) to 0),
        "empty" to (HomeFixture(0, 1) to 0),
    )

    override fun get() = buildList<String> {
        for ((fixture, count) in cases.values) fixture.run(count, this)
        for (name in listOf("picker", "ready", "rebuilt")) picker.run(name, this)
    }

    override fun applyAsInt(name: String): Int {
        if (name == "mix") return 31 * applyAsInt("home") + picker.run("picker")
        val (fixture, count) = cases[name] ?: return picker.run(name)
        return fixture.run(count)
    }
}
