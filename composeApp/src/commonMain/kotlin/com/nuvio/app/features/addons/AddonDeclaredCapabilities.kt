package com.nuvio.app.features.addons

/** The UI projection has no strings originating from the manifest, not even unrecognized labels. */
internal enum class DeclaredAddonResource(val protocolName: String?) {
    Catalogs("catalog"),
    Metadata("meta"),
    Streams("stream"),
    Subtitles("subtitles"),
    AddonCatalogs("addon_catalog"),
    Player("player"),
    Library("library"),
    Other(null),
}

internal enum class DeclaredAddonType(val protocolName: String) {
    Movie("movie"),
    Series("series"),
    Person("person"),
    Tv("tv"),
}

internal data class DeclaredAddonResourceSummary(
    val resource: DeclaredAddonResource,
    val declarationCount: Int,
    val types: List<DeclaredAddonType>,
    val otherTypeDeclarations: Long,
    val idRuleCount: Long,
    val unrestrictedDeclarationCount: Int,
)

internal data class AddonDeclaredCapabilities(
    val defaultTypes: List<DeclaredAddonType>,
    val otherDefaultTypeDeclarations: Int,
    val defaultIdRuleCount: Int,
    val catalogCount: Int,
    val resources: List<DeclaredAddonResourceSummary>,
)

private val declaredResourcesByName = DeclaredAddonResource.entries
    .mapNotNull { name -> name.protocolName?.let { it to name } }
    .toMap() + ("subtitle" to DeclaredAddonResource.Subtitles)
private val declaredTypesByName = DeclaredAddonType.entries.associateBy { it.protocolName }

/** Counts declaration entries, not effective availability or unique titles. No raw fields escape. */
internal fun AddonManifest.declaredCapabilities(): AddonDeclaredCapabilities {
    val groups = Array(DeclaredAddonResource.entries.size) { MutableResourceSummary() }
    for (resource in resources) {
        val category = declaredResourcesByName[resource.name] ?: DeclaredAddonResource.Other
        val group = groups[category.ordinal]
        group.declarationCount++
        group.idRuleCount += resource.idPrefixes.size.toLong()
        if (resource.idPrefixes.isEmpty()) group.unrestrictedDeclarationCount++
        for (type in resource.types) {
            val known = declaredTypesByName[type]
            if (known == null) group.otherTypeDeclarations++ else group.types.add(known)
        }
    }
    val defaultKnown = mutableSetOf<DeclaredAddonType>()
    var otherDefaultCount = 0
    for (type in types) {
        val known = declaredTypesByName[type]
        if (known == null) otherDefaultCount++ else defaultKnown.add(known)
    }
    return AddonDeclaredCapabilities(
        defaultTypes = DeclaredAddonType.entries.filter(defaultKnown::contains),
        otherDefaultTypeDeclarations = otherDefaultCount,
        defaultIdRuleCount = idPrefixes.size,
        catalogCount = catalogs.size,
        resources = DeclaredAddonResource.entries.mapNotNull { category ->
            val summary = groups[category.ordinal]
            summary.takeIf { it.declarationCount > 0 }?.let {
                DeclaredAddonResourceSummary(
                    resource = category,
                    declarationCount = it.declarationCount,
                    types = DeclaredAddonType.entries.filter(it.types::contains),
                    otherTypeDeclarations = it.otherTypeDeclarations,
                    idRuleCount = it.idRuleCount,
                    unrestrictedDeclarationCount = it.unrestrictedDeclarationCount,
                )
            }
        },
    )
}

private class MutableResourceSummary {
    var declarationCount = 0
    val types = mutableSetOf<DeclaredAddonType>()
    var otherTypeDeclarations = 0L
    var idRuleCount = 0L
    var unrestrictedDeclarationCount = 0
}
