package com.nuvio.app.features.player

/**
 * libmpv's `demuxer-lavf-o` value for ClearKey `kid:key,kid:key` pairs (hex).
 * FFmpeg's DASH demuxer reads `cenc_decryption_keys`; the MP4 demuxer reads
 * `decryption_keys`. ClearKey HLS is rejected before this helper is called: the pinned
 * iOS FFmpeg n8.1.2 HLS parser truncates SAMPLE-AES-CTR to SAMPLE-AES, and Android Media3
 * does not document local ClearKey HLS support.
 *
 * A single pair is also given as the one-key `cenc_decryption_key` / `decryption_key`,
 * the only form older FFmpeg builds (before the per-KID dictionaries, e.g. desktop runtimes)
 * understand. Several pairs are not: one key applied to every track would turn the other
 * tracks into noise. FFmpeg leaves the options it does not know unused, so both forms can
 * always be passed.
 */
internal fun clearKeyLavfOptions(clearKeys: String): String {
    val pairs = clearKeys.split(',')
    val keys = pairs.joinToString(":") { it.replace(':', '=') }
    // %n% quoting keeps FFmpeg's separators inside one mpv key-value entry.
    fun quoted(value: String) = "%${value.length}%$value"
    val singleKey = pairs.singleOrNull()?.substringAfter(':')
        ?.let { key -> ",cenc_decryption_key=$key,decryption_key=$key" }
        .orEmpty()
    return "cenc_decryption_keys=${quoted(keys)},decryption_keys=${quoted(keys)}$singleKey"
}

/**
 * Preserve Nuvio's existing protocol whitelist when adding or clearing ClearKey options.
 * `demuxer-lavf-o` is one option dictionary, so replacing it with only the key entries would
 * silently remove the HTTP/TLS protocols required by normal playback.
 */
internal fun playbackLavfOptions(clearKeys: String?): String {
    val protocolWhitelist = "protocol_whitelist=[file,crypto,data,http,https,tcp,tls]"
    return clearKeys?.takeIf(String::isNotBlank)
        ?.let { "$protocolWhitelist,${clearKeyLavfOptions(it)}" }
        ?: protocolWhitelist
}
