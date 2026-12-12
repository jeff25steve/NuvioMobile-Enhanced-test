@file:OptIn(ExperimentalEncodingApi::class)

package com.nuvio.app.features.player

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

enum class PlaybackDrmScheme { ClearKey, Widevine }

data class PlaybackDrm(
    val scheme: PlaybackDrmScheme,
    val clearKeys: Map<String, String> = emptyMap(),
    val licenseUrl: String? = null,
    val licenseHeaders: Map<String, String> = emptyMap(),
) {
    val hasLocalClearKeys: Boolean
        get() = scheme == PlaybackDrmScheme.ClearKey && clearKeys.isNotEmpty()

    val logDescription: String
        get() = when {
            hasLocalClearKeys -> "clearkey keys=${clearKeys.size}"
            licenseUrl != null -> "${scheme.name.lowercase()} license"
            else -> scheme.name.lowercase()
        }

    override fun toString(): String =
        "PlaybackDrm(scheme=$scheme, keyCount=${clearKeys.size}, " +
            "licenseConfigured=${!licenseUrl.isNullOrBlank()}, " +
            "licenseHeaderNames=${licenseHeaders.keys.sorted()})"
}
