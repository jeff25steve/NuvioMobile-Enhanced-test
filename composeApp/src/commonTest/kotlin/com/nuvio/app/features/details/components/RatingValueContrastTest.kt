package com.nuvio.app.features.details.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RatingValueContrastTest {
    private val dark = Color(0xFF141319)
    private val actualDarkWash = Color(0xFF393421)
    private val darkText = Color(0xFFE6E0E9)
    private val imdb = Color(0xFFF5C518)
    private val trakt = Color(0xFFED1C24)
    private val mal = Color(0xFF2E51A2)

    @Test
    fun keepsAlreadyReadableBrandColorsExactly() {
        listOf(imdb, Color(0xFF01B4E4), Color(0xFF00E054)).forEach { original ->
            assertTrue(score(original, dark, actualDarkWash) >= 4.5f)
            assertEquals(original, ratingValueColorForContrast(original, dark, actualDarkWash, darkText))
        }
    }

    @Test
    fun deficientDarkProviderValuesUseFirstQualifyingBoundedBlend() {
        listOf(trakt, mal).forEach { original ->
            assertTrue(score(original, dark, actualDarkWash) < 4.5f)
            val chosen = ratingValueColorForContrast(original, dark, actualDarkWash, darkText)
            assertNotEquals(original, chosen)
            assertTrue(score(chosen, dark, actualDarkWash) >= 4.5f)
            val first = (1..32).map { lerp(original, darkText, it / 32f) }
                .first { score(it, dark, actualDarkWash) >= 4.5f }
            assertEquals(first, chosen)
        }
    }

    @Test
    fun syntheticLightReferenceAdjustsYellowWithoutChangingTheLogo() {
        // The current app is dark. This is a safe numeric reference for
        // a light background, not a claim that a light app theme was tested.
        val light = Color(0xFFFFFBFF)
        val lightText = Color(0xFF1D1B20)
        assertTrue(score(imdb, light, light) < 4.5f)
        val chosen = ratingValueColorForContrast(imdb, light, light, lightText)
        assertTrue(score(chosen, light, light) >= 4.5f)
        assertNotEquals(imdb, chosen)
    }

    @Test
    fun incompatibleSemanticAnchorNeverMakesTheWorstReferenceWorse() {
        val original = Color(0xFF777777)
        val conflicting = Color.White
        val chosen = ratingValueColorForContrast(original, Color.Black, conflicting, Color.White)
        assertTrue(score(chosen, Color.Black, conflicting) >= score(original, Color.Black, conflicting))
        assertEquals(imdb, ratingValueColorForContrast(imdb, Color.Unspecified, dark, darkText))
    }

    private fun score(color: Color, base: Color, wash: Color): Float {
        val rendered = Color(color.toArgb())
        return minOf(ratingTextContrastRatio(rendered, base), ratingTextContrastRatio(rendered, wash))
    }
}
