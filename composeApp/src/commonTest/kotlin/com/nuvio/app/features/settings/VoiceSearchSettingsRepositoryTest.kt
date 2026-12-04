package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceSearchSettingsRepositoryTest {
    @Test
    fun artworkAndTitlePresentationDefaultsEnabledForExistingUsers() {
        assertTrue(VoiceSearchSettingsState().artworkAndTitleEnabled)
    }

    @Test
    fun connectedSourceSearchDefaultsOffAndRequiresDisclosure() {
        val defaults = VoiceSearchSettingsState()

        assertFalse(defaults.connectedSourcesEnabled)
        assertFalse(defaults.connectedSourcesDisclosureAcknowledged)
        assertFalse(defaults.canUseConnectedSources)
    }

    @Test
    fun connectedSourcesAreUsableOnlyAfterEnablementAndDisclosure() {
        assertFalse(
            VoiceSearchSettingsState(
                connectedSourcesEnabled = true,
                connectedSourcesDisclosureAcknowledged = false,
            ).canUseConnectedSources,
        )
        assertFalse(
            VoiceSearchSettingsState(
                connectedSourcesEnabled = false,
                connectedSourcesDisclosureAcknowledged = true,
            ).canUseConnectedSources,
        )
        assertTrue(
            VoiceSearchSettingsState(
                connectedSourcesEnabled = true,
                connectedSourcesDisclosureAcknowledged = true,
            ).canUseConnectedSources,
        )
    }
}
