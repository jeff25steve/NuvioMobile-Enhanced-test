package com.nuvio.app.features.home.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeroIndicatorNeutralContrastTest {
    private val lightInk = Color(0xFFF5F5F5)
    private val darkInk = Color(0xFF171717)

    private fun contrast(ink: Color, wash: Color, opacity: Float): Float {
        val result = ink.copy(alpha = ink.alpha * opacity).compositeOver(wash)
        val a = result.luminance()
        val b = wash.luminance()
        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    }

    private fun minimumActualContrast(ink: Color, wash: Color, opacity: Float): Float =
        (0..10).minOf { i -> contrast(ink, lerp(wash, ink, 0.025f * i / 10f), opacity) }

    @Test
    fun preservesAlreadyLegibleDarkAndLightDefaults() {
        assertEquals(0.42f, heroIndicatorNeutralOpacity(lightInk, Color(0xFF0D0D0D), 0.42f))
        assertEquals(0.50f, heroIndicatorNeutralOpacity(darkInk, Color(0xFFF5F7FA), 0.50f))
    }

    @Test
    fun raisesOnlyNeededWarmArtworkOpacityAgainstActualTonalRange() {
        val warm = Color(0xFF51462D)
        val gold = Color(0xFF5E541F)
        assertTrue(minimumActualContrast(lightInk, warm, 0.42f) < 3f)
        val warmOpacity = heroIndicatorNeutralOpacity(lightInk, warm, 0.42f)
        val goldOpacity = heroIndicatorNeutralOpacity(lightInk, gold, 0.42f)
        assertTrue(warmOpacity > 0.42f && goldOpacity >= warmOpacity)
        for ((wash, opacity) in listOf(warm to warmOpacity, gold to goldOpacity)) {
            assertTrue(opacity <= 0.56f)
            assertTrue(minimumActualContrast(lightInk, wash, opacity) >= 3f)
            // Bound the conservative 8-bit source/output quantization allowance.
            assertTrue(minimumActualContrast(lightInk, wash, opacity - 0.04f) < 3f)
        }
    }

    @Test
    fun darkInkAdaptsToBrighterThanMidtoneButStillReachableCanvas() {
        val wash = Color(0xFFBDBDBD)
        val opacity = heroIndicatorNeutralOpacity(darkInk, wash, 0.50f)
        assertTrue(opacity > 0.50f && opacity <= 0.56f)
        assertTrue(minimumActualContrast(darkInk, wash, opacity) >= 3f)
    }

    @Test
    fun unreachableOrUnspecifiedSourceDoesNotMakeNeutralDotsSolid() {
        val nearInk = Color(0xFFD8D8D8)
        assertEquals(0.42f, heroIndicatorNeutralOpacity(lightInk, nearInk, 0.42f))
        val beyondSelectedTint = Color(0xFF777777)
        assertTrue(minimumActualContrast(lightInk, beyondSelectedTint, 1f) >= 3f)
        assertEquals(0.42f, heroIndicatorNeutralOpacity(lightInk, beyondSelectedTint, 0.42f))
        assertEquals(0.42f, heroIndicatorNeutralOpacity(lightInk, Color.Unspecified, 0.42f))
    }
}
