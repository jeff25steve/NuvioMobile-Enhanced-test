package com.nuvio.app.features.updater

import android.app.Application
import android.content.Context
import com.nuvio.app.core.build.AppFeaturePolicy
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdaterDistributionBackendTest {
    @Test
    fun bothDistributionsRetainLocalWhatsNewCacheAndExactSupportPolicy() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("nuvio_updater", Context.MODE_PRIVATE)
        val previous = preferences.getString("whats_new_cache", null)
        AndroidUpdaterBootstrap.initialize(context)
        try {
            assertEquals(AppFeaturePolicy.inAppUpdaterEnabled, AppUpdaterPlatform.isSupported)
            AppUpdaterPlatform.setWhatsNewCache("fixture-whats-new")
            assertEquals("fixture-whats-new", AppUpdaterPlatform.getWhatsNewCache())
            assertEquals("fixture-whats-new", preferences.getString("whats_new_cache", null))
            AppUpdaterPlatform.setWhatsNewCache(null)
            assertNull(AppUpdaterPlatform.getWhatsNewCache())
            assertFalse(preferences.contains("whats_new_cache"))
        } finally {
            AppUpdaterPlatform.setWhatsNewCache(previous)
        }
    }

    @Test
    fun disabledStoreCannotDownloadInstallOrDeleteAnApk() = runTest {
        if (AppFeaturePolicy.inAppUpdaterEnabled) return@runTest
        val context = RuntimeEnvironment.getApplication()
        AndroidUpdaterBootstrap.initialize(context)
        assertFalse(AppUpdaterPlatform.isSupported)
        assertFalse(AppUpdaterPlatform.isDebugBuild)
        assertFalse(AppUpdaterPlatform.canRequestPackageInstalls())
        assertTrue(AppUpdaterPlatform.getSupportedAbis().isEmpty())
        assertNull(AppUpdaterPlatform.getIgnoredTag())
        assertNull(AppUpdaterPlatform.getUpdateChannel())
        val file = File.createTempFile("updater-fixture-", ".apk", context.cacheDir)
        try {
            AppUpdaterPlatform.deleteDownloadedApk(file.path)
            assertTrue(file.exists())
            var progressCalled = false
            // Deliberately malformed URL; no real outbound connection in either role.
            val download = AppUpdaterPlatform.downloadApk("not-a-url", "fixture.apk") { _, _ ->
                progressCalled = true
            }
            assertTrue(download.isFailure)
            assertFalse(progressCalled)
            assertTrue(AppUpdaterPlatform.installDownloadedApk(file.path).isFailure)
            assertTrue(file.exists())
        } finally {
            file.delete()
        }
    }
}
