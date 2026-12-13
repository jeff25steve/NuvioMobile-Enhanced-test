package com.nuvio.app.features.settings

import kotlinx.atomicfu.atomic

/**
 * Rejects delayed image metadata reads after a newer profile load or image update wins.
 */
internal class ThemeBackgroundImageLoadGeneration {
    private val value = atomic(0L)

    fun begin(): Long = value.incrementAndGet()

    fun invalidate(): Long = value.incrementAndGet()

    fun isCurrent(expected: Long): Boolean = value.value == expected
}
