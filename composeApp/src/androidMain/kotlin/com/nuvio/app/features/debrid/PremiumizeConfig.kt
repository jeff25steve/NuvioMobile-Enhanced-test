package com.nuvio.app.features.debrid

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object PremiumizeConfig {
    actual val CLIENT_ID: String get() = RuntimeConfigBackend.getPremiumizeConfig_CLIENT_ID()
}
