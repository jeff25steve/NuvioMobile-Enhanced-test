package com.nuvio.app.features.player

import androidx.media3.common.Tracks

/**
 * A manual audio selection picks a language/role group, not format zero. Keep the
 * engine's already selected playable representations (including an existing
 * adaptive set). Otherwise choose a supported format without inventing a new
 * adaptive set or bypassing the selector's compatibility constraints.
 */
internal fun explicitAudioTrackGroupOverrideIndices(group: Tracks.Group): List<Int> {
    if (group.length == 1) return listOf(0)
    val supported = (0 until group.length).filter { group.isTrackSupported(it) }
    if (supported.isEmpty()) return listOf(0) // Preserve the existing decoder fallback.
    val selectedSupported = supported.filter { group.isTrackSelected(it) }
    if (selectedSupported.isEmpty()) return listOf(supported.first())
    return if (group.isAdaptiveSupported) selectedSupported else listOf(selectedSupported.first())
}
