package com.nuvio.bench

import com.nuvio.app.features.streams.*

internal class Picker {
    fun compute(state: StreamsUiState, settings: SmartStreamSettings, device: SmartDeviceProfile) =
        SmartStreamRanking.compute(state, state, settings, device, true, false)
}
