package com.nuvio.app.features.library

import nuvio.composeapp.generated.resources.library_server_library_empty_message

import nuvio.composeapp.generated.resources.library_server_library_empty_title

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeCatalogRowSection
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerFailure
import com.nuvio.app.features.servers.ServerLibraryRef
import com.nuvio.app.features.servers.message
import com.nuvio.app.features.servers.serverFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.library_source_server_load_failed
import nuvio.composeapp.generated.resources.library_source_servers_empty_message
import nuvio.composeapp.generated.resources.library_source_servers_empty_title
import org.jetbrains.compose.resources.stringResource

internal data class LibraryServerShelf(
    val ref: ServerLibraryRef,
    val section: HomeCatalogSection? = null,
    val failure: ServerFailure? = null,
    val isLoading: Boolean = false,
)

internal suspend fun loadServerShelf(ref: ServerLibraryRef): LibraryServerShelf = try {
    LibraryServerShelf(ref, section = ServerCatalog.librarySection(ref, SERVER_SHELF_LIMIT))
} catch (error: CancellationException) {
    throw error
} catch (error: Throwable) {
    LibraryServerShelf(ref, failure = error.serverFailure())
}

internal suspend fun loadServerShelves(): List<LibraryServerShelf> =
    mapLibraryServerShelves(ServerCatalog.libraries(), SERVER_SHELF_FETCH_CONCURRENCY, ::loadServerShelf)

internal suspend fun <T, R> mapLibraryServerShelves(
    refs: List<T>,
    maxConcurrent: Int,
    load: suspend (T) -> R,
): List<R> {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    return coroutineScope {
        val semaphore = Semaphore(maxConcurrent)
        refs.map { ref -> async { semaphore.withPermit { load(ref) } } }.awaitAll()
    }
}

private const val SERVER_SHELF_FETCH_CONCURRENCY = 3

/** Mark only the matching server/library pair as retrying; leave every sibling untouched. */
internal fun markServerShelfLoading(
    shelves: List<LibraryServerShelf>,
    ref: ServerLibraryRef,
): List<LibraryServerShelf> = shelves.map { shelf ->
    if (shelf.ref.matchesLibrary(ref)) {
        shelf.copy(failure = null, isLoading = true)
    } else {
        shelf
    }
}

/** Replace one matching result in place so retries never reorder the server/library shelves. */
internal fun replaceServerShelf(
    shelves: List<LibraryServerShelf>,
    updated: LibraryServerShelf,
): List<LibraryServerShelf> {
    val index = shelves.indexOfFirst { shelf -> shelf.ref.matchesLibrary(updated.ref) }
    if (index < 0) return shelves

    return shelves.toMutableList().apply {
        this[index] = updated.copy(isLoading = false)
    }
}

private fun ServerLibraryRef.matchesLibrary(other: ServerLibraryRef): Boolean =
    connection.id == other.connection.id && library.id == other.library.id

internal fun libraryServerShelfKey(ref: ServerLibraryRef, sectionKey: String): String =
    "server-shelf:${ref.connection.id.length}:${ref.connection.id}:${ref.library.id.length}:${ref.library.id}:$sectionKey"

internal fun LazyListScope.serverLibraryContent(
    shelves: List<LibraryServerShelf>?,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onCatalogClick: ((HomeCatalogSection) -> Unit)?,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onRetry: (ServerLibraryRef) -> Unit,
) {
    when {
        shelves == null -> items(count = 3, key = { "server-skeleton:$it" }, contentType = { "server_skeleton_row" }) {
            HomeSkeletonRow(modifier = Modifier.padding(horizontal = 16.dp))
        }

        shelves.isEmpty() -> item(key = "server-library-empty", contentType = "library_empty_state") {
            HomeEmptyStateCard(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = stringResource(Res.string.library_source_servers_empty_title),
                message = stringResource(Res.string.library_source_servers_empty_message),
            )
        }

        else -> shelves.forEach { shelf ->
            val section = shelf.section
            // Keep one lazy identity for this connection/library pair while assigning each
            // structurally different presentation its own reusable content type.
            val shelfKey = libraryServerShelfKey(shelf.ref, "content")
            when {
                shelf.isLoading -> item(key = shelfKey, contentType = "library_server_shelf_loading") {
                    HomeSkeletonRow(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        title = shelf.ref.title,
                    )
                }

                section != null && section.items.isNotEmpty() -> item(key = shelfKey, contentType = "library_server_shelf_content") {
                    HomeCatalogRowSection(
                        section = section,
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        onViewAllClick = onCatalogClick?.takeIf { section.hasMore }?.let { open -> { open(section) } },
                        onPosterClick = onPosterClick,
                        onPosterLongClick = onPosterLongClick,
                    )
                }

                section != null -> item(key = shelfKey, contentType = "library_server_shelf_empty") {
                    HomeEmptyStateCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        title = stringResource(Res.string.library_server_library_empty_title, shelf.ref.title),
                        message = stringResource(Res.string.library_server_library_empty_message),
                    )
                }

                shelf.failure != null -> item(key = shelfKey, contentType = "library_server_shelf_failure") {
                    HomeEmptyStateCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        title = stringResource(Res.string.library_source_server_load_failed, shelf.ref.title),
                        message = stringResource(shelf.failure.message()),
                        actionLabel = stringResource(Res.string.action_retry),
                        onActionClick = { onRetry(shelf.ref) },
                    )
                }
            }
        }
    }
}

private const val SERVER_SHELF_LIMIT = 18
