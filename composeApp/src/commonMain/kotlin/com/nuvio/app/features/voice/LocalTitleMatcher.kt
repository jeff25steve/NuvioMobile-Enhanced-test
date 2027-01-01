package com.nuvio.app.features.voice

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

internal data class LocalTitleCandidate(
    val id: String,
    val type: String,
    val title: String,
    val artworkUrl: String? = null,
    val alternateTitles: List<String> = emptyList(),
    val preferredMetaProviderKey: String? = null,
    val releaseYear: Int? = null,
    val imdbRating: String? = null,
    val logoUrl: String? = null,
    val artworkFallbackUrls: List<String> = emptyList(),
) {
    val normalizedMediaType: String = LocalTitleMatcher.normalizeMediaType(type)
    /** Cached once per index revision; sorting must not lowercase on every comparison. */
    val lowercaseTitle: String = title.lowercase()
    val normalizedTitle: String = LocalTitleMatcher.normalize(title)
    val normalizedWords: Set<String> = LocalTitleMatcher.words(normalizedTitle)
    val normalizedSearchTitle: String = LocalTitleMatcher.normalizeForSearch(title)
    val searchWords: Set<String> = LocalTitleMatcher.words(normalizedSearchTitle)
    val normalizedSearchTitleVariants: List<String> = (
        sequenceOf(title) + alternateTitles.asSequence().take(8)
    )
        .map { LocalTitleMatcher.normalizeForSearch(it.take(160)) }
        .filter(String::isNotBlank)
        .distinct()
        .toList()
    /** Token boundaries are immutable for this candidate; compute them once at index build. */
    val normalizedSearchTitleVariantWords: List<List<String>> =
        normalizedSearchTitleVariants.map(LocalTitleMatcher::orderedWords)
    // Only explicit numeric suffixes incur a normalized alternate key; the
    // ordinary candidate has the shared empty list and no generated alias.
    val explicitSequelVariants: List<ExplicitVoiceSequelVariant> = run {
        val primary = explicitCatalogueSequelVariant(title)
        if (alternateTitles.isEmpty()) listOfNotNull(primary)
        else (listOfNotNull(primary) + alternateTitles.asSequence().take(8)
            .mapNotNull(::explicitCatalogueSequelVariant).toList()).distinctBy { it.normalizedTitle }
    }
    val identity: String
        get() = "$normalizedMediaType:${preferredMetaProviderKey ?: "local"}:$id"
}

/**
 * Select a small, stable spread of canonical local titles for native speech-context hints.
 * Sampling across the source-ordered index avoids letting the first catalogue section consume
 * the entire hint budget. No aliases or recognition output are introduced.
 */
internal fun buildVoiceSearchContextualPhrases(
    candidates: List<LocalTitleCandidate>,
    maxPhrases: Int = 100,
): List<String> {
    if (maxPhrases <= 0 || candidates.isEmpty()) return emptyList()
    // Apple's guidance favours short phrases that can be spoken without pausing.
    // Sample across the source-ordered catalogue so one Home carousel cannot crowd out
    // Library and downloaded titles. Preserve first-seen order as a deterministic tie-break.
    val unique = candidates.asSequence()
        .flatMap { candidate ->
            sequenceOf(candidate.title) + candidate.alternateTitles.asSequence()
        }
        .flatMap(::voiceSearchContextTerms)
        .map(String::trim)
        .filter { it.isNotBlank() && it.length <= 48 }
        .distinctBy(LocalTitleMatcher::normalize)
        .toList()
    if (unique.size <= maxPhrases) return unique
    val selected = ArrayList<String>(maxPhrases)
    repeat(maxPhrases) { slot ->
        val index = (slot.toLong() * unique.size / maxPhrases).toInt()
        selected += unique[index]
    }
    return selected
}

/**
 * Short contextual terms keep Apple's dictation hint budget focused. A multi-word title is
 * represented by short contiguous phrases rather than one long utterance-sized vocabulary item.
 */
