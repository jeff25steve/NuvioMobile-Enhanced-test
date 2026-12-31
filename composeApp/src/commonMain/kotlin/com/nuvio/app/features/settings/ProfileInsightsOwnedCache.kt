package com.nuvio.app.features.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.MetadataOwnerSlot

/** Compose may retain a produceState value while an owner key changes. Never render it untagged. */
internal class ProfileInsightsOwnedValue<T : Any>(
    private val ownerKey: Any,
    private val value: T,
) {
    fun readFor(owner: MetadataAccessOwner?): T? =
        owner?.readIfCurrent { value.takeIf { owner.key == ownerKey } }
}

/** One in-memory snapshot, admitted by the same exact ready owner as metadata. */
internal class ProfileInsightsOwnedCache<Core : Any, Stats : Any> {
    private val slot = MetadataOwnerSlot()
    private var core: Core? = null
    private var statsSource: Core? = null
    private var stats: Stats? = null

    fun coreFor(owner: MetadataAccessOwner): Core? = slot.read(owner) { core }

    fun rememberCore(owner: MetadataAccessOwner, snapshot: Core): Boolean {
        if (!slot.admit(owner) { clear() }) return false
        return slot.read(owner) {
            if (core !== snapshot) {
                core = snapshot
                statsSource = null
                stats = null
            }
            true
        } == true
    }

    fun statsFor(owner: MetadataAccessOwner, source: Core): Stats? =
        slot.read(owner) { stats.takeIf { core === source && statsSource === source } }

    fun rememberStats(owner: MetadataAccessOwner, source: Core, resolved: Stats): Boolean =
        slot.read(owner) {
            if (core !== source) {
                false
            } else {
                statsSource = source
                stats = resolved
                true
            }
        } == true

    fun revokeIfStale() {
        slot.revokeIfStale { clear() }
    }

    private fun clear() {
        core = null
        statsSource = null
        stats = null
    }
}

/** The exact selection instance and owner both have to survive a queued sheet action. */
internal class ProfileInsightsSelection<T : Any> {
    private var selected by mutableStateOf<ProfileInsightsOwnedValue<T>?>(null)

    fun open(owner: MetadataAccessOwner, value: T) {
        if (owner.isCurrent()) selected = ProfileInsightsOwnedValue(owner.key, value)
    }

    fun currentFor(owner: MetadataAccessOwner?): ProfileInsightsOwnedValue<T>? =
        selected?.takeIf { it.readFor(owner) != null }

    fun dismiss(captured: ProfileInsightsOwnedValue<T>) {
        if (selected === captured) selected = null
    }

    /** Do not navigate while holding account/profile locks; admit immediately before dispatch. */
    fun dispatch(
        captured: ProfileInsightsOwnedValue<T>,
        owner: MetadataAccessOwner,
        action: () -> Unit,
    ): Boolean {
        if (selected !== captured || captured.readFor(owner) == null) return false
        selected = null
        action()
        return true
    }
}

internal data class ProfileInsightsRefreshHandle(
    val binding: Any,
    val owner: MetadataAccessOwner,
)

/** A queued gesture must not resolve the replacement account's current binding. */
internal fun profileInsightsRefreshHandleIsCurrent(
    captured: ProfileInsightsRefreshHandle?,
    current: ProfileInsightsRefreshHandle?,
): Boolean = captured != null && current != null &&
    captured.binding === current.binding && captured.owner.key == current.owner.key &&
    captured.owner.isCurrent()
