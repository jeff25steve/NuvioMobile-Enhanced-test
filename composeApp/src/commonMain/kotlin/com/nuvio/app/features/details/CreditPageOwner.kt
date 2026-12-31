package com.nuvio.app.features.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.collect

internal data class CreditPageOwnerAccess(
    val owner: MetadataAccessOwner?,
    val admitted: Boolean,
)

/** Production navigation supplies its original, process-local grant; standalone UI previews
 * retain the existing first-ready behavior when no route grant was supplied. */
internal val LocalCreditRouteOwner = staticCompositionLocalOf<CreditRouteOwner?> { null }

internal fun initialCreditPageOwner(
    required: CreditRouteOwner?,
    capture: () -> MetadataAccessOwner?,
): CreditPageOwnerAccess {
    val owner = if (required == null) capture() else required.ownerIfCurrent()
    return CreditPageOwnerAccess(owner, required != null || owner != null)
}

internal fun refreshCreditPageOwner(
    access: CreditPageOwnerAccess,
    capture: () -> MetadataAccessOwner?,
): CreditPageOwnerAccess {
    val current = access.owner
    if (current != null) {
        return if (current.isCurrent()) access else CreditPageOwnerAccess(null, admitted = true)
    }
    if (access.admitted) return access
    val owner = capture() ?: return access
    return CreditPageOwnerAccess(owner, admitted = true)
}

/**
 * Bind one route to its first ready local owner. Revocation clears that route's
 * admission; a different account must navigate a new route, not inherit old work.
 */
@Composable
internal fun rememberCreditPageOwner(routeIdentity: Any, retry: Int): CreditPageOwnerAccess {
    val required = LocalCreditRouteOwner.current
    var access by remember(routeIdentity, required) {
        mutableStateOf(initialCreditPageOwner(required, ::captureMetadataAccessOwner))
    }
    LaunchedEffect(routeIdentity, required, retry) {
        metadataOwnershipChanges().collect {
            access = refreshCreditPageOwner(access, ::captureMetadataAccessOwner)
        }
    }
    return access
}
