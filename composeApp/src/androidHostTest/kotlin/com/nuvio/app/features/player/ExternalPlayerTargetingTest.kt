package com.nuvio.app.features.player

import android.app.Application
import android.content.Intent
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ExternalPlayerTargetingTest {
    @Before
    fun initialize() {
        ExternalPlayerPlatform.initialize(RuntimeEnvironment.getApplication())
    }

    @Test
    fun unknownSavedPlayerIdDoesNotSilentlyFallBackToSystemResolver() {
        val result = ExternalPlayerPlatform.buildIntent(
            request = ExternalPlayerPlaybackRequest(
                sourceUrl = "https://example.com/movie.mp4",
                title = "Movie",
            ),
            playerId = "unknown-player",
        )

        assertIs<ExternalPlayerIntentResult.Failed>(result)
    }

    @Test
    fun explicitSystemPlayerSelectionKeepsImplicitResolverIntent() {
        val result = ExternalPlayerPlatform.buildIntent(
            request = ExternalPlayerPlaybackRequest(
                sourceUrl = "https://example.com/movie.mp4",
                title = "Movie",
            ),
            playerId = "android_system",
        )

        val success = assertIs<ExternalPlayerIntentResult.Success>(result)
        val intent = assertIs<Intent>(success.intent)
        assertNull(intent.getPackage())
    }
}