internal fun voiceSearchContextTerms(title: String): List<String> {
    val words = title.trim().split(Regex("\\s+")).filter(String::isNotBlank)
    if (words.isEmpty()) return emptyList()
    val result = linkedSetOf<String>()
    // Prefer distinctive pairs and meaningful words; articles and conjunctions add little bias.
    if (title.trim().length <= 32) result += title.trim()
    words.forEachIndexed { index, word ->
        val normalizedWord = LocalTitleMatcher.normalize(word)
        // A standalone token is useful only when the entire title is one word. For
        // multi-word titles, individual generic words such as "Dark", "Home" or "Lost"
        // create more recognition bias than value; keep the complete title and distinctive pairs.
        if (words.size == 1 && normalizedWord.length >= 3 &&
            normalizedWord !in VOICE_SEARCH_CONTEXT_STOP_WORDS
        ) {
            result += word
        }
        if (index < words.lastIndex) {
            val next = words[index + 1]
            val first = normalizedWord
            val second = LocalTitleMatcher.normalize(next)
            if (first.length + second.length + 1 <= 32 &&
                first !in VOICE_SEARCH_CONTEXT_STOP_WORDS &&
                second !in VOICE_SEARCH_CONTEXT_STOP_WORDS
            ) {
                result += "$word $next"
            }
        }
    }
    return result.toList()
}

private val VOICE_SEARCH_CONTEXT_STOP_WORDS = setOf(
    "a", "an", "the", "and", "or", "of", "to", "in", "on", "at", "for", "from",
    "with", "by", "as", "is", "it", "its", "this", "that",
)

internal data class LocalTitleMatchScore(
    val candidate: LocalTitleCandidate,
    val score: Int,
)

/**
 * Generate only metadata-backed alternate speech forms. These are title words and contiguous
 * title bigrams already supplied by the catalogue, never guessed pronunciations.
 */
internal fun buildLocalTitleSpeechAliases(candidates: List<LocalTitleCandidate>): List<LocalTitleCandidate> =
    candidates.map { candidate ->
        candidate.copy(
            alternateTitles = candidate.alternateTitles.asSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinctBy(LocalTitleMatcher::normalize)
                .toList(),
        )
    }

internal data class ScoredLocalTitleCandidate(
    val candidate: LocalTitleCandidate,
    val score: Int,
)

internal sealed interface LocalTitleMatch {
    data class Found(val candidate: LocalTitleCandidate, val score: Int) : LocalTitleMatch
    data class Ambiguous(val candidates: List<ScoredLocalTitleCandidate>) : LocalTitleMatch
    data object NoMatch : LocalTitleMatch
}

/** Only candidates in the acceptance window can influence the match or chooser. */
internal fun <T> rankLocalVoiceScoreWindow(
    scored: List<Pair<T, Int>>,
    compareTies: Comparator<T>,
): List<Pair<T, Int>> {
    val bestScore = scored.maxOfOrNull { it.second } ?: return emptyList()
    if (bestScore < 820) return emptyList()
    return scored.filter { bestScore.toLong() - it.second < 35 }
        .sortedWith(
            compareByDescending<Pair<T, Int>> { it.second }
                .thenComparator { first, second -> compareTies.compare(first.first, second.first) },
        )
}

/**
 * Deterministic title matching only. No model, embedding, web search or remote metadata lookup.
 */
internal object LocalTitleMatcher {
    private val punctuationRegex = Regex("[^\\p{L}\\p{N}\\p{M}]+")
    private val whitespaceRegex = Regex("\\s+")

    internal data class PreparedQuery(
        val normalized: String,
        val words: List<String>,
        val confidence: Float?,
        val spokenYear: Int?,
        val yearlessTitle: String?,
        val yearlessWords: List<String>,
        val explicitSequel: ExplicitVoiceSequelKey? = null,
    ) {
        // Compile once per recognizer hypothesis, never per catalogue entry or alias.
        val alignment = TitleAlignment.compile(normalized)
        val yearlessAlignment = yearlessTitle?.let(TitleAlignment::compile)
        val allLongWords = words.all { it.length >= 4 }
        val distinctiveWordCount = words.count { it !in FUNCTION_WORDS && it.length >= 4 }
        val allLongYearlessWords = yearlessWords.all { it.length >= 4 }
        val distinctiveYearlessWordCount = yearlessWords.count { it !in FUNCTION_WORDS && it.length >= 4 }
    }

