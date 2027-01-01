package com.nuvio.app.features.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AutomaticEpisodeContinuationTest {
    private val source = "https://example.invalid/same"
    private val key = PlaybackKey(source, "show:1:1", 1, 1)
    private val controller = Any()
    private val party = AutomaticEpisodePartyAuthority("party", "member", "member", "show:1:1", true)

    private fun owner(
        playbackKey: PlaybackKey = key,
        playbackController: Any? = controller,
        profileId: Int = 1,
        profileRevision: Long = 4,
        launchId: Long? = 10,
        parentMetaId: String = "show",
        parentMetaType: String = "series",
        target: AutomaticEpisodeAdvanceTarget? = AutomaticEpisodeAdvanceTarget("show:1:2", 1, 2, true),
        partyAuthority: AutomaticEpisodePartyAuthority? = party,
    ) = AutomaticEpisodeAdvanceOwner(
        playbackKey, playbackController, profileId, profileRevision, launchId, parentMetaId, parentMetaType, target, partyAuthority,
    )

    @Test
    fun exactOwnerRejectsSameSourceDifferentEpisodeControllerProfileAndPartyAuthority() {
        val admitted = owner()
        assertTrue(admitted.matches(owner()))
        assertFalse(admitted.matches(owner(playbackKey = key.copy(videoId = "show:1:2", episodeNumber = 2))))
        assertFalse(admitted.matches(owner(playbackController = Any())))
        assertFalse(admitted.matches(owner(profileId = 2)))
        assertFalse(admitted.matches(owner(profileRevision = 5)))
        assertFalse(admitted.matches(owner(launchId = 11)))
        assertFalse(admitted.matches(owner(parentMetaId = "other")))
        assertFalse(admitted.matches(owner(parentMetaType = "movie")))
        assertFalse(admitted.matches(owner(target = AutomaticEpisodeAdvanceTarget("show:1:2", 1, 3, true))))
        assertFalse(admitted.matches(owner(target = AutomaticEpisodeAdvanceTarget("show:1:2", 1, 2, false))))
        assertFalse(admitted.matches(owner(partyAuthority = party.copy(hostMemberId = "other"))))
        assertFalse(admitted.matches(owner(partyAuthority = null)))
    }

    @Test
    fun delayedOldResolveCannotPublishAfterNewerSelectionEvenWithSameOwner() = runTest {
        val first = Any()
        var generation = first
        val oldResult = CompletableDeferred<String>()
        val published = mutableListOf<String>()
        val old = AutomaticEpisodeContinuation(this) { generation === first }
        val oldJob = launch { old.runCurrentStep({ oldResult.await() }) { published += it } }
        runCurrent()

        val newer = Any()
        generation = newer
        AutomaticEpisodeContinuation(this) { generation === newer }
            .runCurrentStep({ "newer" }) { published += it }
        oldResult.complete("old")
        oldJob.join()

        assertEquals(listOf("newer"), published)
    }

    @Test
    fun lostPartyAuthorityWhileResolverSuspendsRejectsPublicationAndRetiredStart() = runTest {
        val admitted = owner()
        var current = admitted
        val result = CompletableDeferred<String>()
        val continuation = AutomaticEpisodeContinuation(this) { admitted.matches(current) }
        var published = false
        var resolved = false
        val job = launch { continuation.runCurrentStep({ result.await() }) { published = true } }
        runCurrent()
        current = owner(partyAuthority = party.copy(hostMemberId = "other"))
        result.complete("old")
        job.join()
        assertFalse(published)

        continuation.runCurrentStep({ resolved = true }) { published = true }
        assertFalse(resolved)
        assertFalse(published)
    }

    @Test
    fun cancelledParentOwnsResolverChildEvenWhenBackendCompletesAfterCancellation() = runTest {
        val result = CompletableDeferred<String>()
        var published = false
        val parent = launch {
            val continuation = AutomaticEpisodeContinuation(this) { true }
            continuation.scope.launch {
                continuation.runCurrentStep({ withContext(NonCancellable) { result.await() } }) {
                    published = true
                }
            }
        }
        runCurrent()
        assertTrue(parent.isActive)
        parent.cancel()
        result.complete("late")
        parent.join()
        assertFalse(published)
    }

    @Test
    fun stalePreparedResourceRetiresExactlyItsOwnHandoffWithoutPublishing() = runTest {
        val continuation = AutomaticEpisodeContinuation(this) { false }
        var published = false
        var retired = 0
        continuation.publishPreparedResourceIfCurrent(
            takeOwnership = { true },
            publish = { published = true },
            adopted = { false },
            retire = { retired++ },
        )
        assertFalse(published)
        assertEquals(1, retired)

        continuation.publishPreparedResourceIfCurrent(
            takeOwnership = { false }, // a newer request owns this handoff
            publish = { published = true },
            adopted = { false },
            retire = { retired++ },
        )
        assertFalse(published)
        assertEquals(1, retired)
    }

    @Test
    fun preparedResourceIsRetiredOnCancellationButNotAfterAdoption() = runTest {
        var adopted = false
        var retired = 0
        val current = AutomaticEpisodeContinuation(this) { true }
        current.publishPreparedResourceIfCurrent(
            takeOwnership = { true },
            publish = { adopted = true },
            adopted = { adopted },
            retire = { retired++ },
        )
        assertTrue(adopted)
        assertEquals(0, retired)

        adopted = false
        val entered = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<Unit>()
        val job = launch {
            val continuation = AutomaticEpisodeContinuation(this) { true }
            continuation.publishPreparedResourceIfCurrent(
                takeOwnership = { true },
                publish = { entered.complete(Unit); pending.await() },
                adopted = { adopted },
                retire = { retired++ },
            )
        }
        entered.await()
        job.cancel()
        job.join()
        assertFalse(adopted)
        assertEquals(1, retired)
    }

    @Test
    fun localAutomaticOwnerRequiresKnownAssociationOrMetadataLeaseAndExactReadyRow() {
        var readyChecks = 0
        fun ready(): Boolean { readyChecks++; return true }
        assertFalse(localAutomaticEpisodeOwnerIsCurrent(false, { false }, ::ready))
        assertEquals(0, readyChecks)
        assertTrue(localAutomaticEpisodeOwnerIsCurrent(true, { false }, ::ready)) // offline cached row
        assertTrue(localAutomaticEpisodeOwnerIsCurrent(false, { true }, ::ready)) // known metadata lease
        assertFalse(localAutomaticEpisodeOwnerIsCurrent(true, { true }, { false })) // retired row
        assertEquals(2, readyChecks)
    }

    @Test
    fun terminalRoutePauseDeniesAutomaticPlaybackEvenWithValidLocalOwner() {
        var ownerChecks = 0
        assertFalse(localAutomaticEpisodeOwnerIsCurrent(
            hasCachedAssociation = true,
            metadataOwnerIsCurrent = { ownerChecks++; true },
            exactReadyLeaseIsCurrent = { ownerChecks++; true },
            routeAllowed = false,
        ))
        assertEquals(0, ownerChecks)
    }

    @Test
    fun existingManualContinuationAndCurrentAutomaticResultStillPublish() = runTest {
        val published = mutableListOf<Int>()
        val manual: AutomaticEpisodeContinuation? = null
        manual.runCurrentStep({ 1 }) { published += it }
        AutomaticEpisodeContinuation(this) { true }.runCurrentStep({ 2 }) { published += it }
        assertEquals(listOf(1, 2), published)
    }
}
