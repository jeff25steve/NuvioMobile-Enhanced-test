package com.nuvio.bench

import com.nuvio.app.features.audiosync.SpeechTimeline
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.*
import com.nuvio.app.features.streams.*
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.*
import java.util.function.Supplier
import java.util.function.ToIntFunction
import kotlin.random.Random

/** Synthetic inputs only. Each revision owns its fixtures, singletons and caches. */
class Workloads : ToIntFunction<String>, Supplier<List<String>> {
    private val rows = List(480) { i ->
        val movie = i % 4 == 0
        val id = if (movie) "movie$i" else "show${i / 8}"
        val type = if (movie) "movie" else "series"
        WatchProgressEntry(
            contentType = type, parentMetaId = id, parentMetaType = type, videoId = "video$i",
            title = "Title $id", poster = "https://example.test/$id.jpg",
            seasonNumber = if (movie) null else 1, episodeNumber = if (movie) null else i % 8 + 1,
            lastPositionMs = if (i % 3 == 0) 300_000 else 2_400_000, durationMs = 2_400_000,
            isCompleted = i % 3 != 0, lastUpdatedEpochMs = 1_780_000_000_000L + i,
            progressKey = "k$i",
        )
    }.reversed()
    private val snapshot = WatchProgressCodec.encodeEntries(rows)
    private val legacyJson = kotlinx.serialization.json.Json { encodeDefaults = true }
    private val legacy = legacyJson.encodeToString(StoredWatchProgressPayload.serializer(), StoredWatchProgressPayload(rows))
    private val posters = List(120) { MetaPreview("show$it", "series", "Show $it") }
    private val watched = posters.take(90).mapIndexedTo(mutableSetOf()) { index, item ->
        watchedItemKey(listOf("series", "tv", "anime")[index % 3], item.id)
    }
    private val library = List(120) { i ->
        LibraryItem("tt$i", "series", "Show $i", releaseInfo = "2025", savedAtEpochMs = i.toLong())
    }
    private val months = setOf("2026-03")
    private fun resolve() = libraryReleaseCalendarCacheKey(
        profileId = 7, monthKeys = months, items = libraryReleaseCalendarTargetItems(
            library = library, progress = emptyList(), watched = emptyList(),
            nowEpochMs = 1_780_000_000_000L, currentYear = 2026,
        ),
    )
    private val initial = LibraryReleaseCalendarCacheState(cacheKey = resolve(), isWarming = true)
    private fun responses(allChanged: Boolean) = library.take(10).mapIndexed { i, item ->
        val events = when {
            allChanged || i == 0 || i == 5 -> listOf(
                LibraryCalendarEvent("episode:${item.id}", LibraryCalendarDate(2026, 3, 12), "2026-03-12", item, item.name),
            )
            i == 3 || i == 7 -> null
            else -> emptyList()
        }
        LibraryCalendarSeriesProgress(item, events)
    }
    private val mixed = responses(false)
    private val changed = responses(true)
    private fun calendar(responses: List<LibraryCalendarSeriesProgress>): Int {
        var state = initial
        var check = 0
        for (result in responses) {
            state = state.withSeriesProgress(result, months) { resolve() == initial.cacheKey }
            check = state.events.fold(check * 31 + state.events.size) { hash, event -> hash * 31 + event.key.hashCode() }
        }
        return check
    }

    private val streams = List(64) { i ->
        val release = listOf(
            "1080p.WEB-DL.H264.DDP5.1.ENG", "2160p.BluRay.REMUX.HEVC.DV.HDR10+.TRUEHD.Atmos.MULTI",
            "720p.HDTV.AVC.AAC2.0.English", "SD.DVDRip.XviD.REPACK", "Direct", "WEBRip.4k.AV1.HLG.FRA.🇪🇸",
        )[i % 6]
        val file = "Show.$i.S01E03.$release.mkv"
        val parsed = StreamClientResolveParsed(
            resolution = "2160p", codec = "H.265", hdr = listOf("hdr10+"),
            audio = listOf("Dolby Digital"), quality = "Blu-ray", languages = listOf("eng"),
        )
        StreamItem(
            name = "Direct", title = file, description = "$file 7.2 GB", addonName = "Provider",
            addonId = "addon:provider", url = "https://example.test/$i",
            behaviorHints = StreamBehaviorHints(filename = file),
            clientResolve = if (i % 4 == 1) StreamClientResolve(
                stream = StreamClientResolveStream(raw = StreamClientResolveRaw(filename = file, parsed = parsed)),
            ) else null,
        )
    }
    private val audio = SpeechTimeline().apply {
        for (i in 220_000 until 221_875) record(i, i % 256 / 255f)
    }