    internal fun prepareQuery(
        normalized: String,
        confidence: Float? = null,
        explicitSequel: ExplicitVoiceSequelKey? = null,
    ): PreparedQuery {
        val words = orderedWords(normalized)
        val spokenYear = trailingVoiceSearchYear(normalized)
        val yearlessTitle = spokenYear?.let { normalized.substringBeforeLast(' ').trim() }
        return PreparedQuery(
            normalized = normalized,
            words = words,
            confidence = confidence,
            spokenYear = spokenYear,
            yearlessTitle = yearlessTitle,
            yearlessWords = yearlessTitle?.let(::orderedWords).orEmpty(),
            explicitSequel = explicitSequel,
        )
    }
    fun match(
        spokenTitle: String,
        candidates: List<LocalTitleCandidate>,
        includeMovies: Boolean,
        includeTvShows: Boolean,
    ): LocalTitleMatch = match(
        spokenTitles = listOf(spokenTitle),
        candidates = candidates,
        includeMovies = includeMovies,
        includeTvShows = includeTvShows,
    )

    /**
     * Score every recognizer hypothesis against each indexed title and retain the strongest
     * title-level score. Android can return several on-device hypotheses for one utterance;
     * using only the first makes a single ASR wording error fatal.
     */
    fun match(
        spokenTitles: List<String>,
        candidates: List<LocalTitleCandidate>,
        includeMovies: Boolean,
        includeTvShows: Boolean,
        transcriptConfidenceScores: List<Float?> = emptyList(),
    ): LocalTitleMatch = matchInternal(
        spokenTitles = spokenTitles,
        candidates = candidates,
        includeMovies = includeMovies,
        includeTvShows = includeTvShows,
        transcriptConfidenceScores = transcriptConfidenceScores,
        checkCancellation = {},
    )

    /**
     * Cancellable variant for the live search path. A profile switch or user cancellation should
     * not leave a large local catalogue scan consuming a Default dispatcher thread.
     */
    suspend fun matchCancellable(
        spokenTitles: List<String>,
        candidates: List<LocalTitleCandidate>,
        includeMovies: Boolean,
        includeTvShows: Boolean,
        transcriptConfidenceScores: List<Float?> = emptyList(),
    ): LocalTitleMatch {
        val context = currentCoroutineContext()
        return matchInternal(
            spokenTitles = spokenTitles,
            candidates = candidates,
            includeMovies = includeMovies,
            includeTvShows = includeTvShows,
            transcriptConfidenceScores = transcriptConfidenceScores,
            checkCancellation = { context.ensureActive() },
        )
    }

