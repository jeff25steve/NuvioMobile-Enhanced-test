package com.nuvio.app.features.cloud

import kotlin.test.Test
import kotlin.test.assertEquals

class CloudLibraryModelIdentityTest {
    @Test
    fun `file without provider id uses its name as a stable lazy key`() {
        val file = CloudLibraryFile(id = null, name = "episode-01.mkv")
        assertEquals("episode-01.mkv", file.stableKey)
    }

    @Test
    fun `file with provider id prefers provider identity over its display name`() {
        val file = CloudLibraryFile(id = "provider-file-42", name = "episode-01.mkv")
        assertEquals("provider-file-42", file.stableKey)
    }
}
