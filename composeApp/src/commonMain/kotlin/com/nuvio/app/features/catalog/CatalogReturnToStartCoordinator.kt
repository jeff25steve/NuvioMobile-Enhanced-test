package com.nuvio.app.features.catalog

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue

internal data class CatalogReturnToStartAction(val visible: Boolean, val onClick: () -> Unit)

private class CatalogReturnRequest {
    var id by mutableIntStateOf(0)
    var alive = false
}

/** A new publication may contain an equal list; do not retain its old callback by content equality. */
@Immutable
private class CatalogItemsIdentity(private val items: List<*>) {
    override fun equals(other: Any?): Boolean = other is CatalogItemsIdentity && items === other.items
    override fun hashCode(): Int = 0
}

@Composable
internal fun rememberCatalogReturnToStart(
    gridState: LazyGridState,
    observed: CatalogUiState,
    owner: CatalogStateOwner,
    screenActive: Boolean,
    currentPublication: () -> CatalogUiState,
    settingsCurrent: () -> Boolean,
    currentPosterVisible: () -> Boolean,
): CatalogReturnToStartAction {
    val generation = observed.publicationGeneration
    val request = remember(gridState, owner, generation, screenActive, CatalogItemsIdentity(observed.items)) {
        CatalogReturnRequest()
    }
    val latestRequest by rememberUpdatedState(request)
    val latestActive by rememberUpdatedState(screenActive)
    val latestPublication by rememberUpdatedState(currentPublication)
    val latestSettingsCurrent by rememberUpdatedState(settingsCurrent)
    val latestObserved by rememberUpdatedState(observed)
    val latestPosterVisible by rememberUpdatedState(currentPosterVisible)
    val visible by remember(gridState, observed, owner, screenActive) {
        derivedStateOf {
            catalogReturnToStartAllowed(
                observed, owner, generation, screenActive, true,
                gridState.firstVisibleItemIndex, currentPosterVisible(),
            )
        }
    }

    DisposableEffect(request) {
        request.alive = true
        onDispose { request.alive = false }
    }

    fun canMove(): Boolean {
        if (!request.alive || latestRequest !== request) return false
        val current = latestPublication()
        // A same-generation list publication that has not reached this grid must
        // not let its old layout move the new catalog.
        return current.items === latestObserved.items && catalogReturnToStartAllowed(
            current, owner, generation, latestActive, latestSettingsCurrent(),
            gridState.firstVisibleItemIndex, latestPosterVisible(),
        )
    }

    LaunchedEffect(request, request.id) {
        if (request.id != 0 && canMove()) {
            // A direct jump does not animate through unloaded pages or fight reduced-motion preferences.
            gridState.scrollToItem(0)
        }
    }

    return CatalogReturnToStartAction(
        visible = visible,
        onClick = { if (canMove()) request.id++ },
    )
}
