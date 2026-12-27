package com.nuvio.app.features.player.anime

import com.nuvio.app.features.player.AnimeSharpenModeBalanced
import com.nuvio.app.features.player.AnimeSharpenModePerformance
import com.nuvio.app.features.player.AnimeSharpenModeQuality
import kotlin.test.Test
import kotlin.test.assertEquals

class AnimeShaderSelectionTest {
    private val modes = listOf(AnimeSharpenModeQuality, AnimeSharpenModeBalanced, AnimeSharpenModePerformance)

    @Test
    fun qualityChangesOnlyAffectAnEnabledAnimeShaderSelection() {
        val active = modes.map { selectAnimeShaders(false, true, it) }
        assertEquals(3, active.distinct().size)
        assertEquals(1, modes.map { selectAnimeShaders(false, false, it) }.distinct().size)
        assertEquals(1, active.map { it.forContent(false) }.distinct().size)
        assertEquals(active.first(), active.first().forContent(true))
        assertEquals(AnimeShaderSelection(false, null), active.first().forContent(false))
    }

    @Test
    fun allStrengthsUseTheSameOrderedShaderPlanWithOptionalUpscale() {
        val restore = "Anime4K_Restore_CNN_S.glsl"
        val darken = "Anime4K_Darken_HQ.glsl"
        val thin = "Anime4K_Thin_HQ.glsl"
        val upscale = "Anime4K_Upscale_CNN_x2_S.glsl"
        val sharpen = "Nuvio_Line_Sharpen.glsl"
        for (scaled in listOf(false, true)) {
            val suffix = if (scaled) listOf(upscale, sharpen) else listOf(sharpen)
            assertEquals(suffix, animeShaderNames(selectAnimeShaders(scaled, true, AnimeSharpenModePerformance)))
            assertEquals(listOf(restore) + suffix, animeShaderNames(selectAnimeShaders(scaled, true, AnimeSharpenModeBalanced)))
            assertEquals(listOf(restore, darken, thin) + suffix, animeShaderNames(selectAnimeShaders(scaled, true, AnimeSharpenModeQuality)))
            assertEquals(if (scaled) listOf(upscale) else emptyList(), animeShaderNames(selectAnimeShaders(scaled, false, AnimeSharpenModeQuality)))
        }
    }

    @Test
    fun mpvStatusUsesPreparedKnownPathsRatherThanCurrentPreference() {
        val performance = animeShaderNames(selectAnimeShaders(false, true, AnimeSharpenModePerformance))
        val balanced = animeShaderNames(selectAnimeShaders(true, true, AnimeSharpenModeBalanced))
        val quality = animeShaderNames(selectAnimeShaders(true, true, AnimeSharpenModeQuality))
        for (names in listOf(performance, balanced, quality)) {
            assertEquals(names, configuredAnimeShaderNames(names.map { "/private/anime4k/$it" }))
        }
        // A failed shader-file preparation must not resurrect the missing pass.
        assertEquals(quality.drop(1), configuredAnimeShaderNames(listOf("/tmp/unknown.glsl") + quality.drop(1).map { "/private/anime4k/$it" }))
    }
}
