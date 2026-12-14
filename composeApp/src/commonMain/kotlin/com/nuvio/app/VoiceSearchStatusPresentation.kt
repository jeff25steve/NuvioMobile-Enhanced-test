package com.nuvio.app

import com.nuvio.app.features.voice.VoiceSearchStatusMessage

/** Text hierarchy for the floating voice-search status surface. */
internal data class VoiceSearchStatusContent(
    val primaryText: String,
    val supportingText: String?,
)

/**
 * Keep the recognised query visible while the coordinator moves through local and connected
 * catalogue searches. Errors take precedence, but retain the query as supporting context.
 */
internal fun voiceSearchStatusContent(
    transcript: String,
    phaseMessage: String,
    isError: Boolean,
): VoiceSearchStatusContent {
    val cleanTranscript = transcript.trim()
    val cleanMessage = phaseMessage.trim()
    return when {
        isError -> VoiceSearchStatusContent(
            primaryText = cleanMessage.ifBlank { cleanTranscript },
            supportingText = cleanTranscript.takeIf { it.isNotBlank() && it != cleanMessage },
        )
        cleanTranscript.isNotBlank() -> VoiceSearchStatusContent(
            primaryText = cleanTranscript,
            supportingText = cleanMessage.takeIf { it.isNotBlank() && it != cleanTranscript },
        )
        else -> VoiceSearchStatusContent(
            primaryText = cleanMessage,
            supportingText = null,
        )
    }
}

/** A local/connected lookup miss can recover into the ordinary typed Search tab. */
internal fun voiceSearchStatusOffersTypedSearch(statusMessage: VoiceSearchStatusMessage?): Boolean =
    statusMessage in setOf(
        VoiceSearchStatusMessage.NoLocalMatch,
        VoiceSearchStatusMessage.NoConnectedMatch,
        VoiceSearchStatusMessage.LocalCatalogueReadFailed,
        VoiceSearchStatusMessage.NoCloseMatch,
    )


/**
 * A local catalogue miss is not a recognition failure. Keep the spoken title visible and
 * explain the explicit connected-source recovery path without implying audio leaves the device.
 */
internal fun voiceSearchNoLocalMatchContent(
    transcript: String,
    phaseMessage: String,
    spokenQueryLabel: String,
    recoveryHint: String,
): VoiceSearchStatusContent {
    val supportingParts = buildList {
        if (transcript.isNotBlank() && spokenQueryLabel.isNotBlank()) {
            add(spokenQueryLabel.trim())
        }
        if (recoveryHint.isNotBlank()) {
            add(recoveryHint.trim())
        }
    }
    val supportingText = supportingParts.joinToString(" ").takeIf { it.isNotBlank() }
    return VoiceSearchStatusContent(
        primaryText = phaseMessage.trim(),
        supportingText = supportingText,
    )
}
