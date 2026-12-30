package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LanguageSelectionFilterTest {
    private val none = LanguageSelectionOption(null, "None")
    private val device = LanguageSelectionOption("device", "Device language")
    private val forced = LanguageSelectionOption("forced", "Forced subtitles")
    private val english = LanguageSelectionOption("en", "English")
    private val french = LanguageSelectionOption("fr", "French")
    private val portuguese = LanguageSelectionOption("pt", "Portuguese (Portugal)")
    private val brazilian = LanguageSelectionOption("pt-BR", "Portuguese (Brazil)")
    private val arabic = LanguageSelectionOption("ar", "العربية")
    private val options = listOf(none, device, forced, english, french, portuguese, brazilian, arabic)

    @Test
    fun blankQueryReturnsOriginalUnmodifiedListAndSpecialChoices() {
        assertSame(options, filterLanguageSelectionOptions(options, "  "))
        assertSame(none, filterLanguageSelectionOptions(options, "none").single())
        assertSame(device, filterLanguageSelectionOptions(options, "device").single())
        assertSame(forced, filterLanguageSelectionOptions(options, "forced").single())
    }

    @Test
    fun exactCanonicalCodeWinsWithoutMappingOrGuessingLanguage() {
        assertSame(english, filterLanguageSelectionOptions(options, " EN ").single())
        assertSame(brazilian, filterLanguageSelectionOptions(options, "pt-br").single())
        assertSame(portuguese, filterLanguageSelectionOptions(options, "pt").single())
        assertTrue(filterLanguageSelectionOptions(options, "pt_zz").isEmpty())
    }

    @Test
    fun localizedLabelMatchesPreserveOriginalOrderAndExactOptionIdentity() {
        assertEquals(listOf(portuguese, brazilian), filterLanguageSelectionOptions(options, "Portuguese"))
        assertSame(arabic, filterLanguageSelectionOptions(options, "العرب").single())
        assertSame(french, filterLanguageSelectionOptions(options, "FRENCH").single())
        assertTrue(filterLanguageSelectionOptions(options, "unlisted-language").isEmpty())
    }

    @Test
    fun longListOnlyInitialSelectionUsesExactNullableValueAndNeverGuesses() {
        assertFalse(languageSelectionHasSearch(8))
        assertTrue(languageSelectionHasSearch(12))
        val long = List(12) { LanguageSelectionOption("code-$it", "Language $it") } + none
        assertEquals(0, languageSelectionInitialIndex(options, "pt-BR"))
        assertEquals(11, languageSelectionInitialIndex(long, "code-11"))
        assertEquals(12, languageSelectionInitialIndex(long, null))
        assertEquals(0, languageSelectionInitialIndex(long, "unknown"))
    }
}
