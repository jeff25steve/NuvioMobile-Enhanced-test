package com.nuvio.app.features.voice

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceTitleDistanceTest {
    @Test
    fun fuzzyScoresAgreeWithFullMatrixAcrossWordBoundariesAndScripts() {
        val random = Random(231)
        for (length in listOf(5, 7, 13, 25, 31, 32, 33, 63, 64, 65, 80)) {
            for (alphabet in listOf("aabbcc", "東西山海", "ašαб東")) {
                val query = buildString { repeat(length) { append(alphabet.random(random)) } }
                val prepared = LocalTitleMatcher.prepareQuery(query)
                repeat(48) { sample ->
                    val title = StringBuilder(query)
                    repeat(1 + sample % (length * 16 / 100 + 2)) {
                        val index = random.nextInt(title.length - 1)
                        when (random.nextInt(4)) {
                            0 -> title[index] = alphabet.random(random)
                            1 -> title.insert(index, alphabet.random(random))
                            2 -> title.deleteAt(index)
                            else -> {
                                val first = title[index]
                                title[index] = title[index + 1]
                                title[index + 1] = first
                            }
                        }
                    }
                    val candidate = title.toString()
                    // Prefix suggestions have a separate policy outside fuzzy matching.
                    if (query.startsWith(candidate) || candidate.startsWith(query)) return@repeat
                    val distance = fullDistance(query, candidate)
                    val longest = maxOf(length, candidate.length)
                    val expected = if (distance <= longest * 16 / 100) {
                        ((longest - distance).toDouble() / longest * 1_000).toInt()
                    } else null
                    assertEquals(
                        expected,
                        LocalTitleMatcher.scorePreparedTitle(prepared, candidate, listOf(candidate)),
                        "query=$query candidate=$candidate distance=$distance",
                    )
                }
            }
        }
    }

    @Test
    fun adjacentSwapAtSignBitAndYearlessTitleRetainTheirScores() {
        val stem = "x".repeat(62)
        assertEquals(984, LocalTitleMatcher.scoreNormalizedTitle(stem + "yz", stem + "zy"))
        assertEquals(
            1_009,
            LocalTitleMatcher.scoreNormalizedTitle(stem + "yz 2026", stem + "zy", releaseYear = 2026),
        )
        // Same low seven bits as 'a'. A lossy character mask would accept this.
        assertEquals(null, LocalTitleMatcher.scoreNormalizedTitle("aaaaaaaa", "šššššššš"))
    }

    // Unbounded optimal string alignment reference. No bit masks, pruning or rolling rows.
    private fun fullDistance(a: String, b: String): Int {
        val costs = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> i + j } }
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val substitution = if (a[i - 1] == b[j - 1]) 0 else 1
                costs[i][j] = minOf(
                    costs[i - 1][j] + 1,
                    costs[i][j - 1] + 1,
                    costs[i - 1][j - 1] + substitution,
                )
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    costs[i][j] = minOf(costs[i][j], costs[i - 2][j - 2] + 1)
                }
            }
        }
        return costs[a.length][b.length]
    }
}
