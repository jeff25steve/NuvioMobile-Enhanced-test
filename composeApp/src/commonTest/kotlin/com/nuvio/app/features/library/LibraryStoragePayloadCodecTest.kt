package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LibraryStoragePayloadCodecTest {

    @Test
    fun `malformed persisted payload is rejected instead of becoming an empty library`() {
        assertFailsWith<IllegalArgumentException> {
            LibraryStoragePayloadCodec.decode("""{"items":[{"id":""")
        }
    }

    @Test
    fun `valid empty payload remains a valid empty library`() {
        val decoded = LibraryStoragePayloadCodec.decode("""{"items":[]}""")

        assertEquals(emptyList(), decoded.items)
    }
}
