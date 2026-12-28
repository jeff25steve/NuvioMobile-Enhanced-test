package com.nuvio.app.features.player.skip

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.isEpisodeReleaseAired
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration

object PlayerNextEpisodeRules {

    /** Adds a look-ahead without allowing a large media position to wrap negative. */
    internal fun preloadPositionMs(positionMs: Long, preloadLeadMs: Long): Long = when {
        preloadLeadMs > 0L && positionMs > Long.MAX_VALUE - preloadLeadMs -> Long.MAX_VALUE
        preloadLeadMs < 0L && positionMs < Long.MIN_VALUE - preloadLeadMs -> Long.MIN_VALUE
        else -> positionMs + preloadLeadMs
    }

    fun resolveNextEpisode(
        videos: List<MetaVideo>,
        currentSeason: Int?,
        currentEpisode: Int?,
    ): MetaVideo? {
        if (currentSeason == null || currentEpisode == null) return null
        var foundCurrent = false
        var next: MetaVideo? = null
        var nextSeason = Int.MAX_VALUE
        var nextEpisode = Int.MAX_VALUE
        for (video in videos) {
            val season = video.season ?: continue
            val episode = video.episode ?: continue
            if (season < currentSeason || (season == currentSeason && episode < currentEpisode)) continue
            if (season == currentSeason && episode == currentEpisode) {
                // Provider aliases for the current logical episode are not a successor.
                foundCurrent = true
                continue
            }
            if (next == null || season < nextSeason || (season == nextSeason && episode < nextEpisode)) {
                next = video
                nextSeason = season
                nextEpisode = episode
            }
        }
        return if (foundCurrent) next else null
    }

    fun shouldShowNextEpisodeCard(
        positionMs: Long,
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
    ): Boolean = compileCardTiming(
        durationMs, skipIntervals, thresholdMode, thresholdPercent, thresholdMinutesBeforeEnd,
    )(positionMs)

    /**
     * Resolve the static timeline and settings once. The position predicate keeps the exact
     * arithmetic and boundaries of the direct rule, including percentage division.
     */
    internal fun compileCardTiming(
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
    ): (Long) -> Boolean {
        if (isShortPlaceholderDuration(durationMs)) return { false }
        val outroSegments = skipIntervals.filter {
            it.type in OUTRO_SEGMENT_TYPES &&
                (durationMs <= 0L || it.startTime * 1_000.0 < durationMs)
        }

        if (outroSegments.isNotEmpty()) {
            if (durationMs <= 0L) return { false }

            // Use the same post-credits detection as the skip button so the
            // next-episode card never appears over a post-credits scene.
            val latestOutro = outroSegments.maxByOrNull { it.endTime }
            val postCreditsScene = latestOutro?.findFollowingPostCreditsScene(skipIntervals, durationMs)

            if (postCreditsScene != null) {
                val sceneEndMs = (postCreditsScene.endTime * 1_000.0).toLong()
                    .coerceAtMost(durationMs)
                val userTriggerMs = userThresholdPositionMs(
                    durationMs, thresholdMode, thresholdPercent, thresholdMinutesBeforeEnd
                )
                val isHeuristic = postCreditsScene.provider == "heuristic"
                val sceneDurationMs = sceneEndMs - (postCreditsScene.startTime * 1_000.0).toLong()
                val userThresholdFromEndMs = durationMs - userTriggerMs
                return if (isHeuristic && sceneDurationMs < userThresholdFromEndMs) {
                    { false }
                } else if (isHeuristic) {
                    { positionMs -> positionMs >= userTriggerMs }
                } else {
                    val triggerMs = maxOf(sceneEndMs, userTriggerMs)
                    val matches: (Long) -> Boolean = { positionMs -> positionMs >= triggerMs }
                    matches
                }
            }

            val latestOutroEndMs = (outroSegments.maxOf { it.endTime } * 1_000.0).toLong()
            val postOutroGapMs = durationMs - latestOutroEndMs

            // Calculate the user's configured threshold as milliseconds from end.
            val userThresholdMs = when (thresholdMode) {
                NextEpisodeThresholdMode.PERCENTAGE -> {
                    val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
                    ((1.0 - clampedPercent / 100.0) * durationMs).toLong()
                }
                NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
                    val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
                    (clampedMinutes * 60_000f).toLong()
                }
            }

            if (postOutroGapMs <= userThresholdMs) {
                // Outro ends close to the file end — fire at earliest outro start.
                val startTime = outroSegments.minOf { it.startTime }
                return { positionMs -> positionMs / 1_000.0 >= startTime }
            }
        }

