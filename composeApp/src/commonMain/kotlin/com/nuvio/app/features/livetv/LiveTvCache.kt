package com.nuvio.app.features.livetv

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.servers.ServerStorage
import com.nuvio.app.features.player.PlaybackDrm
import com.nuvio.app.features.player.PlaybackDrmScheme
import com.nuvio.app.features.profiles.ProfilePinCrypto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val ChannelsCachePath = "live_tv/channels.json"
private const val EpgCachePath = "live_tv/epg.json"
private const val ChannelsDrmCacheKey = "live_tv_channels_secrets"

private val liveTvCacheJson = Json {
    ignoreUnknownKeys = true
}

@Serializable
private data class CachedLiveTvChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String? = null,
    val playlistId: String? = null,
    val playlistName: String? = null,
    @SerialName("headers")
    val legacyHeaders: Map<String, String> = emptyMap(),
    val streamType: String? = null,
    val stalkerCommand: String? = null,
    val epgId: String? = null,
    // Read-only compatibility with earlier PR builds that briefly wrote DRM into the cache file.
    val drm: CachedPlaybackDrm? = null,
)

@Serializable
private data class CachedPlaybackDrm(
    val scheme: String,
    val clearKeys: Map<String, String> = emptyMap(),
    val licenseUrl: String? = null,
    val licenseHeaders: Map<String, String> = emptyMap(),
)

private fun PlaybackDrm.toCached(): CachedPlaybackDrm = CachedPlaybackDrm(
    scheme = scheme.name,
    clearKeys = clearKeys,
    licenseUrl = licenseUrl,
    licenseHeaders = licenseHeaders,
)

private fun CachedPlaybackDrm.toPlaybackDrm(): PlaybackDrm? {
    val drmScheme = PlaybackDrmScheme.entries.firstOrNull { it.name == scheme } ?: return null
    return PlaybackDrm(
        scheme = drmScheme,
        clearKeys = clearKeys,
        licenseUrl = licenseUrl,
        licenseHeaders = licenseHeaders,
    )
}

@Serializable
private data class CachedLiveTvChannelsPayload(
    val signature: String,
    val savedAtMillis: Long,
    val epgUrls: List<String> = emptyList(),
    val channels: List<CachedLiveTvChannel> = emptyList(),
    val hasDrmMetadata: Boolean = false,
    val hasSensitiveMetadata: Boolean = false,
)

@Serializable
private data class CachedLiveTvStreamSecrets(
    val headers: Map<String, String> = emptyMap(),
    val drm: CachedPlaybackDrm? = null,
)

@Serializable
private data class CachedLiveTvDrmPayload(
    val signature: String,
    val channels: Map<String, CachedLiveTvStreamSecrets> = emptyMap(),
)

@Serializable
private data class CachedLiveTvProgram(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val description: String? = null,
    val category: String? = null,
)

@Serializable
private data class CachedLiveTvEpgPayload(
    val signature: String,
    val savedAtMillis: Long,
    val programs: Map<String, List<CachedLiveTvProgram>> = emptyMap(),
)

internal class LiveTvCachedChannels(
    val signature: String,
    val savedAtMillis: Long,
    val epgUrls: List<String>,
    val channels: List<LiveTvChannel>,
)

internal class LiveTvCachedEpg(
    val signature: String,
    val savedAtMillis: Long,
    val programs: Map<String, List<LiveTvEpgProgram>>,
)

