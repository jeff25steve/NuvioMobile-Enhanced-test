package com.nuvio.app.features.voice

import com.nuvio.app.features.details.MetaDetails

/**
 * In-memory hand-off between the local matcher and the local-only detail route.
 * No media details are written to disk or included in the navigation route.
 */
internal object LocalVoiceSearchResultStore {
    private val results = linkedMapOf<String, MetaDetails>()

    fun put(meta: MetaDetails) {
        val key = key(meta.type, meta.id)
        results.remove(key)
        results[key] = meta
        while (results.size > 12) {
            results.remove(results.keys.first())
        }
    }

    fun get(type: String, id: String): MetaDetails? = results[key(type, id)]

    private fun key(type: String, id: String): String = "${type.lowercase()}:$id"
}
