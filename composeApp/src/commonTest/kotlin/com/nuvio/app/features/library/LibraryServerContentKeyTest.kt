package com.nuvio.app.features.library

import com.nuvio.app.features.servers.ServerConnection
import com.nuvio.app.features.servers.ServerLibrary
import com.nuvio.app.features.servers.ServerLibraryRef
import com.nuvio.app.features.servers.ServerMediaKind
import kotlin.test.Test
import kotlin.test.assertNotEquals

class LibraryServerContentKeyTest {
    @Test
    fun sameSectionKeyOnDifferentConnectionsProducesDifferentLazyKeys() {
        fun ref(connectionId: String) = ServerLibraryRef(
            connection = ServerConnection(
                id = connectionId,
                providerId = "fake",
                name = "Server",
                address = "http://localhost",
                remoteServerId = "remote",
                remoteUserId = "user",
                userName = "user",
                credentialRef = "credential",
            ),
            library = ServerLibrary("movies", "Movies", ServerMediaKind.MOVIE),
        )
        assertNotEquals(
            libraryServerShelfKey(ref("server-one"), "catalog:movies"),
            libraryServerShelfKey(ref("server-two"), "catalog:movies"),
        )
        assertNotEquals(
            libraryServerShelfKey(ref("server-one"), "error"),
            libraryServerShelfKey(ref("server-two"), "error"),
        )
    }
}
