package com.nuvio.app

import com.nuvio.app.features.audiosync.AudioSyncFallback

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import com.nuvio.app.features.autosync.AutoSyncPreferencesAndroid
import android.os.Bundle
import android.util.Log
import android.os.SystemClock
import android.os.Trace
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent

import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.nuvio.app.core.auth.AuthStorage
import com.nuvio.app.core.network.ServerConfigurationStorage
import com.nuvio.app.core.diagnostics.SentryInitializer
import com.nuvio.app.core.deeplink.handleAppUrl
import com.nuvio.app.core.poster.CustomPosterUrlStorage
import com.nuvio.app.core.storage.PlatformLocalAccountDataCleaner
import com.nuvio.app.core.startup.StartupPreloader
import com.nuvio.app.core.sync.SyncClientIdentityStorage
import com.nuvio.app.core.ui.CardDepthStyleStorage
import com.nuvio.app.core.ui.NuvioSheetBackdrop
import com.nuvio.app.core.ui.NuvioSheetBackdropHost
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.PosterCardStyleStorage
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.addons.AddonStorage
import com.nuvio.app.features.collection.CollectionMobileSettingsStorage
import com.nuvio.app.features.collection.CollectionStorage
import com.nuvio.app.features.debrid.DebridSettingsStorage
import com.nuvio.app.features.discord.DiscordRpcStorage
import com.nuvio.app.features.downloads.DownloadNetworkGuard
import com.nuvio.app.features.downloads.DownloadsLiveStatusPlatform
import com.nuvio.app.features.downloads.DownloadsPlatformDownloader
import com.nuvio.app.features.downloads.DownloadsSettingsStorage
import com.nuvio.app.features.voice.PlatformVoiceSearch
import com.nuvio.app.features.voice.VoiceSearchCoordinator
import com.nuvio.app.features.player.NativeReadAheadMemoryPressure
import com.nuvio.app.features.downloads.DownloadsStorage
import com.nuvio.app.features.downloads.DownloadsStoragePlatform
import com.nuvio.app.features.library.LibraryDisplaySettingsStorage
import com.nuvio.app.features.library.LibraryReleaseScheduleStorage
import com.nuvio.app.features.membership.MemberAssetStorage
import com.nuvio.app.features.calendar.CalendarStorage
import com.nuvio.app.features.library.LibraryStorage
import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.livetv.LiveTvStorage
import com.nuvio.app.features.details.MetaScreenSettingsStorage
import com.nuvio.app.features.details.OmdbEpisodeRatingsStorage
import com.nuvio.app.features.details.OmdbSettingsStorage
import com.nuvio.app.features.details.SeasonViewModeStorage
import com.nuvio.app.features.ratings.UserRatingsStorage
import com.nuvio.app.features.home.HomeCatalogSettingsStorage
import com.nuvio.app.features.mdblist.MdbListSettingsStorage
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsStorage
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.usenet.UsenetPlatform
import com.nuvio.app.features.player.PlayerTrackPreferenceStorage
import com.nuvio.app.features.player.ExternalPlayerPlatform
import com.nuvio.app.features.player.SubtitleFileCache
import com.nuvio.app.features.player.PlayerPictureInPictureManager
import com.nuvio.app.features.p2p.P2pSettingsStorage
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.plugins.PluginStorageBootstrap
import com.nuvio.app.features.plugins.PluginScrapingStorage
import com.nuvio.app.features.cloud.WebDavStorage
import com.nuvio.app.features.profiles.AvatarStorage
import com.nuvio.app.features.profiles.ProfileBiometricAuth
import com.nuvio.app.features.profiles.ProfilePinCacheStorage
import com.nuvio.app.features.profiles.ProfileStorage
import com.nuvio.app.features.search.DiscoverSelectionStorage
import com.nuvio.app.features.search.SearchHistoryStorage
import com.nuvio.app.features.servers.ServerStorage
import com.nuvio.app.features.settings.ProfileTitleFactsStorage
import com.nuvio.app.features.settings.SentrySettingsStorage
import com.nuvio.app.features.settings.AppIconPlatform
import com.nuvio.app.features.settings.ThemeSettingsStorage
import com.nuvio.app.features.trakt.TraktAuthStorage
import com.nuvio.app.features.trakt.TraktCommentsStorage
import com.nuvio.app.features.trakt.TraktLibraryStorage
import com.nuvio.app.features.trakt.TraktSettingsStorage
import com.nuvio.app.features.mdblist.PlatformMdbListAuthPersistence
import com.nuvio.app.features.mdblist.PlatformMdbListSyncStorage
import com.nuvio.app.features.anilist.PlatformAniListAuthPersistence
import com.nuvio.app.features.anilist.PlatformAniListSyncStorage
import com.nuvio.app.features.wetrakr.PlatformWeTrakrAuthPersistence
import com.nuvio.app.features.wetrakr.PlatformWeTrakrSyncStorage
import com.nuvio.app.features.publicmetadb.PlatformPublicMetaDbAuthPersistence
import com.nuvio.app.features.publicmetadb.PlatformPublicMetaDbSyncStorage
import com.nuvio.app.features.simkl.SimklAuthStorage
import com.nuvio.app.features.simkl.SimklSyncStorage
import com.nuvio.app.features.tmdb.TmdbSettingsStorage
import com.nuvio.app.features.updater.AndroidUpdaterBootstrap
import com.nuvio.app.features.watched.WatchedStorage
import com.nuvio.app.features.streams.SmartStreamSettingsStorage
import com.nuvio.app.features.watching.domain.WatchedThresholdStorage
import com.nuvio.app.features.streams.StreamLinkCacheStorage
import com.nuvio.app.features.streams.StreamBadgeSettingsStorage
import com.nuvio.app.features.streams.BingeGroupCacheStorage
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentStorage
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesStorage
import com.nuvio.app.features.watchprogress.ResumePromptStorage
import com.nuvio.app.features.watchprogress.WatchProgressStorage
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private inline fun MainActivity.traceStartupSection(sectionName: String, block: () -> Unit) {
    val debugDiagnosticsEnabled =
        applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val startedAtNanos = if (debugDiagnosticsEnabled) {
        SystemClock.elapsedRealtimeNanos()
    } else {
        0L
    }
    Trace.beginSection(sectionName)
    try {
        block()
    } finally {
        Trace.endSection()
        if (debugDiagnosticsEnabled) {
            val durationMs = (SystemClock.elapsedRealtimeNanos() - startedAtNanos) / 1_000_000L
            Log.d("NuvioPerformance", "$sectionName completed in ${durationMs}ms")
        }
    }
}

