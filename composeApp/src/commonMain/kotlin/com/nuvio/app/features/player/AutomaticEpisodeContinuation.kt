package com.nuvio.app.features.player

import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.profiles.CachedProfileAssociation
import com.nuvio.app.features.profiles.ProfileSettingsOwner
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * An automatic episode transition owns the resolver children of the original
 * autoplay job. Retired results cannot be handed to the playback mutation path.
 * Manual selection keeps its existing runtime scope.
 */
internal class AutomaticEpisodeContinuation(
    val scope: CoroutineScope,
    private val ownsRequest: () -> Boolean,
) {
    fun isCurrent(): Boolean = ownsRequest()
}

internal suspend fun <T> AutomaticEpisodeContinuation?.runCurrentStep(
    resolve: suspend () -> T,
    publish: suspend (T) -> Unit,
) {
    if (this != null) {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return
    }
    val result = resolve()
    if (this != null) {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return
    }
    publish(result)
}

/** Transfer a prepared resource only while its exact handoff still belongs to this request. */
internal suspend fun AutomaticEpisodeContinuation.publishPreparedResourceIfCurrent(
    takeOwnership: () -> Boolean,
    publish: suspend () -> Unit,
    adopted: () -> Boolean,
    retire: () -> Unit,
) {
    if (!takeOwnership()) return
    try {
        currentCoroutineContext().ensureActive()
        if (isCurrent()) publish()
    } finally {
        if (!adopted()) retire()
    }
}

internal data class AutomaticEpisodePartyAuthority(
    val id: String,
    val memberId: String,
    val hostMemberId: String?,
    val mediaKey: String,
    val hostOnly: Boolean,
)

internal fun PlayerScreenRuntime.currentAutomaticEpisodePartyAuthority(): AutomaticEpisodePartyAuthority? =
    PartyRepository.state.value.party
        ?.takeIf { it.media.key == partyKey }
        ?.let { AutomaticEpisodePartyAuthority(it.id, it.memberId, it.hostMemberId, it.media.key, it.hostOnly) }

internal data class AutomaticEpisodeAdvanceTarget(
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val hasAired: Boolean,
) {
    fun matches(videoId: String, season: Int?, episode: Int?): Boolean =
        hasAired && this.videoId == videoId && this.season == season && this.episode == episode
}

internal class AutomaticEpisodeAdvanceOwner(
    private val playbackKey: PlaybackKey,
    private val controller: Any?,
    private val profileId: Int,
    private val profileRevision: Long,
    private val launchId: Long?,
    private val parentMetaId: String,
    private val parentMetaType: String,
    val target: AutomaticEpisodeAdvanceTarget?,
    private val partyAuthority: AutomaticEpisodePartyAuthority?,
) {
    fun matches(current: AutomaticEpisodeAdvanceOwner): Boolean =
        playbackKey == current.playbackKey && controller === current.controller &&
            profileId == current.profileId && profileRevision == current.profileRevision &&
            launchId == current.launchId && parentMetaId == current.parentMetaId &&
            parentMetaType == current.parentMetaType && target == current.target &&
            partyAuthority == current.partyAuthority
}

internal fun PlayerScreenRuntime.captureAutomaticEpisodeAdvanceOwner(): AutomaticEpisodeAdvanceOwner =
    AutomaticEpisodeAdvanceOwner(
        activePlaybackKey, playerController, profileId, ProfileRepository.profileSettingsRevocations.value,
        args.launchId, parentMetaId, parentMetaType,
        nextEpisodeInfo?.let { AutomaticEpisodeAdvanceTarget(it.videoId, it.season, it.episode, it.hasAired) },
        currentAutomaticEpisodePartyAuthority(),
    )

/** A numeric profile lease alone is not sufficient when its account/row is unknown. */
internal fun localAutomaticEpisodeOwnerIsCurrent(
    hasCachedAssociation: Boolean,
    metadataOwnerIsCurrent: () -> Boolean,
    exactReadyLeaseIsCurrent: () -> Boolean,
    routeAllowed: Boolean = true,
): Boolean = routeAllowed && (hasCachedAssociation || metadataOwnerIsCurrent()) && exactReadyLeaseIsCurrent()

/** Exact admitted local/profile and metadata authority, retained by one auto-advance request. */
internal class AutomaticEpisodeProfileAuthority(
    private val metadataOwner: MetadataAccessOwner?,
    private val localOwner: ProfileSettingsOwner?,
    private val localAssociation: CachedProfileAssociation?,
    private val exactReadyLeaseIsCurrent: (ProfileSettingsOwner, CachedProfileAssociation?) -> Boolean,
) {
    fun isCurrent(network: Boolean, routeAllowed: Boolean): Boolean =
        localAutomaticEpisodeOwnerIsCurrent(
            routeAllowed = routeAllowed,
            hasCachedAssociation = localAssociation != null,
            metadataOwnerIsCurrent = { metadataOwner?.isCurrent() == true },
            exactReadyLeaseIsCurrent = {
                localOwner?.let { exactReadyLeaseIsCurrent(it, localAssociation) } == true
            },
        ) && (!network || metadataOwner?.isCurrent() == true)
}

internal fun captureAutomaticEpisodeProfileAuthority(profileId: Int): AutomaticEpisodeProfileAuthority {
    val metadataOwner = captureMetadataAccessOwner()
    val localOwner = ProfileRepository.captureProfileSettingsOwner(profileId)
    val localAssociation = localOwner?.let(ProfileRepository::captureCachedProfileAssociation)
    return AutomaticEpisodeProfileAuthority(metadataOwner, localOwner, localAssociation) { owner, association ->
        ProfileRepository.runIfCurrentCachedProfileAssociation(owner, association) { true } == true
    }
}
