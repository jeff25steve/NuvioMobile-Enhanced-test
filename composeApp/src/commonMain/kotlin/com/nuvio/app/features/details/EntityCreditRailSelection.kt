package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.features.tmdb.TmdbEntityRail
import com.nuvio.app.features.tmdb.TmdbEntityRailType

private const val ENTITY_CREDIT_GRID_MIN_TITLES = 8

internal fun TmdbEntityRail.creditRailKey(): String = "${mediaType.name}:${railType.name}"

/** A local grid contains the exact loaded rail, not an instruction to fetch more pages. */
internal fun findAdmittedEntityCreditRail(
    data: TmdbEntityBrowseData?,
    selectedKey: String?,
    ownerCurrent: Boolean,
    consentCurrent: Boolean,
    allowPublicPaging: Boolean = false,
): TmdbEntityRail? {
    if (!ownerCurrent || !consentCurrent || selectedKey == null || data == null) return null
    val rail = data.rails.singleOrNull { it.creditRailKey() == selectedKey } ?: return null
    if (allowPublicPaging && data.header.id == 0 && rail.railType == TmdbEntityRailType.RECENT && rail.hasMore) return rail
    if (rail.items.size < ENTITY_CREDIT_GRID_MIN_TITLES) return null
    val distinctKeys = HashSet<String>(ENTITY_CREDIT_GRID_MIN_TITLES)
    for (item in rail.items) {
        distinctKeys += item.stableKey()
        if (distinctKeys.size >= ENTITY_CREDIT_GRID_MIN_TITLES) return rail
    }
    return null
}

/** Never forward a stale poster from a previous rail publication or another typed rail. */
internal fun admitEntityCreditRailItem(
    data: TmdbEntityBrowseData?,
    selectedKey: String?,
    renderedRail: TmdbEntityRail,
    requested: MetaPreview,
    ownerCurrent: Boolean,
    consentCurrent: Boolean,
    allowPublicPaging: Boolean = false,
): MetaPreview? {
    val rail = findAdmittedEntityCreditRail(data, selectedKey, ownerCurrent, consentCurrent, allowPublicPaging)
    if (rail !== renderedRail) return null
    return rail.items.firstOrNull { it === requested }
}

/**
 * Public credit data and credentialled TMDB data have different admission paths.
 * A local expanded grid does not restore permission that the current settings retired.
 */
internal fun entityCreditGridConsent(
    kind: TmdbEntityKind,
    headerId: Int,
    enabled: Boolean,
    productions: Boolean,
    networks: Boolean,
    privateViewing: Boolean,
    credential: Boolean,
): Boolean {
    if (!enabled || privateViewing || headerId < 0) return false
    val moduleEnabled = when (kind) {
        TmdbEntityKind.COMPANY -> productions
        TmdbEntityKind.NETWORK -> networks
    }
    return moduleEnabled && ((headerId == 0 && !credential) || (headerId > 0 && credential))
}
