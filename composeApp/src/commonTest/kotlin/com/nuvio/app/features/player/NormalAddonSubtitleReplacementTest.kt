package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NormalAddonSubtitleReplacementTest {
    private val forcedPrimary = AddonSubtitle("forced-en", "https://example.invalid/forced-en.srt", "en", "Forced")
    private val regularPrimary = AddonSubtitle("regular-en", "https://example.invalid/regular-en.srt", "eng", "English")
    private val regularSecondary = AddonSubtitle("regular-fr", "https://example.invalid/regular-fr.srt", "fr", "French")

    @Test
    fun primaryReplacementCannotUseForcedOnlyAddonWhenForcedSettingEnabled() {
        val addons = listOf(forcedPrimary, regularSecondary)
        assertNull(preferredAddonSubtitleMatchForNormalSelection(addons, listOf("en"), false, true))
        assertEquals(regularSecondary, preferredAddonSubtitleMatchForNormalSelection(addons, listOf("en", "fr"), false, true))
    }

    @Test
    fun regularPrimaryWinsWithEitherPrimaryOrBothLanguageTargets() {
        val addons = listOf(forcedPrimary, regularSecondary, regularPrimary)
        assertEquals(regularPrimary, preferredAddonSubtitleMatchForNormalSelection(addons, listOf("en"), false, true))
        assertEquals(regularPrimary, preferredAddonSubtitleMatchForNormalSelection(addons, listOf("en", "fr"), false, true))
    }

    @Test
    fun existingToggleOffAndProviderReadinessRulesRemainUnchanged() {
        val addons = listOf(forcedPrimary, regularPrimary, regularSecondary)
        assertEquals(forcedPrimary, preferredAddonSubtitleMatchForNormalSelection(addons, listOf("en"), false, false))
        assertEquals(forcedPrimary, preferredAddonSubtitleMatchForNormalSelection(addons, listOf("en", "fr"), false, false))
        assertNull(preferredAddonSubtitleMatchForNormalSelection(addons, listOf("en"), true, true))
        assertNull(preferredAddonSubtitleMatchForNormalSelection(addons, emptyList(), false, true))
    }
}
