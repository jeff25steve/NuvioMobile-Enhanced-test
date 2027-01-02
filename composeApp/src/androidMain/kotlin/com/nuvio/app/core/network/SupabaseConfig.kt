package com.nuvio.app.core.network

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object SupabaseConfig {
    actual val URL: String get() = RuntimeConfigBackend.getSupabaseConfig_URL()
    actual val ANON_KEY: String get() = RuntimeConfigBackend.getSupabaseConfig_ANON_KEY()
    actual val FALLBACK_URL: String get() = RuntimeConfigBackend.getSupabaseConfig_FALLBACK_URL()
}
