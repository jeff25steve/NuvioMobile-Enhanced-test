package com.nuvio.app.features.home.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** The real Home resolver lifetime, including exact observed UI owner-session changes. */
@Composable
internal fun rememberHomeHeroTrailerRequest(
    enabled: Boolean,
    type: String,
    id: String,
    startDelaySeconds: Int,
    ownerEpoch: Long?,
    isOwnerCurrent: (Long?) -> Boolean,
): HomeHeroTrailerRequest {
    val latestOwnerCurrent by rememberUpdatedState(isOwnerCurrent)
    val request = remember(enabled, type, id, startDelaySeconds, ownerEpoch) {
        HomeHeroTrailerRequest(ownerEpoch) { latestOwnerCurrent(it) }
    }
    DisposableEffect(request) {
        onDispose { request.retire() }
    }
    return request
}
