package com.nuvio.app.features.details

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object ImdbEpisodeRatingsConfig {
    actual val IMDB_RATINGS_API_BASE_URL: String get() = RuntimeConfigBackend.getImdbEpisodeRatingsConfig_IMDB_RATINGS_API_BASE_URL()
    actual val IMDB_TAPFRAME_API_BASE_URL: String get() = RuntimeConfigBackend.getImdbEpisodeRatingsConfig_IMDB_TAPFRAME_API_BASE_URL()
    actual val OMDB_API_KEY: String get() = RuntimeConfigBackend.getImdbEpisodeRatingsConfig_OMDB_API_KEY()
}
