package com.nuvio.app.features.settings

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object CommunityConfig {
    actual val CONTRIBUTIONS_URL: String get() = RuntimeConfigBackend.getCommunityConfig_CONTRIBUTIONS_URL()
    actual val SUPPORTERS_WALL_URL: String get() = RuntimeConfigBackend.getCommunityConfig_SUPPORTERS_WALL_URL()
    actual val DONATIONS_BASE_URL: String get() = RuntimeConfigBackend.getCommunityConfig_DONATIONS_BASE_URL()
    actual val DONATIONS_DONATE_URL: String get() = RuntimeConfigBackend.getCommunityConfig_DONATIONS_DONATE_URL()
}
