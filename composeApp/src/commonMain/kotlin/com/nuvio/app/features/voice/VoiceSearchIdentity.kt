package com.nuvio.app.features.voice

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.servers.ServerItemRef

/**
 * Server-native IDs are only unique inside one connection. Scope them before they enter the
 * shared local/connected candidate pipeline. Canonical catalogue IDs retain their provider pin.
 */
internal fun MetaPreview.withServerVoiceSearchIdentity(connectionId: String): MetaPreview =
    if (
        preferredMetaProviderKey == null &&
        !id.startsWith("tmdb:", ignoreCase = true) &&
        !ServerItemRef.isServerId(id)
    ) {
        copy(id = ServerItemRef(connectionId = connectionId, itemId = id).encode())
    } else {
        this
    }
