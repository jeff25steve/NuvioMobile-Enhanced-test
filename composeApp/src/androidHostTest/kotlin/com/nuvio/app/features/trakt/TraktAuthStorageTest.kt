package com.nuvio.app.features.trakt

import android.content.Context
import com.nuvio.app.core.storage.ProfileScopedKey
import java.util.Base64
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TraktAuthStorageTest {
    private val testSecretKey: SecretKey = SecretKeySpec(ByteArray(32) { index -> (index + 1).toByte() }, "AES")

    @Before
    fun setUp() {
        TraktAuthStorage.setSecretKeyProviderForTesting { testSecretKey }
        TraktAuthStorage.initialize(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        TraktAuthStorage.setSecretKeyProviderForTesting(null)
    }

    @Test
    fun legacyPlaintextPayloadMigratesToAuthenticatedEncryptedPreferences() {
        val profileId = 1_905_110
        val key = ProfileScopedKey.of("trakt_auth_payload", profileId)
        val preferences = RuntimeEnvironment.getApplication()
            .getSharedPreferences("nuvio_trakt_auth", Context.MODE_PRIVATE)
        val original = preferences.getString(key, null)
        val legacyPayload = """{"accessToken":"legacy-access","refreshToken":"legacy-refresh"}"""

        try {
            TraktAuthStorage.removeProfile(profileId)
            assertTrue(preferences.edit().putString(key, legacyPayload).commit())

            assertEquals(legacyPayload, TraktAuthStorage.loadPayload(profileId))
            assertNotEquals(legacyPayload, preferences.getString(key, null))
            assertEquals(legacyPayload, TraktAuthStorage.loadPayload(profileId))
        } finally {
            val editor = preferences.edit()
            if (original == null) editor.remove(key) else editor.putString(key, original)
            editor.commit()
        }
    }

    @Test
    fun durableOpaqueBindingRejectsOlderRemoteProjectionAcrossIndependentStores() {
        val profileId = 1_905_113
        val context = RuntimeEnvironment.getApplication()
        val authPrefs = context.getSharedPreferences("nuvio_trakt_auth", Context.MODE_PRIVATE)
        val libraryPrefs = context.getSharedPreferences("nuvio_trakt_library", Context.MODE_PRIVATE)
        val authKey = ProfileScopedKey.of("trakt_auth_payload", profileId)
        val libraryKey = ProfileScopedKey.of("trakt_library_payload", profileId)
        val originalAuth = authPrefs.getString(authKey, null)
        val originalLibrary = libraryPrefs.getString(libraryKey, null)
        val json = Json { ignoreUnknownKeys = true }
        val revisions = TraktLibraryReadAccountRevision()
        TraktLibraryStorage.initialize(context)
        val legacy = TraktAuthState(accessToken = "synthetic-access", refreshToken = "synthetic-refresh")
        val replacement = legacy.copy(accessToken = "replacement-access", libraryCacheBinding = "opaque-fixture-new")
        fun storeProjection(binding: String?) {
            // Commit the precise cache payload independently to model either side
            // of a process interruption, not the queueing behavior of apply().
            assertTrue(libraryPrefs.edit().putString(libraryKey, json.encodeToString(
                StoredTraktLibraryPayload(libraryCacheBinding = binding),
            )).commit())
        }
        fun canRestore(): Boolean {
            val auth = json.decodeFromString<TraktAuthState>(checkNotNull(TraktAuthStorage.loadPayload(profileId)))
            val cache = json.decodeFromString<StoredTraktLibraryPayload>(checkNotNull(TraktLibraryStorage.loadPayload(profileId)))
            return cachedTraktLibraryProjectionMatches(
                cache.libraryCacheBinding,
                revisions.stamp(1, auth.libraryCacheBinding).takeIf { auth.isAuthenticated },
            )
        }
        try {
            TraktAuthStorage.savePayload(profileId, json.encodeToString(legacy))
            storeProjection(null)
            assertTrue(canRestore())
            // New authorization persisted, old cache still durable.
            TraktAuthStorage.savePayload(profileId, json.encodeToString(replacement))
            assertFalse(canRestore())
            assertFalse(checkNotNull(authPrefs.getString(authKey, null)).contains("opaque-fixture-new"))
            storeProjection("opaque-fixture-new")
            assertTrue(canRestore())
            // Opposite persisted ordering must not expose the new account's projection
            // under the older protected authorization.
            TraktAuthStorage.savePayload(profileId, json.encodeToString(legacy))
            assertFalse(canRestore())
        } finally {
            authPrefs.edit().apply {
                if (originalAuth == null) remove(authKey) else putString(authKey, originalAuth)
            }.commit()
            libraryPrefs.edit().apply {
                if (originalLibrary == null) remove(libraryKey) else putString(libraryKey, originalLibrary)
            }.commit()
        }
    }

    @Test
    fun encryptedPayloadsRemainProfileScopedAndCanBeRemoved() {
        val first = 1_905_111
        val second = 1_905_112
        val firstKey = ProfileScopedKey.of("trakt_auth_payload", first)
        val secondKey = ProfileScopedKey.of("trakt_auth_payload", second)
        val preferences = RuntimeEnvironment.getApplication()
            .getSharedPreferences("nuvio_trakt_auth", Context.MODE_PRIVATE)
        val originalFirst = preferences.getString(firstKey, null)
        val originalSecond = preferences.getString(secondKey, null)

        try {
            TraktAuthStorage.removeProfile(first)
            TraktAuthStorage.removeProfile(second)
            TraktAuthStorage.savePayload(first, "first-profile-token")
            TraktAuthStorage.savePayload(second, "second-profile-token")

            assertEquals("first-profile-token", TraktAuthStorage.loadPayload(first))
            assertEquals("second-profile-token", TraktAuthStorage.loadPayload(second))
            assertNotEquals("first-profile-token", preferences.getString(firstKey, null))

            TraktAuthStorage.removeProfile(first)
            assertNull(TraktAuthStorage.loadPayload(first))
            assertEquals("second-profile-token", TraktAuthStorage.loadPayload(second))
        } finally {
            val firstEditor = preferences.edit()
            if (originalFirst == null) firstEditor.remove(firstKey) else firstEditor.putString(firstKey, originalFirst)
            firstEditor.commit()
            val secondEditor = preferences.edit()
            if (originalSecond == null) secondEditor.remove(secondKey) else secondEditor.putString(secondKey, originalSecond)
            secondEditor.commit()
        }
    }
}
