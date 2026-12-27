package com.nuvio.app.features.player.anime

import com.nuvio.app.features.player.AnimeSharpenModeBalanced
import com.nuvio.app.features.player.AnimeSharpenModePerformance

/** Effective shader input, including strength only when sharpening is enabled. */
internal data class AnimeShaderSelection(
    val upscaleEnabled: Boolean,
    val sharpenMode: Int?,
) {
    fun forContent(animeContent: Boolean): AnimeShaderSelection =
        if (animeContent) this else AnimeShaderSelection(false, null)
}

internal fun selectAnimeShaders(
    upscaleEnabled: Boolean,
    lineSharpenEnabled: Boolean,
    sharpenMode: Int,
): AnimeShaderSelection = AnimeShaderSelection(
    upscaleEnabled = upscaleEnabled,
    sharpenMode = sharpenMode.takeIf { lineSharpenEnabled },
)

internal const val RESTORE_SHADER = "Anime4K_Restore_CNN_S.glsl"
internal const val DARKEN_SHADER = "Anime4K_Darken_HQ.glsl"
internal const val THIN_SHADER = "Anime4K_Thin_HQ.glsl"
internal const val UPSCALE_SHADER = "Anime4K_Upscale_CNN_x2_S.glsl"
internal const val FINAL_SHARPEN_SHADER = "Nuvio_Line_Sharpen.glsl"

internal fun animeShaderNames(selection: AnimeShaderSelection): List<String> = buildList {
    selection.sharpenMode?.let { mode ->
        when (mode) {
            AnimeSharpenModePerformance -> Unit
            AnimeSharpenModeBalanced -> add(RESTORE_SHADER)
            else -> addAll(listOf(RESTORE_SHADER, DARKEN_SHADER, THIN_SHADER))
        }
    }
    if (selection.upscaleEnabled) add(UPSCALE_SHADER)
    if (selection.sharpenMode != null) add(FINAL_SHARPEN_SHADER)
}

/** The MPV status describes only known shaders whose paths were successfully prepared. */
internal fun configuredAnimeShaderNames(paths: List<String>): List<String> =
    paths.map { it.substringAfterLast('/') }.filter { name ->
        name == RESTORE_SHADER || name == DARKEN_SHADER || name == THIN_SHADER ||
            name == UPSCALE_SHADER || name == FINAL_SHARPEN_SHADER
    }
