package com.nuvio.bench

import com.nuvio.app.features.streams.*

internal class Picker {
    private val cache = SmartPickerCache()

    fun compute(state: StreamsUiState, settings: SmartStreamSettings, device: SmartDeviceProfile) =
        SmartStreamRanking.compute(state, state, settings, device, true, false, cache = cache)
}