internal object LiveTvCacheStore {
    fun loadChannels(): LiveTvCachedChannels? = runCatching {
        val payload = AppFileCache.read(ChannelsCachePath)?.takeIf(String::isNotBlank) ?: return null
        val decoded = liveTvCacheJson.decodeFromString<CachedLiveTvChannelsPayload>(payload)
        val encryptedDrm = ServerStorage.read(ProfileScopedKey.of(ChannelsDrmCacheKey))
            ?.takeIf(String::isNotBlank)
            ?.let { liveTvCacheJson.decodeFromString<CachedLiveTvDrmPayload>(it) }
            ?.takeIf { it.signature == decoded.signature }
        val legacySecrets = decoded.channels.mapNotNull { channel ->
            if (channel.legacyHeaders.isEmpty() && channel.drm == null) return@mapNotNull null
            channel.id to CachedLiveTvStreamSecrets(
                headers = channel.legacyHeaders,
                drm = channel.drm,
            )
        }.toMap()
        // Encrypted entries win; merge any legacy-only entries so an interrupted migration
        // cannot drop channel credentials while the plaintext copy is being removed.
        val secretsByChannel = legacySecrets + encryptedDrm?.channels.orEmpty()
        if (decoded.hasDrmMetadata && secretsByChannel.values.none { it.drm != null }) return null
        if (decoded.hasSensitiveMetadata && secretsByChannel.isEmpty()) return null
        if (legacySecrets.isNotEmpty()) {
            val migrated = CachedLiveTvDrmPayload(decoded.signature, secretsByChannel)
            ServerStorage.write(
                ProfileScopedKey.of(ChannelsDrmCacheKey),
                liveTvCacheJson.encodeToString(migrated),
            )
            // Remove legacy plaintext headers and DRM only after the encrypted migration commits.
            val sanitized = decoded.copy(
                hasDrmMetadata = decoded.hasDrmMetadata || legacySecrets.values.any { it.drm != null },
                hasSensitiveMetadata = decoded.hasSensitiveMetadata || legacySecrets.isNotEmpty(),
                channels = decoded.channels.map { it.copy(legacyHeaders = emptyMap(), drm = null) },
            )
            try {
                AppFileCache.write(ChannelsCachePath, liveTvCacheJson.encodeToString(sanitized))
            } catch (error: Exception) {
                // If sanitization cannot be persisted, try to remove the old plaintext payload
                // rather than leave credential-bearing channel headers on disk.
                runCatching { AppFileCache.write(ChannelsCachePath, "") }
                throw error
            }
        }
        LiveTvCachedChannels(
            signature = decoded.signature,
            savedAtMillis = decoded.savedAtMillis,
            epgUrls = decoded.epgUrls,
            channels = decoded.channels.map { channel ->
                LiveTvChannel(
                    id = channel.id,
                    name = channel.name,
                    streamUrl = channel.streamUrl,
                    logoUrl = channel.logoUrl,
                    group = channel.group,
                    playlistId = channel.playlistId,
                    playlistName = channel.playlistName,
                    headers = secretsByChannel[channel.id]?.headers.orEmpty(),
                    streamType = channel.streamType,
                    stalkerCommand = channel.stalkerCommand,
                    epgId = channel.epgId,
                    drm = secretsByChannel[channel.id]?.drm?.toPlaybackDrm(),
                )
            },
        )
    }.getOrNull()

    fun saveChannels(signature: String, savedAtMillis: Long, epgUrls: List<String>, channels: List<LiveTvChannel>) {
        runCatching {
            val payload = CachedLiveTvChannelsPayload(
                signature = signature,
                savedAtMillis = savedAtMillis,
                epgUrls = epgUrls,
                hasDrmMetadata = channels.any { it.drm != null },
                hasSensitiveMetadata = channels.any { it.headers.isNotEmpty() || it.drm != null },
                channels = channels.map { channel ->
                    CachedLiveTvChannel(
                        id = channel.id,
                        name = channel.name,
                        streamUrl = channel.streamUrl,
                        logoUrl = channel.logoUrl,
                        group = channel.group,
                        playlistId = channel.playlistId,
                        playlistName = channel.playlistName,
                        streamType = channel.streamType,
                        stalkerCommand = channel.stalkerCommand,
                        epgId = channel.epgId,
                    )
                },
            )
            val secretsPayload = CachedLiveTvDrmPayload(
                signature = signature,
                channels = channels.mapNotNull { channel ->
                    val drm = channel.drm?.toCached()
                    if (channel.headers.isEmpty() && drm == null) return@mapNotNull null
                    channel.id to CachedLiveTvStreamSecrets(
                        headers = channel.headers,
                        drm = drm,
                    )
                }.toMap(),
            )
            // Stream headers, cookies, DRM keys and license credentials are sensitive. Keep
            // them in Keystore/Keychain-backed profile storage, never the plaintext cache file.
            ServerStorage.write(
                ProfileScopedKey.of(ChannelsDrmCacheKey),
                secretsPayload.takeIf { it.channels.isNotEmpty() }?.let { liveTvCacheJson.encodeToString(it) },
            )
            AppFileCache.write(ChannelsCachePath, liveTvCacheJson.encodeToString(payload))
        }
    }

