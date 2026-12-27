package com.nuvio.app.features.profiles

/** The ready local profile's account association, not a remote authorization. */
internal data class CachedProfileAssociation(
    val accountId: String,
    val profileIndex: Int,
    val profileRecordId: String,
) {
    override fun toString(): String = "CachedProfileAssociation"
}

internal fun cachedProfileAssociation(
    loadedAccountId: String?,
    expectedProfileIndex: Int,
    rowProfileIndex: Int?,
    rowUserId: String?,
    rowProfileId: String?,
): CachedProfileAssociation? {
    val accountId = loadedAccountId?.takeIf { it.isNotBlank() } ?: return null
    if (rowProfileIndex != expectedProfileIndex) return null
    // Older local/anonymous rows may have omitted these fields. The loaded payload's
    // authoritative account is still required; an explicitly different account is never allowed.
    if (!rowUserId.isNullOrBlank() && rowUserId != accountId) return null
    return CachedProfileAssociation(accountId, expectedProfileIndex, rowProfileId.orEmpty())
}
