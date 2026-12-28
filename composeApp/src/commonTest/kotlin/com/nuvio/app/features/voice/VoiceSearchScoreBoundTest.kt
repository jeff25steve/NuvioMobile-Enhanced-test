package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.random.Random

class VoiceSearchScoreBoundTest {
    @Test
    fun lowFuzzyScoreCannotEnterKnownStrongWindow() {
        val query = LocalTitleMatcher.prepareQuery("blade runnar")
        val candidate = "blade runner"
        val words = LocalTitleMatcher.orderedWords(candidate)
        assertTrue(LocalTitleMatcher.scorePreparedTitle(query, candidate, words)!! < 966)
        assertNull(LocalTitleMatcher.scorePreparedTitle(query, candidate, words, minimumTitleScore = 966))
    }

    @Test
    fun exactYearAndFunctionWordEvidenceAreNotLost() {
        val queries = listOf("blade runner", "blade runner 1982", "lord rings")
        val candidates = listOf("blade runner", "blade runner", "lord of rings")
        for (i in queries.indices) {
            val query = LocalTitleMatcher.prepareQuery(queries[i], 0.8f)
            val title = candidates[i]
            val words = LocalTitleMatcher.orderedWords(title)
            val oracle = LocalTitleMatcher.scorePreparedTitle(query, title, words, releaseYear = 1982)
            assertEquals(oracle, LocalTitleMatcher.scorePreparedTitle(query, title, words, releaseYear = 1982, minimumTitleScore = if (i == 2) 940 else 966))
        }
    }

    @Test
    fun tightenedEditLimitPreservesEveryPotentiallyRelevantScore() {
        val random = Random(727)
        repeat(5_000) {
            val title = List(random.nextInt(5, 95)) { "abcdef ghijklmn"[random.nextInt(15)] }
                .joinToString("").trim().replace(Regex(" +"), " ")
            val queryText = title.toMutableList().apply {
                repeat(random.nextInt(0, 7)) {
                    if (isNotEmpty()) {
                        val index = random.nextInt(size)
                        when (random.nextInt(4)) {
                            0 -> this[index] = 'z'
                            1 -> removeAt(index)
                            2 -> add(index, 'z')
                            else -> if (index + 1 < size) {
                                val first = this[index]
                                this[index] = this[index + 1]
                                this[index + 1] = first
                            }
                        }
                    }
                }
            }.joinToString("")
            val confirmedYear = random.nextBoolean()
            val year = if (confirmedYear) 1982 else null
            val confidence = listOf(null, 0f, 0.37f, 1f).random(random)
            val query = LocalTitleMatcher.prepareQuery(
                LocalTitleMatcher.normalizeForSearch(queryText + if (confirmedYear) " 1982" else ""),
                confidence,
            )
            val words = LocalTitleMatcher.orderedWords(title)
            val oracle = LocalTitleMatcher.scorePreparedTitle(query, title, words, releaseYear = year)
            val minimum = random.nextInt(760, 1026)
            val bounded = LocalTitleMatcher.scorePreparedTitle(query, title, words, releaseYear = year, minimumTitleScore = minimum)
            if (oracle != null && oracle >= minimum) assertEquals(oracle, bounded, "floor=$minimum")
            else if (bounded != null) assertTrue(bounded <= (oracle ?: Int.MIN_VALUE))
        }
    }
}
