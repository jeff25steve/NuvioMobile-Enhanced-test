package com.nuvio.app.features.player

internal val PlayerSettingsUiState.nightModeActive: Boolean
    get() = nightModeButtonEnabled && nightModeEnabled


internal val PlayerSettingsUiState.androidNightMode: NightMode
    get() = effectiveAndroidNightMode(nightModeButtonEnabled, nightModeEnabled, androidNightModeStrength)
