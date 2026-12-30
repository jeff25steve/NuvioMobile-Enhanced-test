package com.nuvio.app.features.addons

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AddonDeclaredCapabilitiesTest {
    @Test
    fun aggregatesOnlyExactKnownDeclarationsAndNeverRetainsRawMetadata() {
        val secret = "PRIVATE_CREDENTIAL_FIXTURE"
        val manifest = fixture(
            resources = listOf(
                AddonResource("meta", listOf("movie", "person", secret), listOf(secret)),
                AddonResource("meta", listOf("series"), emptyList()),
                AddonResource("stream", listOf("movie", "movie"), listOf(secret, secret)),
                AddonResource(secret, listOf(secret), listOf(secret)),
                AddonResource("STREAM", listOf("movie"), emptyList()),
            ),
            secret = secret,
        )
        val summary = manifest.declaredCapabilities()
        assertEquals(2, summary.catalogCount)
        assertEquals(1, summary.defaultIdRuleCount)
        assertEquals(listOf(DeclaredAddonType.Movie), summary.defaultTypes)
        assertEquals(1, summary.otherDefaultTypeDeclarations)
        assertEquals(
            listOf(
                DeclaredAddonResource.Metadata,
                DeclaredAddonResource.Streams,
                DeclaredAddonResource.Other,
            ),
            summary.resources.map { it.resource },
        )
        val meta = summary.resources[0]
        assertEquals(listOf(DeclaredAddonType.Movie, DeclaredAddonType.Series, DeclaredAddonType.Person), meta.types)
        assertEquals(2, meta.declarationCount)
        assertEquals(1L, meta.idRuleCount)
        assertEquals(1, meta.unrestrictedDeclarationCount)
        assertEquals(1L, meta.otherTypeDeclarations)
        val streams = summary.resources[1]
        assertEquals(listOf(DeclaredAddonType.Movie), streams.types)
        assertEquals(2L, streams.idRuleCount)
        assertEquals(0, streams.unrestrictedDeclarationCount)
        val other = summary.resources[2]
        assertEquals(2, other.declarationCount)
        assertEquals(1L, other.otherTypeDeclarations)
        assertEquals(1L, other.idRuleCount)
        assertFalse(summary.toString().contains(secret))
    }

    @Test
    fun emptyDeclarationsStayEmptyWithoutInferringCapabilitiesFromCatalogsOrDefaults() {
        val summary = fixture(emptyList(), "private").declaredCapabilities()
        assertTrue(summary.resources.isEmpty())
        assertEquals(2, summary.catalogCount)
        assertEquals(listOf(DeclaredAddonType.Movie), summary.defaultTypes)
        assertEquals(1, summary.otherDefaultTypeDeclarations)
    }

    @Test
    fun subtitleAliasesGroupWithoutInventingCoverage() {
        val summary = fixture(listOf(
            AddonResource("subtitles", listOf("movie"), listOf("private")),
            AddonResource("subtitle", listOf("series"), emptyList()),
        ), "private").declaredCapabilities()
        val group = summary.resources.single()
        assertEquals(DeclaredAddonResource.Subtitles, group.resource)
        assertEquals(2, group.declarationCount)
        assertEquals(1L, group.idRuleCount)
        assertEquals(1, group.unrestrictedDeclarationCount)
        assertEquals(listOf(DeclaredAddonType.Movie, DeclaredAddonType.Series), group.types)
    }

    @Test
    fun declarationProjectionIsBoundedByFixedVocabularyRatherThanUntrustedEntryCount() {
        val unknown = List(4096) { AddonResource("private-$it", listOf("private-type-$it"), listOf("private-id-$it")) }
        val summary = fixture(unknown, "private").declaredCapabilities()
        assertEquals(1, summary.resources.size)
        val other = summary.resources.single()
        assertEquals(DeclaredAddonResource.Other, other.resource)
        assertEquals(4096, other.declarationCount)
        assertEquals(4096L, other.idRuleCount)
        assertEquals(4096L, other.otherTypeDeclarations)
        assertTrue(other.types.isEmpty())
        assertFalse(summary.toString().contains("private"))
    }

    private fun fixture(resources: List<AddonResource>, secret: String) = AddonManifest(
        id = secret, name = secret, description = secret, version = secret,
        logoUrl = "https://example.invalid/$secret",
        resources = resources, types = listOf("movie", secret),
        idPrefixes = listOf(secret),
        catalogs = listOf(
            AddonCatalog("movie", secret, secret, listOf(AddonExtraProperty(secret, options = listOf(secret)))),
            AddonCatalog(secret, secret, secret),
        ),
        transportUrl = "https://example.invalid/$secret/manifest.json",
    )
}
