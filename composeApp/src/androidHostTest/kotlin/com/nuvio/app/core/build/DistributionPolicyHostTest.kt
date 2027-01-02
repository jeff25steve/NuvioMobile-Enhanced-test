package com.nuvio.app.core.build

import org.junit.Assert.assertEquals
import org.junit.Test

class DistributionPolicyHostTest {
    @Test
    fun selectedHostDistributionHasExactLegacyPolicy() {
        val distribution = checkNotNull(System.getProperty("nuvio.test.androidDistribution"))
        require(distribution == "full" || distribution == "playstore")
        val full = distribution == "full"
        assertEquals(full, AppFeaturePolicy.pluginsEnabled)
        assertEquals(true, AppFeaturePolicy.supportersContributorsPageEnabled)
        assertEquals(full, AppFeaturePolicy.donationActionsEnabled)
        assertEquals(!full, AppFeaturePolicy.donationProgressEnabled)
        assertEquals(!full, AppFeaturePolicy.accountDeletionEnabled)
        assertEquals(false, AppFeaturePolicy.personalMediaAddonCopyEnabled)
        assertEquals(true, AppFeaturePolicy.p2pEnabled)
        assertEquals(true, AppFeaturePolicy.usenetEnabled)
        assertEquals(TrailerPlaybackMode.IN_APP, AppFeaturePolicy.trailerPlaybackMode)
        assertEquals(full, AppFeaturePolicy.youTubeTrailerPlaybackEnabled)
        assertEquals(true, AppFeaturePolicy.heroTrailerPlaybackSupported)
        assertEquals(full, AppFeaturePolicy.inAppUpdaterEnabled)
        assertEquals(full, AppFeaturePolicy.imdbRatingLogoEnabled)
        assertEquals(full, AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled)
        assertEquals(full, AppFeaturePolicy.downloadForegroundServiceEnabled)
        assertEquals(full, AppFeaturePolicy.customServerConnectionsEnabled)
    }
}
