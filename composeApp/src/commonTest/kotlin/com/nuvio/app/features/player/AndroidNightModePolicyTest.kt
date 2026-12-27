package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AndroidNightModePolicyTest {
    @Test
    fun legacyAndInvalidRememberedStrengthRemainMedium() {
        for (stored in listOf(null, "", "unknown", "OFF")) {
            assertEquals(NightMode.MEDIUM, normalizeAndroidNightModeStrength(stored))
        }
        assertEquals(NightMode.LIGHT, normalizeAndroidNightModeStrength("LIGHT"))
        assertEquals(NightMode.STRONG, normalizeAndroidNightModeStrength("STRONG"))
    }

    @Test
    fun hiddenOrDisabledButtonIsOffWithoutLosingRememberedStrength() {
        assertEquals(NightMode.MEDIUM, effectiveAndroidNightMode(true, true, NightMode.MEDIUM))
        assertEquals(NightMode.OFF, effectiveAndroidNightMode(true, false, NightMode.STRONG))
        assertEquals(NightMode.OFF, effectiveAndroidNightMode(false, true, NightMode.STRONG))
        assertEquals(NightMode.STRONG, effectiveAndroidNightMode(true, true, NightMode.STRONG))
        assertEquals(NightMode.STRONG, rememberAndroidNightModeStrength(NightMode.STRONG, NightMode.OFF))
    }

    @Test
    fun mediumUsesTheExactLegacyMpvFilterAndOtherStrengthsOnlyChangeMakeup() {
        val legacy = "@nuvio_night:lavfi=[aresample=ochl=stereo:clev=1.0:slev=0.707,acompressor=threshold=0.089:ratio=4:attack=20:release=250:makeup=3.98,alimiter=limit=0.95]"
        assertNull(PlayerNightMode.androidMpvFilter(NightMode.OFF))
        assertEquals(legacy, PlayerNightMode.androidMpvFilter(NightMode.MEDIUM))
        assertEquals(legacy.replace("makeup=3.98", "makeup=2.0"), PlayerNightMode.androidMpvFilter(NightMode.LIGHT))
        assertEquals(legacy.replace("makeup=3.98", "makeup=5.62"), PlayerNightMode.androidMpvFilter(NightMode.STRONG))
    }
}