    fun loadEpg(): LiveTvCachedEpg? = runCatching {
        val payload = AppFileCache.read(EpgCachePath)?.takeIf(String::isNotBlank) ?: return null
        val decoded = liveTvCacheJson.decodeFromString<CachedLiveTvEpgPayload>(payload)
        LiveTvCachedEpg(
            signature = decoded.signature,
            savedAtMillis = decoded.savedAtMillis,
            programs = decoded.programs.mapValues { (_, programs) ->
                programs.map { program ->
                    LiveTvEpgProgram(
                        title = program.title,
                        startMillis = program.startMillis,
                        endMillis = program.endMillis,
                        description = program.description,
                        category = program.category,
                    )
                }
            },
        )
    }.getOrNull()

    fun saveEpg(signature: String, savedAtMillis: Long, programs: Map<String, List<LiveTvEpgProgram>>) {
        runCatching {
            val payload = CachedLiveTvEpgPayload(
                signature = signature,
                savedAtMillis = savedAtMillis,
                programs = programs.mapValues { (_, list) ->
                    list.map { program ->
                        CachedLiveTvProgram(
                            title = program.title,
                            startMillis = program.startMillis,
                            endMillis = program.endMillis,
                            description = program.description,
                            category = program.category,
                        )
                    }
                },
            )
            AppFileCache.write(EpgCachePath, liveTvCacheJson.encodeToString(payload))
        }
    }

    fun clear(): Boolean {
        fun clearPath(path: String): Boolean = runCatching {
            AppFileCache.write(path, "")
            AppFileCache.read(path).isNullOrBlank()
        }.getOrDefault(false)

        val channelsCleared = clearPath(ChannelsCachePath)
        val epgCleared = clearPath(EpgCachePath)
        val drmCleared = runCatching {
            ServerStorage.write(ProfileScopedKey.of(ChannelsDrmCacheKey), null)
            true
        }.getOrDefault(false)
        return channelsCleared && epgCleared && drmCleared
    }
}

internal fun liveTvChannelSourceSignature(
    state: LiveTvUiState,
    accountUserId: String,
    profileIndex: Int,
): String = ProfilePinCrypto.sha256Hex(
        buildString {
            appendSignatureField("live-tv-channel-sources-v4")
            appendSignatureField(accountUserId)
            appendSignatureField(profileIndex.toString())
            val enabledPlaylists = state.playlists.filter { it.isEnabled }
            append(enabledPlaylists.size).append(';')
            enabledPlaylists.forEach { playlist ->
                appendSignatureField(playlist.id)
                appendSignatureField(playlist.type.name)
                appendSignatureField(playlist.name)
                appendSignatureField(playlist.source)
            }

            val xtream = state.xtreamSettings
            appendSignatureField("xtream")
            val xtreamActive = xtream.isConfigured && xtream.isEnabled
            appendSignatureField(if (xtreamActive) "enabled" else "disabled")
            if (xtreamActive) {
                appendSignatureField(xtream.serverUrl)
                appendSignatureField(xtream.username)
                appendSignatureField(xtream.password)
            }

            val stalker = state.stalkerSettings
            appendSignatureField("stalker")
            val stalkerActive = stalker.isConfigured && stalker.isEnabled
            appendSignatureField(if (stalkerActive) "enabled" else "disabled")
            if (stalkerActive) {
                appendSignatureField(stalker.portalUrl)
                appendSignatureField(stalker.macAddress)
                appendSignatureField(stalker.username)
                appendSignatureField(stalker.password)
            }
        },
    )

internal fun liveTvEpgSourceSignature(
    channelSourceSignature: String,
    requestCacheKeys: List<String>,
): String = ProfilePinCrypto.sha256Hex(
    buildString {
        appendSignatureField("live-tv-epg-sources-v2")
        appendSignatureField(channelSourceSignature)
        append(requestCacheKeys.size).append(';')
        requestCacheKeys.forEach { appendSignatureField(it) }
    },
)

private fun StringBuilder.appendSignatureField(value: String) {
    append(value.length).append(':').append(value).append(';')
}