    private fun matchInternal(
        spokenTitles: List<String>,
        candidates: List<LocalTitleCandidate>,
        includeMovies: Boolean,
        includeTvShows: Boolean,
        transcriptConfidenceScores: List<Float?>,
        checkCancellation: () -> Unit,
    ): LocalTitleMatch {
        checkCancellation()
        val queries = spokenTitles.mapIndexed { index, spokenTitle ->
            val normalized = normalizeForSearch(spokenTitle)
            val confidence = transcriptConfidenceScores.getOrNull(index)
                ?.takeIf { it in 0f..1f }
            Triple(normalized, confidence, explicitSpokenSequelKey(spokenTitle, normalized))
        }.asSequence()
            .filter { (normalized, _) -> normalized.length >= 3 }
            .distinctBy { it.first }
            .take(5)
            .map { (normalized, confidence, explicitSequel) -> prepareQuery(normalized, confidence, explicitSequel) }
            .toList()
        if (queries.isEmpty() || (!includeMovies && !includeTvShows)) {
            return LocalTitleMatch.NoMatch
        }

        var strongestKnownEvidence = 0
        val queryFloors = IntArray(queries.size)
        val sequelSuggestions = mutableListOf<ScoredLocalTitleCandidate>()
        val hasExplicitSequelQueries = queries.any { it.explicitSequel != null }
        val candidateTieOrder = compareByDescending<LocalTitleCandidate> { localTitleMetadataCompleteness(it) }
            .thenByDescending { it.releaseYear ?: Int.MIN_VALUE }
            .thenByDescending { formatVoiceSearchImdbRating(it.imdbRating)?.toDoubleOrNull() ?: -1.0 }
        fun sequelFallback(): LocalTitleMatch =
            if (sequelSuggestions.isEmpty()) LocalTitleMatch.NoMatch
            else LocalTitleMatch.Ambiguous(sequelSuggestions.sortedWith(
                compareByDescending<ScoredLocalTitleCandidate> { it.score }
                    .thenComparator { first, second -> candidateTieOrder.compare(first.candidate, second.candidate) },
            ))
        val evidence = candidates.asSequence()
            .filter { candidate ->
                checkCancellation()
                when (candidate.normalizedMediaType) {
                    "movie" -> includeMovies
                    "series" -> includeTvShows
                    else -> false
                }
            }
            .distinctBy(LocalTitleCandidate::identity)
            .mapNotNull { candidate ->
                var bestTitleScore = Int.MIN_VALUE
                var bestConfidence: Float? = null
                var sequelSuggestion = Int.MIN_VALUE
                candidate.normalizedSearchTitleVariants.forEachIndexed { variantIndex, normalized ->
                    checkCancellation()
                    val titleWords = candidate.normalizedSearchTitleVariantWords[variantIndex]
                    val explicitVariant = if (hasExplicitSequelQueries) {
                        candidate.explicitSequelVariants.firstOrNull { it.normalizedTitle == normalized }
                    } else null
                    queries.forEachIndexed queryLoop@ { index, query ->
                        val spokenSequel = query.explicitSequel
                        val catalogueSequel = explicitVariant?.key
                        if (spokenSequel != null && catalogueSequel != null &&
                            spokenSequel.normalizedBase == catalogueSequel.normalizedBase
                        ) {
                            // A one-character fuzzy match must not silently open
                            // a different explicitly named sequel.
                            if (spokenSequel.number != catalogueSequel.number) return@queryLoop
                            if (query.normalized != normalized) {
                                sequelSuggestion = maxOf(sequelSuggestion,
                                    applyTranscriptConfidence(930, query.confidence))
                            }
                            // Preserve genuine existing normal evidence for the
                            // same number; the new equivalence is fallback only.
                        }
                        val titleScore = scorePreparedTitleWithBaseFloor(
                            query = query,
                            normalizedCandidateTitle = normalized,
                            candidateWords = titleWords,
                            releaseYear = candidate.releaseYear,
                            // Only evidence strictly within 35 points of the strongest
                            // title can receive confidence bonus or enter the final chooser.
                            minimumBaseScore = queryFloors[index],
                        ) ?: Int.MIN_VALUE
                        if (
                            titleScore > bestTitleScore ||
                            (titleScore == bestTitleScore &&
                                (query.confidence ?: -1f) > (bestConfidence ?: -1f))
                        ) {
                            bestTitleScore = titleScore
                            bestConfidence = query.confidence
                            if (titleScore > strongestKnownEvidence) {
                                strongestKnownEvidence = titleScore
                                val floor = (titleScore - 34).coerceAtLeast(0)
                                queries.forEachIndexed { queryIndex, prepared ->
                                    queryFloors[queryIndex] = minimumBaseScore(floor, prepared.confidence)
                                }
                            }
                        }
                    }
                }
                if (sequelSuggestion != Int.MIN_VALUE) {
                    sequelSuggestions += ScoredLocalTitleCandidate(candidate, sequelSuggestion)
                }
                if (bestTitleScore == Int.MIN_VALUE || bestTitleScore < strongestKnownEvidence - 34) null
                else Triple(candidate, bestTitleScore, bestConfidence)
            }
            .toList()

        val strongestTitleEvidence = evidence.maxOfOrNull { it.second }
            ?: return sequelFallback()
        val scored = evidence.map { (candidate, titleScore, confidence) ->
            // Confidence may separate near-identical title candidates, but is ignored when the
            // underlying title evidence differs by 35 points or more.
            val confidenceTieBreak = if (strongestTitleEvidence - titleScore < 35) {
                ((confidence ?: 0f) * TRANSCRIPT_CONFIDENCE_TIE_BREAK_POINTS).toInt()
            } else {
                0
            }
            candidate to (titleScore + confidenceTieBreak)
        }
        // Rank only the candidates that can affect the decision. Weak or distant matches
        // cannot open the chooser, and their metadata tie-breaks cannot change its order.
        val nearMatches = rankLocalVoiceScoreWindow(
            scored,
            candidateTieOrder,
        )

        // Candidate identity was deduplicated before scoring. Keep distinct catalog entries
        // with the same normalized title so genuine ties can be surfaced as ambiguous.
        val best = nearMatches.firstOrNull() ?: return sequelFallback()
        if (nearMatches.size > 1) {
            // Multiple releases of the same canonical title are not a genuine title ambiguity
            // when the catalogue supplies distinct release years. The stable ranking above
            // already prefers complete metadata and then the newest verified release year.
            // Keep same-title entries ambiguous when no distinct release-year evidence exists.
            val sameTitleReleaseVersions = nearMatches.all { (candidate, _) ->
                candidate.normalizedMediaType == best.first.normalizedMediaType &&
                    normalizeForSearch(candidate.title) == normalizeForSearch(best.first.title)
            } && nearMatches.mapNotNull { it.first.releaseYear }.distinct().size > 1
            if (!sameTitleReleaseVersions) {
                return LocalTitleMatch.Ambiguous(
                    nearMatches.map { (candidate, score) -> ScoredLocalTitleCandidate(candidate, score) },
                )
            }
        }
        return LocalTitleMatch.Found(best.first, best.second)
    }

