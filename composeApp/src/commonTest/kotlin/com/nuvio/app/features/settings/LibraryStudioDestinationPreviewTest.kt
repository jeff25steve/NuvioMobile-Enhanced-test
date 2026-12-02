package com.nuvio.app.features.settings

import com.nuvio.app.features.library.LibraryServerShelf
import com.nuvio.app.features.servers.ServerConnection
import com.nuvio.app.features.servers.ServerFailure
import com.nuvio.app.features.servers.ServerLibrary
import com.nuvio.app.features.servers.ServerLibraryRef
import com.nuvio.app.features.servers.ServerMediaKind
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryStudioDestinationPreviewTest {
    @Test
    fun serverFailureFixtureOnlyChangesTheFirstPreviewShelf() {
        val shelves = listOf(shelf("living-room"), shelf("bedroom"))

        val preview = libraryStudioServerPreviewShelves(
            shelves = shelves,
            showUnavailableServer = true,
        )

        assertEquals(ServerFailure.UNREACHABLE, preview.first().failure)
        assertEquals(null, preview.first().section)
        assertEquals(shelves[1], preview[1])
    }

    @Test
    fun serverFailureFixtureCanBeRestoredWithoutRebuildingTheOriginalList() {
        val shelves = listOf(shelf("living-room"), shelf("bedroom"))
        val failed = libraryStudioServerPreviewShelves(shelves, showUnavailableServer = true)

        assertEquals(shelves, libraryStudioServerPreviewShelves(failed, showUnavailableServer = false))
    }

    private fun shelf(id: String): LibraryServerShelf {
        val connection = ServerConnection(
            id = id,
            providerId = "jellyfin",
            name = id,
            address = "https://preview.invalid",
            remoteServerId = "preview",
            remoteUserId = "preview-user",
            userName = "Preview",
            credentialRef = "preview-only",
        )
        return LibraryServerShelf(
            ref = ServerLibraryRef(connection, ServerLibrary("movies", "Movies", ServerMediaKind.MOVIE)),
        )
    }
}
