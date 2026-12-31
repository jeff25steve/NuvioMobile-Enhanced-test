package com.nuvio.app.features.streams

import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertSame

class SmartSheetDensityTest {
    @Test
    fun largerInheritedFontScaleSurvivesSameDensityDialogBoundary() {
        val inherited = Density(3f, 2f)
        val modal = Density(3f, 1f)
        assertSame(inherited, smartSheetContentDensity(inherited, modal))
    }

    @Test
    fun differentDisplayDensityKeepsTheActualModalDensity() {
        val inherited = Density(3f, 2f)
        val modal = Density(2f, 1f)
        assertSame(modal, smartSheetContentDensity(inherited, modal))
    }

    @Test
    fun equalOrLargerModalFontScaleKeepsTheActualModalDensityObject() {
        val inherited = Density(3f, 1.5f)
        val equal = Density(3f, 1.5f)
        val larger = Density(3f, 2f)
        assertSame(equal, smartSheetContentDensity(inherited, equal))
        assertSame(larger, smartSheetContentDensity(inherited, larger))
    }
}
