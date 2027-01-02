package com.nuvio.app.features.player.skip

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object IntroDbConfig {
    actual val URL: String get() = RuntimeConfigBackend.getIntroDbConfig_URL()
}
