package com.nuvio.app.features.settings

expect object CommunityConfig {
    val CONTRIBUTIONS_URL: String
    val SUPPORTERS_WALL_URL: String
    val DONATIONS_BASE_URL: String
    val DONATIONS_DONATE_URL: String
}
