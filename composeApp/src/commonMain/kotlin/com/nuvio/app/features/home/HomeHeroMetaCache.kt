package com.nuvio.app.features.home

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class HomeHeroMetaSnapshot(
    val revision: Long = -1L,
    val retainedKeys: Set<String> = emptySet(),
    private val metas: Map<String, HomeHeroMeta> = emptyMap(),
) {
    fun metasFor(revision: Long): Map<String, HomeHeroMeta> =
        if (this.revision == revision) metas else emptyMap()
}

/** Keeps the carousel's positive cache local to the current shared metadata lifetime. */
internal class HomeHeroMetaCache {
    private val _snapshot = MutableStateFlow(HomeHeroMetaSnapshot())
    val snapshot = _snapshot.asStateFlow()

    fun retain(revision: Long, keys: Set<String>) {
        _snapshot.update { previous ->
            if (revision < previous.revision) previous
            else HomeHeroMetaSnapshot(revision, keys, previous.metasFor(revision).filterKeys(keys::contains))
        }
    }

    fun update(revision: Long, key: String, transform: (HomeHeroMeta) -> HomeHeroMeta) {
        _snapshot.update { previous ->
            if (previous.revision != revision || key !in previous.retainedKeys) previous
            else {
                val metas = previous.metasFor(revision)
                previous.copy(metas = metas + (key to transform(metas[key] ?: HomeHeroMeta())))
            }
        }
    }
}