    private fun localTitleMetadataCompleteness(candidate: LocalTitleCandidate): Int = listOf(
        candidate.releaseYear != null,
        formatVoiceSearchImdbRating(candidate.imdbRating) != null,
        !candidate.artworkUrl.isNullOrBlank() || candidate.artworkFallbackUrls.isNotEmpty(),
        !candidate.logoUrl.isNullOrBlank(),
    ).count { it }

    internal fun normalize(value: String): String = foldLatinSearchDiacritics(
        foldSearchCompatibilityCharacters(value),
    )
        .lowercase()
        .replace(punctuationRegex, " ")
        .trim()
        .replace(whitespaceRegex, " ")

    /**
     * Fold compatibility characters that commonly appear in imported media titles and dictation.
     * Full-width Latin letters/digits map to ASCII; Unicode spacing variants map to one space.
     * This is deliberately narrow rather than applying destructive script-wide transliteration.
     */
    private fun foldSearchCompatibilityCharacters(value: String): String = buildString(value.length) {
        value.forEach { character ->
            when {
                character.code in FULL_WIDTH_ASCII_START..FULL_WIDTH_ASCII_END ->
                    append((character.code - FULL_WIDTH_ASCII_OFFSET).toChar())
                character.code in UNICODE_SEARCH_SPACES ->
                    append(' ')
                character in CURLY_APOSTROPHES ->
                    append('\'')
                else -> append(character)
            }
        }
    }

    private val CURLY_APOSTROPHES = setOf('\u2018', '\u2019', '\u201B', '\u02BC')
    private val UNICODE_SEARCH_SPACES = setOf(0x00A0, 0x2007, 0x202F, 0x3000)
    private const val FULL_WIDTH_ASCII_START = 0xFF01
    private const val FULL_WIDTH_ASCII_END = 0xFF5E
    private const val FULL_WIDTH_ASCII_OFFSET = 0xFEE0

    /**
     * Fold common Latin accents without dropping letters from other scripts. Also remove
     * combining marks so precomposed and decomposed forms of the same word compare equally.
     */
    private fun foldLatinSearchDiacritics(value: String): String = buildString(value.length) {
        var followsLatinBase = false
        for (character in value) {
            val lower = character.lowercaseChar()
            val folded = when (lower) {
                'à', 'á', 'â', 'ã', 'ä', 'å', 'ā', 'ă', 'ą', 'ǎ' -> "a"
                'æ' -> "ae"
                'ç', 'ć', 'ĉ', 'ċ', 'č' -> "c"
                'ď', 'đ' -> "d"
                'è', 'é', 'ê', 'ë', 'ē', 'ĕ', 'ė', 'ę', 'ě' -> "e"
                'ĝ', 'ğ', 'ġ', 'ģ' -> "g"
                'ĥ', 'ħ' -> "h"
                'ì', 'í', 'î', 'ï', 'ĩ', 'ī', 'ĭ', 'į', 'ı' -> "i"
                'ĵ' -> "j"
                'ķ' -> "k"
                'ĺ', 'ļ', 'ľ', 'ŀ', 'ł' -> "l"
                'ñ', 'ń', 'ņ', 'ň', 'ŋ' -> "n"
                'ò', 'ó', 'ô', 'õ', 'ö', 'ø', 'ō', 'ő', 'ǒ' -> "o"
                'œ' -> "oe"
                'ŕ', 'ř' -> "r"
                'ś', 'ŝ', 'ş', 'š' -> "s"
                'ß' -> "ss"
                'ţ', 'ť', 'ŧ' -> "t"
                'þ' -> "th"
                'ð' -> "d"
                'ù', 'ú', 'û', 'ü', 'ũ', 'ū', 'ŭ', 'ů', 'ű', 'ų' -> "u"
                'ŵ' -> "w"
                'ý', 'ÿ', 'ŷ' -> "y"
                'ź', 'ż', 'ž' -> "z"
                else -> null
            }
            if (folded != null) {
                append(folded)
                followsLatinBase = true
            } else {
                when (character.category) {
                    CharCategory.NON_SPACING_MARK,
                    CharCategory.COMBINING_SPACING_MARK,
                    CharCategory.ENCLOSING_MARK -> if (!followsLatinBase) append(lower)
                    else -> {
                        append(lower)
                        followsLatinBase = lower in 'a'..'z'
                    }
                }
            }
        }
    }

