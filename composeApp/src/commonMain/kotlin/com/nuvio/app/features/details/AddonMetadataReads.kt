package com.nuvio.app.features.details

import com.nuvio.app.core.network.InFlightRequests

internal class AddonReadScope(val owner: MetadataAccessOwner, val revision: Long)

internal class AddonMetadataReads {
    private data class Request(
        val ownerKey: Any,
        val revision: Long,
        val url: String,
        val type: String,
        val id: String,
    ) {
        // The transport URL can contain credentials.
        override fun toString(): String = "AddonMetadataRequest"
    }

    private val active = InFlightRequests<Request, MetaDetails?>()

    suspend fun read(
        scope: AddonReadScope?,
        url: String,
        type: String,
        id: String,
        load: suspend () -> MetaDetails?,
    ): MetaDetails? {
        if (scope == null) return load()
        val key = Request(scope.owner.key, scope.revision, url, type, id)
        val result = active.get(key) {
            if (scope.owner.isCurrent()) load() else null
        }
        return result?.takeIf { scope.owner.isCurrent() }
    }
}
