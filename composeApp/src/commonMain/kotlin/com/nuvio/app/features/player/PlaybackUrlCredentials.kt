package com.nuvio.app.features.player

import kotlin.io.encoding.Base64

internal data class PlaybackUrlWithCredentials(
    val url: String,
    val headers: Map<String, String>,
)

/**
 * Moves HTTP(S) URL userinfo to an Authorization header so credentials are not
 * embedded in the URL passed to the native player or included in URL diagnostics.
 *
 * Existing explicit Authorization headers take precedence. Invalid userinfo is
 * left untouched to preserve the original playback behavior rather than sending
 * a malformed Basic credential.
 */
internal fun moveUrlCredentialsToHeader(
    url: String,
    headers: Map<String, String>,
): PlaybackUrlWithCredentials {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd <= 0) return PlaybackUrlWithCredentials(url, headers)

    val scheme = url.substring(0, schemeEnd).lowercase()
    if (scheme != "http" && scheme != "https") return PlaybackUrlWithCredentials(url, headers)

    val authorityStart = schemeEnd + 3
    val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        .let { if (it < 0) url.length else it }
    val authority = url.substring(authorityStart, authorityEnd)
    val at = authority.lastIndexOf('@')
    if (at < 0) return PlaybackUrlWithCredentials(url, headers)

    val userInfo = authority.substring(0, at)
    val strippedUrl = url.substring(0, authorityStart) +
        authority.substring(at + 1) +
        url.substring(authorityEnd)

    if (headers.keys.any { it.equals("Authorization", ignoreCase = true) }) {
        return PlaybackUrlWithCredentials(strippedUrl, headers)
    }

    val rawUser = userInfo.substringBefore(':')
    val rawPassword = userInfo.substringAfter(':', "")
    val user = percentDecode(rawUser) ?: return PlaybackUrlWithCredentials(url, headers)
    val password = percentDecode(rawPassword) ?: return PlaybackUrlWithCredentials(url, headers)

    // RFC 7617 reserves the first colon as the user/password separator and
    // disallows control characters in either credential component.
    if (':' in user || user.any(::isControlCharacter) || password.any(::isControlCharacter)) {
        return PlaybackUrlWithCredentials(url, headers)
    }

    val token = Base64.encode("$user:$password".encodeToByteArray())
    return PlaybackUrlWithCredentials(
        url = strippedUrl,
        headers = headers + ("Authorization" to "Basic $token"),
    )
}

private fun percentDecode(value: String): String? {
    if ('%' !in value) return value

    val bytes = ArrayList<Byte>(value.length)
    var index = 0
    while (index < value.length) {
        val character = value[index]
        if (character == '%') {
            if (index + 2 >= value.length) return null
            val hex = value.substring(index + 1, index + 3).toIntOrNull(16) ?: return null
            bytes.add(hex.toByte())
            index += 3
        } else {
            character.toString().encodeToByteArray().forEach(bytes::add)
            index++
        }
    }

    return runCatching {
        bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
    }.getOrNull()
}

private fun isControlCharacter(character: Char): Boolean =
    character.code < 0x20 || character.code == 0x7f
