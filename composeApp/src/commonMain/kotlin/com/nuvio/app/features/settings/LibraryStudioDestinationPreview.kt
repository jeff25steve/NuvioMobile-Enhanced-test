package com.nuvio.app.features.settings

import com.nuvio.app.features.library.LibraryServerShelf
import com.nuvio.app.features.servers.ServerFailure

/** Switch one deterministic preview shelf into an unavailable state without contacting a server. */
internal fun libraryStudioServerPreviewShelves(
    shelves: List<LibraryServerShelf>,
    showUnavailableServer: Boolean,
): List<LibraryServerShelf> {
    if (!showUnavailableServer || shelves.isEmpty()) return shelves
    return shelves.mapIndexed { index, shelf ->
        if (index == 0) shelf.copy(section = null, failure = ServerFailure.UNREACHABLE) else shelf
    }
}