open class MainActivity : AppCompatActivity() {
    private val startupScope = MainScope()
    private var contentReady = false
    private var startupStartedAtNanos = 0L
    private var appReadyLogged = false

    override fun onCreate(savedInstanceState: Bundle?) {
        startupStartedAtNanos = if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            SystemClock.elapsedRealtimeNanos()
        } else {
            0L
        }
        installSplashScreen().setKeepOnScreenCondition { !contentReady }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(
                scrim = android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.dark(
                scrim = 0xFF020404.toInt(),
            ),
        )
        traceStartupSection("Nuvio.Startup.preSuper") {
            ThemeSettingsStorage.initialize(applicationContext)
            AppIconPlatform.initialize(applicationContext)
            SentrySettingsStorage.initialize(applicationContext)
            SentryInitializer.start(application)
        }
        super.onCreate(savedInstanceState)
        traceStartupSection("Nuvio.Startup.identityNetwork") {
            AudioSyncFallback.initialize(applicationContext)
            PlatformVoiceSearch.bindActivity(this)
            UsenetPlatform.initialize(applicationContext)
            ProfileBiometricAuth.initialize(this)
            AutoSyncPreferencesAndroid.initialize(applicationContext)
            window.setBackgroundDrawableResource(R.color.nuvio_background)
            SyncClientIdentityStorage.initialize(applicationContext)
            AddonHttpClientProvider.initialize(applicationContext)
            AddonStorage.initialize(applicationContext)
            AuthStorage.initialize(applicationContext)
            ServerConfigurationStorage.initialize(applicationContext)
        }
        traceStartupSection("Nuvio.Startup.coreStorage") {
            LibraryStorage.initialize(applicationContext)
            CalendarStorage.initialize(applicationContext)
            LiveTvStorage.initialize(applicationContext)
            AppFileCache.initialize(applicationContext)
            WatchedStorage.initialize(applicationContext)
            MetaScreenSettingsStorage.initialize(applicationContext)
            com.nuvio.app.features.shuffle.EpisodeShuffleStorage.initialize(applicationContext)
            HomeCatalogSettingsStorage.initialize(applicationContext)
            PlayerSettingsStorage.initialize(applicationContext)
            com.nuvio.app.features.player.seekpreview.SeekPreviewAndroid.initialize(applicationContext)
            PlayerTrackPreferenceStorage.initialize(applicationContext)
            P2pSettingsStorage.initialize(applicationContext)
            P2pStreamingEngine.initialize(applicationContext)
            ExternalPlayerPlatform.initialize(applicationContext)
            SubtitleFileCache.initialize(applicationContext)
        }
        traceStartupSection("Nuvio.Startup.profileMetadata") {
            ProfileStorage.initialize(applicationContext)
            AvatarStorage.initialize(applicationContext)
            ProfilePinCacheStorage.initialize(applicationContext)
            MemberAssetStorage.initialize(applicationContext)
            DiscoverSelectionStorage.initialize(applicationContext)
            SearchHistoryStorage.initialize(applicationContext)
            SeasonViewModeStorage.initialize(applicationContext)
            PosterCardStyleStorage.initialize(applicationContext)
            CustomPosterUrlStorage.initialize(applicationContext)
            CardDepthStyleStorage.initialize(applicationContext)
            DebridSettingsStorage.initialize(applicationContext)
            TmdbSettingsStorage.initialize(applicationContext)
            OmdbEpisodeRatingsStorage.initialize(applicationContext)
            OmdbSettingsStorage.initialize(applicationContext)
            UserRatingsStorage.initialize(applicationContext)
            MdbListSettingsStorage.initialize(applicationContext)
            TraktAuthStorage.initialize(applicationContext)
            TraktCommentsStorage.initialize(applicationContext)
            TraktLibraryStorage.initialize(applicationContext)
            TraktSettingsStorage.initialize(applicationContext)
            PlatformMdbListAuthPersistence.initialize(applicationContext)
            ServerStorage.initialize(applicationContext)
        }
        traceStartupSection("Nuvio.Startup.integrationsDownloads") {
            PlatformMdbListSyncStorage.initialize(applicationContext)
            PlatformAniListAuthPersistence.initialize(applicationContext)
            PlatformAniListSyncStorage.initialize(applicationContext)
            PlatformWeTrakrAuthPersistence.initialize(applicationContext)
            PlatformWeTrakrSyncStorage.initialize(applicationContext)
            PlatformPublicMetaDbAuthPersistence.initialize(applicationContext)
            PlatformPublicMetaDbSyncStorage.initialize(applicationContext)
            DiscordRpcStorage.initialize(applicationContext)
            SimklAuthStorage.initialize(applicationContext)
            SimklSyncStorage.initialize(applicationContext)
            LibraryDisplaySettingsStorage.initialize(applicationContext)
            LibraryReleaseScheduleStorage.initialize(applicationContext)
            ContinueWatchingPreferencesStorage.initialize(applicationContext)
            ResumePromptStorage.initialize(applicationContext)
            ContinueWatchingEnrichmentStorage.initialize(applicationContext)
            EpisodeReleaseNotificationsStorage.initialize(applicationContext)
            WatchProgressStorage.initialize(applicationContext)
            StreamLinkCacheStorage.initialize(applicationContext)
            SmartStreamSettingsStorage.initialize(applicationContext)
            WatchedThresholdStorage.initialize(applicationContext)
            StreamBadgeSettingsStorage.initialize(applicationContext)
            BingeGroupCacheStorage.initialize(applicationContext)
            ProfileTitleFactsStorage.initialize(applicationContext)
            PluginStorageBootstrap.initialize(applicationContext)
            PluginScrapingStorage.initialize(applicationContext)
            WebDavStorage.initialize(applicationContext)
            CollectionMobileSettingsStorage.initialize(applicationContext)
            CollectionStorage.initialize(applicationContext)
            DownloadsStorage.initialize(applicationContext)
            DownloadsStoragePlatform.initialize(applicationContext)
            DownloadsPlatformDownloader.initialize(applicationContext)
            DownloadsLiveStatusPlatform.initialize(applicationContext)
            DownloadsSettingsStorage.initialize(applicationContext)
            DownloadNetworkGuard.initialize(applicationContext)
            AndroidUpdaterBootstrap.initialize(applicationContext)
            PlatformLocalAccountDataCleaner.initialize(applicationContext)
            EpisodeReleaseNotificationPlatform.initialize(applicationContext)
            EpisodeReleaseNotificationPlatform.bindActivity(this)
        }

