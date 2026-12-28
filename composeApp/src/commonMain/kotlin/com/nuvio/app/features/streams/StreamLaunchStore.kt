package com.nuvio.app.features.streams

import com.nuvio.app.isIos
import com.nuvio.app.features.player.PlayerDiskCacheOwner
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.capturePlayerDiskCacheOwner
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
) {
    override fun toString(): String = "StreamLaunchWithDiskCacheOwner"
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

    internal fun putWithDiskCacheOwner(launch: StreamLaunch, owner: PlayerDiskCacheOwner?): Long = synchronized(lock) {
        val launchId = nextLaunchId++
        launches[launchId] = StreamLaunchWithDiskCacheOwner(
            launch, owner?.takeIf { it.profileId == launch.profileId },
        )
        launchId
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
