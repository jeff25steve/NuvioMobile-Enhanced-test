package com.nuvio.app.features.streams

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.plugins.PluginsUiState
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.pluginSettingsSearchRevision
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.usenet.UsenetRepository
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridServiceCredential
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.supports
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.details.metadataOwnershipChanges
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers

/** The credential is a request capability, never part of a shared-search key. */
internal class OwnedStreamSearch(
    val authority: StreamSearchAuthority,
    val cacheCheckCredential: DebridServiceCredential?,
) {
    override fun toString(): String = "OwnedStreamSearch"
}

/** Capture once before planning sources or dispatching a collector. */
internal fun captureOwnedStreamSearch(): OwnedStreamSearch? =
    captureOwnedStreamSearchForOwner(captureMetadataAccessOwner())

/** A launch-bound caller must never recapture the replacement account. */
internal fun captureOwnedStreamSearchForOwner(metadataOwner: MetadataAccessOwner?): OwnedStreamSearch? {
    metadataOwner ?: return null
    val (profileId, resolver) = metadataOwner.readIfCurrent {
        val profile = ProfileRepository.activeProfileId
        profile to DebridSettingsRepository.resolverCredentialSnapshotForProfile(profile)
    } ?: return null
    val token = resolver?.token
    val cacheCheckCredential = resolver?.credential?.takeIf {
        it.provider.supports(DebridProviderCapability.LocalTorrentCacheCheck)
    }
    val authority = StreamSearchAuthority(
        profileId = profileId,
        metadataOwner = metadataOwner,
        resolverToken = token,
        changes = merge(metadataOwnershipChanges(), DebridSettingsRepository.resolverCredentialChanges),
    ) { action ->
        DebridSettingsRepository.withCurrentResolverCredential(profileId, token) { action(); true } == true
    }
    return OwnedStreamSearch(authority, cacheCheckCredential).takeIf { authority.isCurrent() }
}

/**
 * Cache-hit admission must also see a changed source setup before the provider
 * plan is built. This reads local snapshots only; the narrower exact network
 * target configuration still determines whether the shared provider work is reused.
 */
internal fun currentLocalStreamConfiguration(type: String, pluginState: PluginsUiState): StreamSearchSourceConfiguration {
    val installed = AddonRepository.uiState.value.addons.enabledAddons()
    val pluginGroups = if (AppFeaturePolicy.pluginsEnabled && pluginState.pluginsEnabled) {
        val enabled = pluginState.scrapers.filter { it.enabled }
        if (!pluginState.groupStreamsByRepository) enabled.map {
            StreamSearchPluginGroupIdentity(false, listOf(it.streamSearchToken))
        } else {
            val repositories = pluginState.repositories.associateBy { it.manifestUrl }
            enabled.groupBy { it.repositoryUrl }.map { (url, scrapers) ->
                StreamSearchPluginGroupIdentity(true,
                    scrapers.sortedBy { it.name.lowercase() }.map { it.streamSearchToken },
                    repositories[url]?.streamSearchPresentationToken)
            }
        }
    } else emptyList()
    val servers = ServerRepository.uiState.value
    val usenet = if (AppFeaturePolicy.usenetEnabled && UsenetRepository.isSupported) {
        UsenetRepository.uiState.value.takeIf { it.profileId == ProfileRepository.activeProfileId }
            ?.sources?.takeIf { it.ready }?.streamSearchToken
    } else null
    return StreamSearchSourceConfiguration(
        addonTokens = installed.flatMap { addon ->
            addon.manifest?.let { listOf(it.streamSearchToken, addon.streamSearchPresentationToken) }.orEmpty()
        },
        serverIds = servers.enabledConnections.map { "server:${it.id}" },
        serverRevision = if (servers.enabledConnections.isEmpty()) 0 else servers.revision,
        pluginGroups = pluginGroups,
        usenetToken = usenet,
        pluginSettingsToken = pluginSettingsSearchRevision.current.takeIf { pluginGroups.isNotEmpty() },
    )
}

/** Current source plan checks read immutable StateFlow snapshots, never fetch a provider. */
internal fun isCurrentLocalStreamConfiguration(type: String, expected: StreamSearchSourceConfiguration): Boolean =
    currentLocalStreamConfiguration(type, if (AppFeaturePolicy.pluginsEnabled) PluginRepository.uiState.value
        else PluginsUiState(pluginsEnabled = false)) == expected

internal fun streamSourceConfigurationChanges(): Flow<Unit> = merge(
    AddonRepository.uiState.map { Unit },
    PluginRepository.uiState.map { Unit },
    ServerRepository.uiState.map { Unit },
    UsenetRepository.uiState.map { Unit },
    pluginSettingsSearchRevision.changes,
).flowOn(Dispatchers.Default)
