package com.nuvio.app.features.home

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeSnapshotArtworkRoundTripTest {

    @Test
    fun selectedArtworkAndFallbacksSurviveSnapshotRoundTrip() {
        val preview = MetaPreview(
            id = "tt987",
            type = "movie",
            name = "Snapshot Artwork",
            poster = "https://images.example/poster.jpg",
            preferredMetaProviderKey = "provider-key",
            detailArtworkUrl = "https://custom.example/landscape.jpg",
            detailArtworkFallbackUrls = listOf(
                "https://images.example/raw-landscape.jpg",
                "https://images.example/poster.jpg",
            ),
        )

        val restored = preview.toSnapshotMeta().toMetaPreview()

        assertEquals(preview.detailArtworkUrl, restored.detailArtworkUrl)
        assertEquals(preview.detailArtworkFallbackUrls, restored.detailArtworkFallbackUrls)
        assertEquals(preview.preferredMetaProviderKey, restored.preferredMetaProviderKey)
    }

    @Test
    fun olderHomeSnapshotsDefaultNewArtworkFieldsWithoutFailingToDecode() {
        val legacyJson = """
            {
              "id": "tt123",
              "type": "movie",
              "name": "Legacy Snapshot",
              "poster": "https://images.example/poster.jpg"
            }
        """.trimIndent()

        val restored = Json { ignoreUnknownKeys = true }.decodeFromString<SnapshotMeta>(legacyJson)

        assertEquals(null, restored.detailArtworkUrl)
        assertEquals(emptyList(), restored.detailArtworkFallbackUrls)
    }
}
