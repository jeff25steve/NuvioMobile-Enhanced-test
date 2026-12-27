package com.nuvio.app.features.voice

/**
 * Single-word optimal string alignment (Hyyrö, 2002). One bit per UTF-16 code unit,
 * matching the scalar recurrence in LocalTitleMatcher, including adjacent swaps.
 * The query is immutable and all per-title state lives in local variables.
 */
internal class TitleAlignment private constructor(query: String) {
    private val length = query.length
    private val top = 1L shl (length - 1)
    private val ascii = LongArray(128)
    private val other = mutableMapOf<Char, Long>()

    init {
        query.forEachIndexed { index, c ->
            val bit = 1L shl index
            if (c.code < ascii.size) ascii[c.code] = ascii[c.code] or bit
            else other[c] = (other[c] ?: 0L) or bit
        }
    }

    fun distanceWithin(title: String, limit: Int): Int? {
        // Each column stores vertical differences (+1, -1) and the zero diagonal
        // differences. Only the bottom cell needs an explicit numeric distance.
        var positive = -1L
        var negative = 0L
        var diagonal = 0L
        var previousMatches = 0L
        var distance = length
        for (i in title.indices) {
            val c = title[i]
            val matches = if (c.code < ascii.size) ascii[c.code] else other[c] ?: 0L
            val swaps = ((diagonal.inv() and matches) shl 1) and previousMatches
            // Carry through runs of positive differences. Overflow past bit 63 is discarded.
            val carry = ((matches and positive) + positive) xor positive
            diagonal = carry or matches or negative or swaps
            previousMatches = matches
            val increase = negative or (diagonal or positive).inv()
            val decrease = diagonal and positive
            if (increase and top != 0L) distance++
            if (decrease and top != 0L) distance--
            // Each remaining code unit can reduce the distance by at most one.
            if (distance > limit + title.lastIndex - i) return null
            val shifted = (increase shl 1) or 1L
            positive = (decrease shl 1) or (diagonal or shifted).inv()
            negative = diagonal and shifted
        }
        return distance.takeIf { it <= limit }
    }

    companion object {
        // Shorter queries never enter fuzzy matching. Longer ones retain banded DP.
        fun compile(query: String): TitleAlignment? =
            if (query.length in 5..Long.SIZE_BITS) TitleAlignment(query) else null
    }
}
