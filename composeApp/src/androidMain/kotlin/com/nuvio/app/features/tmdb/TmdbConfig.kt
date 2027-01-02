package com.nuvio.app.features.tmdb

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object TmdbConfig {
    actual val API_KEY: String get() = RuntimeConfigBackend.getTmdbConfig_API_KEY()
}
