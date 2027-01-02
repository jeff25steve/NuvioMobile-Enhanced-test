package com.nuvio.app.core.network

expect object SupabaseConfig {
    val URL: String
    val ANON_KEY: String
    val FALLBACK_URL: String
}
