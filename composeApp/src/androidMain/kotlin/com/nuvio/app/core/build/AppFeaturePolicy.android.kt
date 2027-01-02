package com.nuvio.app.core.build

import com.nuvio.app.core.build.abi.DistributionPolicyBackend

actual object AppFeaturePolicy {
    actual val pluginsEnabled: Boolean = DistributionPolicyBackend.pluginsEnabled()
    actual val supportersContributorsPageEnabled: Boolean = DistributionPolicyBackend.supportersContributorsPageEnabled()
    actual val donationActionsEnabled: Boolean = DistributionPolicyBackend.donationActionsEnabled()
    actual val donationProgressEnabled: Boolean = DistributionPolicyBackend.donationProgressEnabled()
    actual val accountDeletionEnabled: Boolean = DistributionPolicyBackend.accountDeletionEnabled()
    actual val personalMediaAddonCopyEnabled: Boolean = DistributionPolicyBackend.personalMediaAddonCopyEnabled()
    actual val p2pEnabled: Boolean = DistributionPolicyBackend.p2pEnabled()
    actual val usenetEnabled: Boolean = DistributionPolicyBackend.usenetEnabled()
    actual val trailerPlaybackMode: TrailerPlaybackMode = TrailerPlaybackMode.valueOf(DistributionPolicyBackend.trailerPlaybackMode())
    actual val youTubeTrailerPlaybackEnabled: Boolean = DistributionPolicyBackend.youTubeTrailerPlaybackEnabled()
    actual val heroTrailerPlaybackSupported: Boolean = DistributionPolicyBackend.heroTrailerPlaybackSupported()
    actual val inAppUpdaterEnabled: Boolean = DistributionPolicyBackend.inAppUpdaterEnabled()
    actual val imdbRatingLogoEnabled: Boolean = DistributionPolicyBackend.imdbRatingLogoEnabled()
    actual val mediaPlaybackForegroundServiceEnabled: Boolean = DistributionPolicyBackend.mediaPlaybackForegroundServiceEnabled()
    actual val downloadForegroundServiceEnabled: Boolean = DistributionPolicyBackend.downloadForegroundServiceEnabled()
    actual val customServerConnectionsEnabled: Boolean = DistributionPolicyBackend.customServerConnectionsEnabled()
}
