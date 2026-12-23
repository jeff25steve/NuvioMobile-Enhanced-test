package com.nuvio.app.features.streams

internal expect object BingeGroupCacheStorage {
    fun load(hashedKey: String): String?
    fun update(changes: Map<String, String?>)
}
