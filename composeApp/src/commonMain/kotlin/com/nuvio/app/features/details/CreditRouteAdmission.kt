package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbEntityKind
import kotlinx.serialization.Serializable
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
private val creditRouteProcessNonce by lazy { Uuid.random().toString() }

/**
 * Same-process saved-state recovery proof. The nonce contains no profile/account data,
 * and the repository's owner epoch only advances on admission/revocation. A fresh
 * process or retired epoch must never reacquire ownership for this route.
 */
@Serializable
@ConsistentCopyVisibility
data class CreditRouteRestoreWitness internal constructor(
    private val processNonce: String,
    internal val ownerEpoch: Long,
) {
    internal fun restore(captureExactEpoch: (Long) -> MetadataAccessOwner?): CreditRouteOwner? {
        if (processNonce != creditRouteProcessNonce || ownerEpoch <= 0L) return null
        val owner = captureExactEpoch(ownerEpoch)?.takeIf { it.isCurrent() } ?: return null
        return CreditRouteOwner(owner, this)
    }

    override fun toString(): String = "CreditRouteRestoreWitness"

    companion object {
        internal fun issue(epoch: Long): CreditRouteRestoreWitness? =
            epoch.takeIf { it > 0L }?.let { CreditRouteRestoreWitness(creditRouteProcessNonce, it) }
    }
}

/** An opaque process-local navigation grant; never serialize a profile/account identity. */
class CreditRouteOwner internal constructor(
    private val owner: MetadataAccessOwner,
    internal val witness: CreditRouteRestoreWitness,
) {
    internal fun ownerIfCurrent(): MetadataAccessOwner? = owner.takeIf { it.isCurrent() }
    internal fun isCurrent(): Boolean = owner.isCurrent()
    override fun toString(): String = "CreditRouteOwner"
}

/** Do not recapture a new owner while resolving the clicked route's currently visible credit. */
internal fun <T : Any> captureCreditRouteOrigin(
    observedOwner: MetadataAccessOwner?,
    routeCurrent: () -> Boolean,
    observedEpoch: Long,
    readOrigin: () -> T?,
): Pair<CreditRouteOwner, T>? {
    val owner = observedOwner?.takeIf { it.isCurrent() && routeCurrent() } ?: return null
    val source = readOrigin() ?: return null
    if (!owner.isCurrent() || !routeCurrent()) return null
    val witness = CreditRouteRestoreWitness.issue(observedEpoch) ?: return null
    return CreditRouteOwner(owner, witness) to source
}

/** Explicit provider IDs remain usable from the exact displayed card, even when its
 * route alias differs. Only an exact originating title can authorize name-only lookup. */
internal fun MetaDetails?.personCreditSourceForRoute(type: String, id: String, person: MetaPerson): CreditSource? {
    if (this == null || person !in cast) return null
    val origin = personCreditOrigin(type, id, person)
    if (origin == null && person.tmdbId?.let { it > 0 } != true &&
        person.wikiId == null && person.mazeId?.let { it > 0 } != true
    ) return null
    return origin.creditSource(person.wikiId, person.mazeId, person.photo, person.role)
}

internal fun MetaDetails?.companyCreditSourceForRoute(
    type: String,
    id: String,
    company: MetaCompany,
    kind: TmdbEntityKind,
): CreditSource? {
    if (this == null) return null
    val members = if (kind == TmdbEntityKind.NETWORK) networks else productionCompanies
    if (company !in members) return null
    val origin = companyCreditOrigin(type, id, company, kind)
    if (origin == null && company.tmdbId?.let { it > 0 } != true && company.wikiId == null) return null
    return origin.creditSource(company.wikiId, null, company.logo)
}
