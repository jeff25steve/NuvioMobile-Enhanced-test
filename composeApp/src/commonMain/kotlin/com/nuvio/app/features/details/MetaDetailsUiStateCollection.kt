package com.nuvio.app.features.details

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Lifecycle collection is an invalidation trigger, not ownership authority.
 * Its last value can outlive a profile/account transition, including while
 * lifecycle collection is suspended. Re-read the guarded repository snapshot
 * on every composition; never return the retained collected metadata.
 */
@Composable
internal fun collectCurrentMetaDetailsUiState(): MetaDetailsUiState {
    @Suppress("UNUSED_VARIABLE")
    val metadataChanged = MetaDetailsRepository.uiState
        .collectAsStateWithLifecycle(initialValue = MetaDetailsUiState()).value
    @Suppress("UNUSED_VARIABLE")
    val ownerChanged = MetaDetailsRepository.ownerAvailability.collectAsStateWithLifecycle().value
    return MetaDetailsRepository.currentUiState()
}
