package com.nuvio.app.features.trailer

import com.nuvio.app.core.build.AppFeaturePolicy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertNull

class TrailerDistributionBackendTest {
    @Test
    fun blankResolverInputsRemainUnavailableWithoutExtraction() = runTest {
        for (input in listOf("", " ", "\t\n")) {
            assertNull(TrailerPlaybackResolver.resolveFromYouTubeUrl(input))
            assertNull(TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(input))
        }
    }

    @Test
    fun disabledDistributionDoesNotAttemptResolution() = runTest {
        if (!AppFeaturePolicy.youTubeTrailerPlaybackEnabled) {
            // The Store resolver must return without inspecting or requesting
            // this deliberately invalid input, regardless of call mode.
            val input = "not-a-youtube-url"
            assertNull(TrailerPlaybackResolver.resolveFromYouTubeUrl(input))
            assertNull(TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(input))
        }
    }
}
