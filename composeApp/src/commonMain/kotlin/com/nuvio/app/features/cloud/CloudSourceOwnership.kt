package com.nuvio.app.features.cloud

/**
 * In-memory ownership of each provider's visible rows. Call under the repository's
 * refresh lock. Credentials are represented only by the existing fingerprints;
 * tokens are opaque and are never persisted or sent to a provider.
 */
internal class CloudSourceOwnership<Owner : Any> {
    private data class Grant(val fingerprint: String, val token: Any = Any())
    private var owner: Owner? = null
    private var grants = emptyMap<String, Grant>()

    /** Return the provider IDs whose existing rows remain valid. */
    fun reconcile(nextOwner: Owner, fingerprints: Map<String, String>): Set<String> {
        val previous = if (owner == nextOwner) grants else emptyMap()
        val retained = fingerprints.keys.filterTo(mutableSetOf()) { id ->
            previous[id]?.fingerprint == fingerprints[id]
        }
        owner = nextOwner
        grants = fingerprints.mapValues { (id, fingerprint) ->
            if (id in retained) previous.getValue(id) else Grant(fingerprint)
        }
        return retained
    }

    fun token(providerId: String): Any? = grants[providerId]?.token

    fun revoke(providerIds: Set<String>) {
        grants = grants - providerIds
    }

    fun clear() {
        owner = null
        grants = emptyMap()
    }
}
