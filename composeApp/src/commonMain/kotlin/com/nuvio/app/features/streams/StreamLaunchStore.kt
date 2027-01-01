package com.nuvio.app.features.streams

import com.nuvio.app.isIos
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.player.PlayerDiskCacheOwner
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.capturePlayerDiskCacheOwner
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

data class StreamLaunch(
    val profileId: Int,
    val type: String,
    val videoId: String,
    val parentMetaId: String? = null,
    val parentMetaType: String? = null,
    val title: String,
    val logo: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val episodeThumbnail: String? = null,
    val pauseDescription: String? = null,
    val resumePositionMs: Long? = null,
    val resumeProgressFraction: Float? = null,
    val manualSelection: Boolean = false,
    val startFromBeginning: Boolean = false,
    val forceExternalPlayer: Boolean = false,
)

internal class StreamLaunchWithDiskCacheOwner(
    val launch: StreamLaunch,
    val diskCacheOwner: PlayerDiskCacheOwner?,
    val metadataOwner: MetadataAccessOwner? = null,
) {
    override fun toString(): String = "StreamLaunchWithDiskCacheOwner"
}

/** A queued route action owns both its original metadata lease and exact live launch entry. */
internal class StreamRouteLaunchAuthority(
    private val owner: MetadataAccessOwner,
    private val entryCurrent: () -> Boolean,
) {
    private val active = atomic(true)
    fun isCurrent(): Boolean = owner.readIfCurrent { active.value && entryCurrent() } == true
    fun retire() { active.value = false }
}

object StreamLaunchStore {
    private val lock = SynchronizedObject()
    private var nextLaunchId = 1L
    private val launches = mutableMapOf<Long, StreamLaunchWithDiskCacheOwner>()

    // Source discovery/preparation may suspend. Bind local disk reuse before
    // that work starts, rather than recapturing a possibly replaced account.
    fun put(launch: StreamLaunch): Long = putWithDiskCacheOwner(
        launch,
        if (!isIos && PlayerSettingsRepository.uiState.value.vodDiskCacheEnabled) {
            capturePlayerDiskCacheOwner(launch.profileId)
        } else null,
    )

    internal fun putWithDiskCacheOwner(launch: StreamLaunch, owner: PlayerDiskCacheOwner?): Long {
        val metadataOwner = captureMetadataAccessOwner()?.takeIf { captured ->
            captured.readIfCurrent { ProfileRepository.activeProfileId == launch.profileId } == true
        }
        return synchronized(lock) {
            val launchId = nextLaunchId++
            launches[launchId] = StreamLaunchWithDiskCacheOwner(
                launch, owner?.takeIf { it.profileId == launch.profileId }, metadataOwner,
            )
            launchId
        }
    }

    fun get(launchId: Long): StreamLaunch? = synchronized(lock) { launches[launchId]?.launch }

    internal fun getWithDiskCacheOwner(launchId: Long): StreamLaunchWithDiskCacheOwner? =
        synchronized(lock) { launches[launchId] }

    fun remove(launchId: Long) {
        synchronized(lock) { launches.remove(launchId) }
    }

    fun clear() = synchronized(lock) {
        // Old stream-navigation callbacks must not address an ID reused after a reset.
        launches.clear()
    }
}
