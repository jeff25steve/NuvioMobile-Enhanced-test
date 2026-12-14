package com.nuvio.app.features.downloads

import com.nuvio.app.features.servers.ServerStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class ServerStoragePreservationTest {
    @get:Rule
    val storageRule = ServerStorageTestRule()

    @Test
    fun unreadableEncryptedValueIsPreservedForRecovery() {
        val preferences = RuntimeEnvironment.getApplication()
            .getSharedPreferences("nuvio_servers", android.content.Context.MODE_PRIVATE)
        val key = "preservation-regression"
        val ciphertext = "not-valid-base64-or-gcm"
        preferences.edit().putString(key, ciphertext).commit()

        assertEquals(null, ServerStorage.read(key))
        assertEquals(ciphertext, preferences.getString(key, null))
    }

    @Test
    fun validEncryptedValueStillRoundTrips() {
        val key = "round-trip-regression"
        ServerStorage.write(key, "secret-value")

        assertEquals("secret-value", ServerStorage.read(key))
        assertNotNull(RuntimeEnvironment.getApplication()
            .getSharedPreferences("nuvio_servers", android.content.Context.MODE_PRIVATE)
            .getString(key, null))
    }
}