    internal fun words(normalizedValue: String): Set<String> =
        if (normalizedValue.isBlank()) emptySet() else normalizedValue.split(' ').toSet()

    /**
     * Voice queries commonly omit grammatical articles ("Hunger Games" for "The Hunger Games").
     * Strip only a leading English article from both sides; keep the canonical display title.
     */
    internal fun normalizeForSearch(value: String): String {
        val normalized = normalize(value)
        return when {
            normalized.startsWith("the ") -> normalized.removePrefix("the ")
            normalized.startsWith("a ") -> normalized.removePrefix("a ")
            normalized.startsWith("an ") -> normalized.removePrefix("an ")
            else -> normalized
        }
    }

    internal fun scoreTitle(
        spokenTitle: String,
        candidateTitle: String,
        transcriptConfidence: Float? = null,
    ): Int? = scoreNormalizedTitle(
        normalizedQuery = normalizeForSearch(spokenTitle),
        normalizedCandidateTitle = normalizeForSearch(candidateTitle),
        transcriptConfidence = transcriptConfidence,
    )

    internal fun scoreNormalizedTitle(
        normalizedQuery: String,
        normalizedCandidateTitle: String,
        transcriptConfidence: Float? = null,
        allowPrefixSuggestions: Boolean = false,
        releaseYear: Int? = null,
    ): Int? {
        if (normalizedQuery.length < 2 || normalizedCandidateTitle.isBlank()) return null
        return scorePreparedTitle(
            query = prepareQuery(normalizedQuery, transcriptConfidence),
            normalizedCandidateTitle = normalizedCandidateTitle,
            candidateWords = orderedWords(normalizedCandidateTitle),
            allowPrefixSuggestions = allowPrefixSuggestions,
            releaseYear = releaseYear,
        )
    }

    internal fun scorePreparedTitle(
        query: PreparedQuery,
        normalizedCandidateTitle: String,
        candidateWords: List<String>,
        allowPrefixSuggestions: Boolean = false,
        releaseYear: Int? = null,
        minimumTitleScore: Int = 0,
    ): Int? = scorePreparedTitleWithBaseFloor(
        query, normalizedCandidateTitle, candidateWords, allowPrefixSuggestions, releaseYear,
        minimumBaseScore(minimumTitleScore, query.confidence),
    )

    private fun minimumBaseScore(minimumTitleScore: Int, confidence: Float?): Int =
        if (minimumTitleScore <= 820) 0 else if (confidence != null && confidence in 0f..1f) {
            ((minimumTitleScore - confidence * 1_000f * TRANSCRIPT_CONFIDENCE_WEIGHT) /
                (1f - TRANSCRIPT_CONFIDENCE_WEIGHT)).toInt() - 1
        } else {
            minimumTitleScore
        }

