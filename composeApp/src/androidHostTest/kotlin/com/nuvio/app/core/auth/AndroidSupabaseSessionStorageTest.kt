package com.nuvio.app.core.auth

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import java.security.KeyStore
import javax.crypto.BadPaddingException
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Host regression coverage of the real framework AndroidKeyStore provider
 * backed by Robolectric's software keystore2. No replacement key or cipher.
 * Device hardware-backed security remains a separate Android device test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AndroidSupabaseSessionStorageTest {
    private lateinit var preferences: SharedPreferences
    private lateinit var isolatedKeyStore: KeyStore
    private val storage = AndroidSupabaseSessionStorage

    @Before
    fun initializeSyntheticApplication() {
        val context = RuntimeEnvironment.getApplication()
        storage.initialize(context)
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        assertTrue(preferences.edit().clear().commit())
        // Robolectric's SDK34 provider is sandbox-local, with no device key material.
        isolatedKeyStore = keyStore()
        isolatedKeyStore.deleteEntry(KEY_ALIAS)
        assertFalse(isolatedKeyStore.containsAlias(KEY_ALIAS))
    }

    @After
    fun clearSyntheticStorageAndKey() {
        try {
            if (::preferences.isInitialized) {
                assertTrue(preferences.edit().clear().commit())
            }
        } finally {
            if (::isolatedKeyStore.isInitialized) {
                isolatedKeyStore.deleteEntry(KEY_ALIAS)
                assertFalse(isolatedKeyStore.containsAlias(KEY_ALIAS))
            }
        }
    }

    @Test
    fun roundTripUsesNonExportableKeyAndRandomizedIv() = runBlocking {
        assertNull(storage.readEncrypted(KEY))
        storage.writeEncrypted(KEY, VALUE)
        val first = record(KEY)
        val firstParts = first.split(':', limit = 3)
        assertEquals(3, firstParts.size)
        assertEquals("v1", firstParts[0])
        assertEquals(12, Base64.decode(firstParts[1], Base64.NO_WRAP).size)
        assertFalse(first.contains(VALUE))
        assertEquals(VALUE, storage.readEncrypted(KEY))
        val key = checkNotNull(keyStore().getKey(KEY_ALIAS, null))
        assertTrue(key is SecretKey)
        assertNull(key.encoded)

        storage.writeEncrypted(KEY, VALUE)
        val second = record(KEY).split(':', limit = 3)
        assertEquals(12, Base64.decode(second[1], Base64.NO_WRAP).size)
        assertNotEquals(firstParts[1], second[1])
        assertEquals(VALUE, storage.readEncrypted(KEY))
    }

    @Test
    fun ciphertextCannotBeMovedToAnotherStorageKey() = runBlocking {
        storage.writeEncrypted(KEY, VALUE)
        val first = record(KEY)
        assertTrue(preferences.edit().putString(OTHER_KEY, first).commit())
        assertFailsWith<BadPaddingException> { storage.readEncrypted(OTHER_KEY) }
        assertEquals(first, record(OTHER_KEY))
        assertEquals(VALUE, storage.readEncrypted(KEY))
    }

    @Test
    fun corruptedAuthenticationTagFailsClosed() = runBlocking {
        storage.writeEncrypted(KEY, VALUE)
        val parts = record(KEY).split(':', limit = 3).toMutableList()
        val ciphertext = Base64.decode(parts[2], Base64.NO_WRAP)
        ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 1).toByte()
        parts[2] = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        val corrupted = parts.joinToString(":")
        assertTrue(preferences.edit().putString(KEY, corrupted).commit())
        assertFailsWith<BadPaddingException> { storage.readEncrypted(KEY) }
        assertEquals(corrupted, record(KEY))
    }

    @Test
    fun missingKeystoreKeyDoesNotRecoverOldCiphertext() = runBlocking {
        storage.writeEncrypted(KEY, VALUE)
        val encrypted = record(KEY)
        val store = keyStore()
        store.deleteEntry(KEY_ALIAS)
        assertFalse(store.containsAlias(KEY_ALIAS))
        assertFailsWith<IllegalStateException> { storage.readEncrypted(KEY) }
        assertEquals(encrypted, record(KEY))
        assertFalse(keyStore().containsAlias(KEY_ALIAS))
    }

    private fun record(key: String): String = checkNotNull(preferences.getString(key, null))

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private companion object {
        const val PREFERENCES = "nuvio_secure_supabase_sessions"
        const val KEY_ALIAS = "com.nuvio.media.supabase.session.v1"
        const val KEY = "synthetic-session-one"
        const val OTHER_KEY = "synthetic-session-two"
        const val VALUE = "synthetic-session-test-value"
    }
}
