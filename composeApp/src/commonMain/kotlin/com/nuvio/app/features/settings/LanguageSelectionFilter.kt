package com.nuvio.app.features.settings

private const val LANGUAGE_SEARCH_MIN_OPTIONS = 12

internal fun languageSelectionHasSearch(optionCount: Int): Boolean = optionCount >= LANGUAGE_SEARCH_MIN_OPTIONS

/** Only already offered canonical values and localized labels; never synthesize an alias. */
internal fun filterLanguageSelectionOptions(
    options: List<LanguageSelectionOption>,
    query: String,
): List<LanguageSelectionOption> {
    val term = query.trim()
    if (term.isEmpty()) return options
    val exactCodes = options.filter { it.value?.equals(term, ignoreCase = true) == true }
    if (exactCodes.isNotEmpty()) return exactCodes
    return options.filter { it.label.contains(term, ignoreCase = true) }
}

/** Open long lists with the selected row itself in view, even when large text fits one row. */
internal fun languageSelectionInitialIndex(options: List<LanguageSelectionOption>, selected: String?): Int =
    if (languageSelectionHasSearch(options.size)) options.indexOfFirst { it.value == selected }.coerceAtLeast(0)
    else 0