    // Consume every result. Snapshot bytes differ deliberately, so verify their decoded values first.
    @Volatile private var sink: Any? = null
    init {
        check(WatchProgressCodec.decodeEntries(snapshot) == rows)
        System.err.println("Snapshot bytes: ${snapshot.encodeToByteArray().size}")
    }

    // Cross-loader enum hash codes differ. Compare full values as strings outside timing.
    override fun get(): List<String> = buildList {
        add(WatchProgressCodec.decodePayload(snapshot).toString())
        for (stream in streams) add(SmartStreamQuality.read(stream).toString())
        for (batch in listOf(mixed, changed)) {
            var state = initial
            for (progress in batch) {
                state = state.withSeriesProgress(progress, months) { resolve() == initial.cacheKey }
                add(state.toString())
            }
        }
        val random = Random(819)
        val types = listOf("series", " TV ", "show", "movie", "anime")
        val sources = listOf("local", "simkl_playback", "trakt_history", "trakt_show_progress")
        repeat(512) {
            val history = List(random.nextInt(50)) {
                val row = rows.random(random)
                row.copy(
                    parentMetaType = types.random(random), parentMetaId = "id${random.nextInt(5)}",
                    progressKey = if (random.nextBoolean()) "key${random.nextInt(8)}" else null,
                    source = sources.random(random), lastUpdatedEpochMs = random.nextLong(5),
                    lastPositionMs = listOf(-1L, 0L, 15L, row.durationMs).random(random),
                    progressPercent = listOf(null, 0f, 15f, 98f).random(random),
                    completionFraction = if (random.nextInt(10) == 0) 0f else null,
                    isCompleted = random.nextInt(4) == 0,
                )
            }
            add(history.continueWatchingEntries(random.nextInt(8)).toString())
            add(history.resumeEntryForSeries("id1").toString())
        }
    }

    override fun applyAsInt(name: String): Int = when (name) {
        "save" -> {
            val encoded = WatchProgressCodec.encodeEntries(rows)
            check(encoded.length == snapshot.length)
            sink = encoded
            rows.size
        }
        "restore" -> WatchProgressCodec.decodeEntries(snapshot).hashCode()
        "legacy" -> WatchProgressCodec.decodeEntries(legacy).hashCode()
        "continue" -> rows.continueWatchingEntries().hashCode()
        "posters" -> posters.fold(1) { hash, item ->
            31 * hash + WatchingState.isPosterWatched(watched, item).hashCode()
        }
        "calendar" -> calendar(mixed)
        "allChanged" -> calendar(changed)
        "streams", "cached" -> streams.fold(1) { hash, item ->
            val info = if (name == "streams") SmartStreamQuality.read(item) else SmartStreamQuality.cached(item)
            hash * 31 + info.toString().hashCode()
        }
        "ingest" -> {
            val timeline = SpeechTimeline()
            for (i in 0 until 8192) timeline.record(i, i % 256 / 255f)
            sink = timeline
            timeline.knownFrameCount()
        }
        "resume" -> {
            val range = audio.knownRange()!!
            val segments = audio.segments(maxFrames = 37_500)
            sink = segments
            range.hashCode() + segments.sumOf { it.knownFrames }
        }
        "mix" -> listOf("restore", "continue", "posters", "calendar", "streams", "resume", "save")
            .fold(1) { hash, case -> hash * 31 + applyAsInt(case) }
        else -> error(name)
    }
}