    private fun scorePreparedTitleWithBaseFloor(
        query: PreparedQuery,
        normalizedCandidateTitle: String,
        candidateWords: List<String>,
        allowPrefixSuggestions: Boolean = false,
        releaseYear: Int? = null,
        minimumBaseScore: Int,
    ): Int? {
        val normalizedQuery = query.normalized
        if (normalizedQuery.length < 2 || normalizedCandidateTitle.isBlank()) return null
        val queryWords = query.words
        val titleWords = candidateWords
        val prefixSuggestionScore = if (
            allowPrefixSuggestions &&
            queryWords.isNotEmpty() &&
            titleWords.size > queryWords.size &&
            titleWords.take(queryWords.size) == queryWords
        ) 900 else Int.MIN_VALUE
        val alignmentScore = score(
            normalizedQuery, queryWords, query.alignment, normalizedCandidateTitle, titleWords, minimumBaseScore,
        ) ?: Int.MIN_VALUE
        // Ordered containment can never score above 950. Skip it only when no
        // possible result can change this title's eligible score.
        val containmentScore = if (minimumBaseScore <= 950 && alignmentScore < 950) {
            scoreContainedTitleWords(queryWords, titleWords, query.allLongWords, query.distinctiveWordCount) ?: Int.MIN_VALUE
        } else {
            Int.MIN_VALUE
        }
        val fullTitleScore = maxOf(alignmentScore, containmentScore, prefixSuggestionScore)

        // A spoken trailing year is disambiguation evidence only when the catalogue confirms it.
        // It can rescue a strong title match where the year isn't part of the canonical title,
        // but never strips a numeric title token without independent title evidence.
        val yearlessScore = if (query.spokenYear != null && releaseYear == query.spokenYear) {
            val titleQuery = query.yearlessTitle.orEmpty()
            val titleWordsWithoutYear = query.yearlessWords
            if (titleQuery.length >= 3 && titleWordsWithoutYear.isNotEmpty()) {
                val yearlessAlignmentScore = score(
                    titleQuery, titleWordsWithoutYear, query.yearlessAlignment, normalizedCandidateTitle,
                    titleWords, minimumBaseScore - 25,
                ) ?: Int.MIN_VALUE
                val yearlessContainmentScore = if (minimumBaseScore - 25 <= 950 && yearlessAlignmentScore < 950) {
                    scoreContainedTitleWords(titleWordsWithoutYear, titleWords, query.allLongYearlessWords, query.distinctiveYearlessWordCount) ?: Int.MIN_VALUE
                } else {
                    Int.MIN_VALUE
                }
                maxOf(yearlessAlignmentScore, yearlessContainmentScore).takeIf { it >= 820 }
            } else {
                null
            }
        } else {
            null
        }
        val yearBoostedScore = yearlessScore?.plus(25) ?: Int.MIN_VALUE
        val baseScore = maxOf(fullTitleScore, yearBoostedScore)
            .takeIf { it != Int.MIN_VALUE }
            ?: return null
        return applyTranscriptConfidence(baseScore, query.confidence)
    }

    internal fun trailingVoiceSearchYear(normalizedQuery: String): Int? {
        if (' ' !in normalizedQuery) return null
        return normalizedQuery.substringAfterLast(' ')
            .toIntOrNull()
            ?.takeIf { it in 1888..2199 }
    }

    /**
     * ASR frequently drops a quiet article or conjunction around a correctly heard title noun.
     * Accept a contiguous ordered sequence of title words at a conservative score only when it
     * contains a distinctive word (>=4 letters). This is not a token-bag match and cannot reorder
     * words or promote a single generic article to a title.
     */
    private fun scoreContainedTitleWords(
        queryWords: List<String>,
        titleWords: List<String>,
        allLongWords: Boolean,
        distinctiveWords: Int,
    ): Int? {
        if (queryWords.isEmpty() || titleWords.size < 2) return null
        if (
            allLongWords &&
            areOnlyFunctionWordsOmitted(queryWords, titleWords)
        ) {
            return if (queryWords.size >= 2) 950 else 835
        }

        // Some canonical titles prepend a franchise marker that speech commonly omits.
        // Accept only a complete, distinctive three-or-more-word suffix with at least two
        // meaningful words, and only when at most two leading tokens were omitted.
        val omittedPrefixCount = titleWords.size - queryWords.size
        if (
            queryWords.size >= 3 &&
            omittedPrefixCount in 1..2 &&
            distinctiveWords >= 2 &&
            queryWords.indices.all { queryWords[it] == titleWords[omittedPrefixCount + it] }
        ) return 930
        return null
    }

    /**
     * Confidence is a small tie-break signal, not a replacement for title evidence.
     * A 2% contribution keeps a weak ASR hypothesis from overriding a clearly better title match.
     */
    private fun applyTranscriptConfidence(baseScore: Int, confidence: Float?): Int {
        val validConfidence = confidence?.takeIf { it in 0f..1f } ?: return baseScore
        return (
            baseScore * (1f - TRANSCRIPT_CONFIDENCE_WEIGHT) +
                validConfidence * 1_000f * TRANSCRIPT_CONFIDENCE_WEIGHT
            ).toInt()
    }

    private const val TRANSCRIPT_CONFIDENCE_WEIGHT = 0.02f
    private const val TRANSCRIPT_CONFIDENCE_TIE_BREAK_POINTS = 60f

