package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaExternalRating
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeSnapshotPreviewMetadataTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun completeCatalogPreviewSurvivesActualSnapshotSerialization() {
        val preview = MetaPreview(
            id = "tt123",
            type = "series",
            name = "Test Series",
            releaseInfo = "2026",
            genres = listOf("Adventure"),
            runtime = "48 min",
            status = "Returning Series",
            ageRating = "TV-14",
            language = "en",
            externalRatings = listOf(
                MetaExternalRating("IMDb", 8.4),
                MetaExternalRating("Rotten Tomatoes", 89.0, isCertified = true),
            ),
            preferredMetaProviderKey = "a123",
            catalogMetaProviderKey = "b456",
        )
        val restored = json.decodeFromString<SnapshotMeta>(json.encodeToString(preview.toSnapshotMeta())).toMetaPreview()

        assertEquals(preview, restored)
    }

    @Test
    fun nonFiniteExternalRatingsDoNotInvalidateOtherwiseUsableHomeSnapshot() {
        val finite = MetaExternalRating("IMDb", 8.4)
        val preview = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Test Movie",
            externalRatings = listOf(MetaExternalRating("invalid", Double.NaN), finite),
        )
        val restored = json.decodeFromString<SnapshotMeta>(json.encodeToString(preview.toSnapshotMeta())).toMetaPreview()

        assertEquals(listOf(finite), restored.externalRatings)
        assertEquals(preview.name, restored.name)
    }

    @Test
    fun olderSnapshotUsesSafeDefaultsForMissingMetadata() {
        val restored = json.decodeFromString<SnapshotMeta>(
            """{"id":"tt123","type":"movie","name":"Old Cache"}""",
        ).toMetaPreview()

        assertNull(restored.runtime)
        assertNull(restored.status)
        assertNull(restored.ageRating)
        assertNull(restored.language)
        assertNull(restored.catalogMetaProviderKey)
        assertEquals(emptyList(), restored.externalRatings)
    }
}
