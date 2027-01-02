package com.nuvio.app.features.plugins

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.nuvio.app.core.build.AppFeaturePolicy
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PluginStorageBootstrapTest {
    @Test
    fun selectedRoleOnlyTouchesExistingStorageWhenPluginsAreSupported() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            val preferenceRequests = mutableListOf<Pair<String, Int>>()
            var fileDirectoryRequests = 0

            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                preferenceRequests += name to mode
                return super.getSharedPreferences(name, mode)
            }

            override fun getFilesDir(): File {
                fileDirectoryRequests++
                return super.getFilesDir()
            }
        }
        PluginStorageBootstrap.initialize(context)
        val full = AppFeaturePolicy.pluginsEnabled
        assertEquals(
            if (full) listOf("nuvio_plugins" to Context.MODE_PRIVATE) else emptyList(),
            context.preferenceRequests,
        )
        assertEquals(if (full) 1 else 0, context.fileDirectoryRequests)
    }
}