        // Fallback to the settings threshold when no suitable outro data exists.
        if (durationMs <= 0L) return { false }
        return when (thresholdMode) {
            NextEpisodeThresholdMode.PERCENTAGE -> {
                val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
                val threshold = clampedPercent / 100.0
                val matches: (Long) -> Boolean = { positionMs -> (positionMs.toDouble() / durationMs.toDouble()) >= threshold }
                matches
            }
            NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
                val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
                val thresholdMs = (clampedMinutes * 60_000f).toLong()
                val matches: (Long) -> Boolean = { positionMs -> durationMs - positionMs <= thresholdMs }
                matches
            }
        }
    }

    /**
     * Earliest point at which the outro skip action would skip to post-credits.
     * Preloading from this point avoids starting source discovery only when the skip button appears.
     */
    internal fun postCreditsSkipStartMs(
        skipIntervals: List<SkipInterval>,
        durationMs: Long,
    ): Long? =
        skipIntervals
            .filter {
                it.startTime.isFinite() &&
                    it.internalSkipAction(skipIntervals, durationMs)?.skipsToPostCredits == true
            }
            .minOfOrNull { (it.startTime * 1_000.0).toLong() }

    /**
     * How far a movie is into its ending, for the More Like This card:
     * 0 = not yet, 1 = last 4 minutes, 2 = last 30 seconds, 3 = playback ended.
     * The card shows while the stage is above the one the user last dismissed it at, so a
     * dismissal in the 4-minute window brings it back at 30 seconds, and it always returns
     * when playback really ends.
     */
    fun movieRecommendationStage(positionMs: Long, durationMs: Long, isEnded: Boolean): Int {
        if (isEnded) return MOVIE_RECOMMENDATION_STAGE_ENDED
        if (durationMs <= 0L) return 0
        val remainingMs = durationMs - positionMs
        return when {
            remainingMs <= MOVIE_RECOMMENDATION_FINAL_MS -> 2
            remainingMs <= MOVIE_RECOMMENDATION_FIRST_MS -> 1
            else -> 0
        }
    }

    const val MOVIE_RECOMMENDATION_STAGE_ENDED = 3
    private const val MOVIE_RECOMMENDATION_FIRST_MS = 4L * 60_000L
    private const val MOVIE_RECOMMENDATION_FINAL_MS = 30_000L

    fun hasEpisodeAired(raw: String?): Boolean =
        hasEpisodeAired(raw, EpisodeReleaseDatePlatform.nowEpochMs())

    internal fun hasEpisodeAired(raw: String?, nowEpochMs: Long): Boolean =
        isEpisodeReleaseAired(raw, nowEpochMs) ?: true

    val OUTRO_SEGMENT_TYPES = setOf("outro", "ed", "mixed-ed")

    private const val POST_CREDITS_GAP_MS = 5_000L

    private fun SkipInterval.findFollowingPostCreditsScene(
        intervals: List<SkipInterval>,
        durationMs: Long,
    ): SkipInterval? {
        if (type !in OUTRO_SEGMENT_TYPES) return null
        val explicit = intervals.filter {
            it.type.trim().lowercase() == "post-credits" &&
                it.startTime.isFinite() && it.endTime.isFinite() &&
                it.startTime >= endTime && it.endTime > it.startTime &&
                (durationMs <= 0L || it.startTime * 1000.0 < durationMs)
        }.minByOrNull { it.startTime }
        if (explicit != null) return explicit
        if (durationMs > 0L) {
            val creditsEndMs = (endTime * 1000.0).toLong()
            val gapMs = durationMs - creditsEndMs
            if (gapMs > POST_CREDITS_GAP_MS) {
                return SkipInterval(
                    startTime = endTime,
                    endTime = durationMs / 1000.0,
                    type = "post-credits",
                    provider = "heuristic",
                )
            }
        }
        return null
    }

    private fun userThresholdPositionMs(
        durationMs: Long,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
    ): Long = when (thresholdMode) {
        NextEpisodeThresholdMode.PERCENTAGE -> {
            val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
            kotlin.math.ceil(durationMs * (clampedPercent / 100.0)).toLong()
        }
        NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
            val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
            durationMs - (clampedMinutes * 60_000f).toLong()
        }
    }
}

/** A runtime-owned timing plan; preload-specific work is not done until requested. */
internal class NextEpisodeTimingPlan(
    private val evaluate: (Long) -> Boolean,
    postCredits: () -> Long?,
) {
    fun shouldShowCard(positionMs: Long): Boolean = evaluate(positionMs)

    val postCreditsStartMs: Long? by lazy(LazyThreadSafetyMode.NONE) { postCredits() }
}

/**
 * Main-confined, one-entry cache. The runtime replaces its immutable skip interval lists
 * when metadata changes; position ticks never change the static inputs.
 */
internal class NextEpisodeTimingCache {
    private class Entry(
        val durationMs: Long,
        val intervals: List<SkipInterval>,
        val mode: NextEpisodeThresholdMode,
        val percentBits: Int,
        val minutesBits: Int,
        val plan: NextEpisodeTimingPlan,
    )

    private var entry: Entry? = null

    fun plan(
        durationMs: Long,
        intervals: List<SkipInterval>,
        mode: NextEpisodeThresholdMode,
        percent: Float,
        minutes: Float,
    ): NextEpisodeTimingPlan {
        val percentBits = percent.toRawBits()
        val minutesBits = minutes.toRawBits()
        val previous = entry
        if (previous != null && previous.durationMs == durationMs &&
            previous.intervals === intervals && previous.mode == mode &&
            previous.percentBits == percentBits && previous.minutesBits == minutesBits
        ) return previous.plan

        val plan = NextEpisodeTimingPlan(
            evaluate = PlayerNextEpisodeRules.compileCardTiming(durationMs, intervals, mode, percent, minutes),
            postCredits = { PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, durationMs) },
        )
        entry = Entry(durationMs, intervals, mode, percentBits, minutesBits, plan)
        return plan
    }
}
