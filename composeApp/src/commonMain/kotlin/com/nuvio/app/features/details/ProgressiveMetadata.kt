package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbSettings
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private fun String.objectOrNull() = runCatching { Json.parseToJsonElement(this) as? JsonObject }.getOrNull()

// Completion controls when a snapshot is visible, never which provider wins.
// Keep all mutations in the parent and parse each public response at most once.
internal suspend fun progressiveMetadata(
    meta: MetaDetails,
    settings: TmdbSettings,
    catalog: Sequence<MetaPreview>,
    resolve: suspend () -> String?,
    preferred: suspend () -> MetaDetails,
    show: suspend (String) -> Pair<Int, String>?,
    facts: suspend (String) -> String?,
    pictures: MutableMap<Pair<String, String>, String>,
    onProgress: suspend (MetaDetails) -> Unit,
): MetaDetails = coroutineScope {
    val identity = async { resolve() }
    val provider = async { preferred() }
    val maze = async {
        val id = identity.await() ?: return@async null
        val (number, body) = show(id) ?: return@async null
        body.objectOrNull()?.let { number to it }
    }
    val imdb = async {
        val id = identity.await() ?: return@async null
        if (!id.startsWith("tvdb:")) return@async id
        val (number, data) = maze.await() ?: return@async null
        meta.mazeImdbBridge(id, number, data)
    }
    val wiki = async {
        val code = imdb.await() ?: return@async null
        facts(code)?.objectOrNull()
    }

    val pending = mutableListOf<Deferred<*>>(identity, provider, maze, imdb, wiki)
    var visible = meta
    var local = emptyList<MetaPreview>()
    // The show and its resolved identity are immutable within this request.
    // Reconcile episodes once per exact preferred base, not again when only
    // Wikidata or the local catalogue becomes ready.
    var mazeBase: MetaDetails? = null
    var mazeMerged = meta
    while (pending.isNotEmpty()) {
        select<Unit> { pending.forEach { task -> task.onAwait { } } }
        // Coalesce results that became ready together, including fast cache hits.
        val ready = pending.filter { it.isCompleted }
        pending.removeAll(ready)
        val id = if (identity in pending) null else identity.await()
        val base = if (provider in pending) meta else provider.await()
        var next = base
        if (id != null) {
            val code = if (imdb in pending) null else imdb.await()
            if (code != null && imdb in ready && meta.hasCatalogGaps(settings)) {
                local = meta.matchingPreviews(catalog, code)
            }
            if (maze !in pending) maze.await()?.let { (number, data) ->
                if (mazeBase !== base) {
                    mazeMerged = runCatching { base.withMazeDetails(data, id, settings, number) }.getOrDefault(base)
                    mazeBase = base
                }
                next = mazeMerged
            }
            if (code != null && wiki !in pending) wiki.await()?.let { data ->
                pictures.clear()
                next = runCatching { next.withWikiDetails(data, code, settings, pictures) }.getOrDefault(next)
            }
            if (local.isNotEmpty()) next = next.fillPreviewGaps(local, settings)
        }
        if (next != visible) {
            visible = next
            if (pending.isNotEmpty()) onProgress(next)
        }
    }
    visible
}