    private fun score(
        query: String,
        queryWords: List<String>,
        alignment: TitleAlignment?,
        title: String,
        titleWords: List<String>,
        minimumFuzzyScore: Int = 0,
    ): Int? {
        if (query == title) return 1_000

        if (queryWords == titleWords) return 975

        // A prefix is not a complete title when it silently drops distinctive sequel/franchise
        // words. Function-word omissions are handled separately by ordered containment below.
        if (title.startsWith(query) && query.length >= 4) {
            return if (titleWords.size == queryWords.size) 930 else null
        }
        if (query.startsWith(title) && title.length >= 5) return null

        if (query.length < 5) return null
        val longest = maxOf(query.length, title.length)
        // A similarity threshold of 0.84 permits at most 16% edit distance.
        if (minimumFuzzyScore > 1_000) return null
        // Fuzzy score is floor(1000 * (longest - distance) / longest). Convert
        // the required score to a conservative integral edit budget. Equal
        // strings have returned above, so a zero budget needs no alignment.
        val defaultDistance = longest * 16 / 100
        val maximumDistance = if (minimumFuzzyScore <= 840) defaultDistance else {
            val scoreBudget = longest.toLong() * (1_000 - minimumFuzzyScore).toLong() / 1_000
            minOf(defaultDistance, scoreBudget.toInt())
        }
        if (maximumDistance == 0 || abs(query.length - title.length) > maximumDistance) return null
        val distance = if (alignment != null) {
            alignment.distanceWithin(title, maximumDistance)
        } else {
            levenshteinWithinDistance(query, title, maximumDistance)
        } ?: return null
        val similarity = (longest - distance).toDouble() / longest.toDouble()
        return (similarity * 1_000).toInt()
    }

    internal fun orderedWords(normalizedValue: String): List<String> =
        if (normalizedValue.isBlank()) emptyList() else normalizedValue.split(' ')

    /**
     * Preserve spoken token order and allow only omitted grammatical function words.
     * Extra distinctive title words are not silently treated as a complete title match.
     */
    private fun areOnlyFunctionWordsOmitted(
        queryWords: List<String>,
        titleWords: List<String>,
    ): Boolean {
        if (queryWords.isEmpty()) return false
        var queryIndex = 0
        for (titleWord in titleWords) {
            if (queryIndex < queryWords.size && titleWord == queryWords[queryIndex]) {
                queryIndex++
            } else if (titleWord !in FUNCTION_WORDS) {
                return false
            }
        }
        return queryIndex == queryWords.size
    }

    private val FUNCTION_WORDS = setOf(
        "a", "an", "the", "and", "or", "but", "of", "to", "in", "on", "at",
        "for", "from", "with", "by", "as", "into", "over", "under",
    )

    /**
     * Banded optimal-string-alignment distance. In addition to insertions, deletions and
     * substitutions, a single adjacent transposition costs one edit (common in ASR output).
     * Three rolling rows keep memory linear and the diagonal band preserves the existing cutoff.
     */
    private fun levenshteinWithinDistance(
        left: String,
        right: String,
        maximumDistance: Int,
    ): Int? {
        val outsideBand = maximumDistance + 1
        var twoRowsBack = IntArray(right.length + 1) { outsideBand }
        var previous = IntArray(right.length + 1) { minOf(it, outsideBand) }
        var current = IntArray(right.length + 1) { outsideBand }

        for (i in left.indices) {
            val row = i + 1
            val startColumn = maxOf(1, row - maximumDistance)
            val endColumn = minOf(right.length, row + maximumDistance)

            current[0] = if (row <= maximumDistance) row else outsideBand
            if (startColumn > 1) current[startColumn - 1] = outsideBand

            var rowMinimum = current[0]
            for (column in startColumn..endColumn) {
                val substitution = previous[column - 1] +
                    if (left[i] == right[column - 1]) 0 else 1
                val deletion = previous[column] + 1
                val insertion = current[column - 1] + 1
                var distance = minOf(substitution, deletion, insertion)

                if (
                    i > 0 &&
                    column > 1 &&
                    left[i] == right[column - 2] &&
                    left[i - 1] == right[column - 1]
                ) {
                    distance = minOf(distance, twoRowsBack[column - 2] + 1)
                }

                current[column] = distance
                rowMinimum = minOf(rowMinimum, distance)
            }

            if (endColumn < right.length) current[endColumn + 1] = outsideBand
            if (rowMinimum > maximumDistance) return null

            val recycled = twoRowsBack
            twoRowsBack = previous
            previous = current
            current = recycled
        }

        return previous[right.length].takeIf { it <= maximumDistance }
    }

    internal fun normalizeMediaType(type: String): String = when (
        type.trim().lowercase().replace(" ", "").replace("_", "")
    ) {
        "movie", "film" -> "movie"
        "series", "show", "tv", "tvshow" -> "series"
        else -> type.trim().lowercase()
    }
}
