package com.nuvio.app.features.player

internal object PlayerNightMode {
    const val MPV_FILTER_LABEL = "@nuvio_night"
    const val MPV_FILTER =
        "$MPV_FILTER_LABEL:lavfi=[aresample=ochl=stereo:clev=1.0:slev=0.707,acompressor=threshold=0.089:ratio=4:attack=20:release=250:makeup=3.98,alimiter=limit=0.95]"
}

internal val PlayerSettingsUiState.nightModeActive: Boolean
    get() = nightModeButtonEnabled && nightModeEnabled
