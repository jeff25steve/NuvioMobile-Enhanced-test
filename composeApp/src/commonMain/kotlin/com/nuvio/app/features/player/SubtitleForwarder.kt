package com.nuvio.app.features.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

object SubtitleForwarder {

    /**
     * Fetches addon subtitles for the given content and filters them by the user's
     * preferred and secondary language. Returns null on failure or timeout for
     * graceful degradation (external player launches without subtitles).
     *
     * Note: this path does **not** trigger lazy hash computation. The caller passes
     * whatever extras are already available (from [StreamBehaviorHints]). Computing
     * the hash would add latency that is unacceptable for the external-player launch
     * flow, which is already bounded by [timeoutMs].
     */
    suspend fun fetchForExternalPlayer(
        type: String,
        videoId: String,
        preferredLanguage: String,
        secondaryLanguage: String?,
        extras: SubtitleRequestExtras? = null,
        timeoutMs: Long = 10_000L,
    ): List<SubtitleInput>? = loadForLaunch(preferredLanguage, secondaryLanguage, timeoutMs) {
        // The global subtitle repository belongs to the in-app player. An external
        // launch must only read results from its own request.
        val requests = addonSubtitleRequests(type, videoId, extras)
        val results = loadAddonSubtitles(requests)
        orderAddonSubtitlesByPriority(requests.map { it.addonName }, results)
    }

    internal suspend fun loadForLaunch(
        preferredLanguage: String,
        secondaryLanguage: String?,
        timeoutMs: Long,
        load: suspend () -> List<AddonSubtitle>,
    ): List<SubtitleInput>? = try {
        withTimeoutOrNull(timeoutMs) {
            SubtitleRepository.loadForExternalPlayer {
                load().filter { subtitle ->
                    languageMatchesPreference(subtitle.language, preferredLanguage) ||
                        (secondaryLanguage != null && languageMatchesPreference(subtitle.language, secondaryLanguage))
                }.map { subtitle ->
                    SubtitleInput(url = subtitle.url, name = subtitle.display, lang = subtitle.language)
                }
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}