        if (StartupPreloader.isCriticalReady) {
            showContent()
        } else {
            startupScope.launch {
                StartupPreloader.awaitCriticalReady()
                if (!isFinishing && !isDestroyed) showContent()
            }
        }
    }

    private fun showContent() {
        handleIncomingAppIntent(intent)
        setContent {
            val appReady = remember { mutableStateOf(false) }
            ReportDrawnWhen { appReady.value }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                StartupPreloader.startPostFrameWarmup()
            }
            val sheetBackdropSource = rememberNuvioBackdrop()
            val sheetBackdrop = remember(sheetBackdropSource) { NuvioSheetBackdrop(sheetBackdropSource) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        testTagsAsResourceId = true
                        if (appReady.value) {
                            testTag = "nuvio_startup_ready"
                        }
                    },
            ) {
                NuvioSheetBackdropHost(sheetBackdrop = sheetBackdrop) {
                    App(onAppReady = { ready ->
                        appReady.value = ready
                        if (ready && !appReadyLogged &&
                            applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
                        ) {
                            appReadyLogged = true
                            val elapsedMs =
                                (SystemClock.elapsedRealtimeNanos() - startupStartedAtNanos) / 1_000_000L
                            Log.d("NuvioPerformance", "Home usable after ${elapsedMs}ms from Activity.onCreate")
                        }
                    })
                }
            }
        }
        contentReady = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (contentReady) handleIncomingAppIntent(intent)
    }

    override fun onUserLeaveHint() {
        VoiceSearchCoordinator.cancel()
        super.onUserLeaveHint()
        PlayerPictureInPictureManager.onUserLeaveHint(this)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PlayerPictureInPictureManager.onPictureInPictureModeChanged(this, isInPictureInPictureMode)
    }

    override fun onStart() {
        super.onStart()
        NativeReadAheadMemoryPressure.onAppForegrounded()
        UsenetPlatform.onAppForegrounded()
    }

    override fun onStop() {
        UsenetPlatform.onAppBackgrounded()
        // Android may move the Activity to STOPPED while its runtime permission sheet is
        // visible. Preserve only that pending permission session; otherwise stop capture.
        if (PlatformVoiceSearch.shouldCancelOnActivityStop()) {
            VoiceSearchCoordinator.cancel()
        }
        super.onStop()
    }

    override fun onDestroy() {
        startupScope.cancel()
        PlatformVoiceSearch.unbindActivity(this)
        EpisodeReleaseNotificationPlatform.unbindActivity(this)
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        if (PlatformVoiceSearch.handlePermissionResult(requestCode, grantResults)) {
            return
        }
        if (EpisodeReleaseNotificationPlatform.handlePermissionRequestResult(this, requestCode, grantResults)) {
            return
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    private fun handleIncomingAppIntent(intent: Intent?) {
        val appUrl = (intent?.dataString ?: intent?.getStringExtra(LinkActivity.EXTRA_LINK))?.trim().orEmpty()
        if (appUrl.isBlank()) return
        handleAppUrl(appUrl)
    }
}
