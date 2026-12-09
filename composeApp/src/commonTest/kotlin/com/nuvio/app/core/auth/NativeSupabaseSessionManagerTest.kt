package com.nuvio.app.core.auth

import io.github.jan.supabase.auth.exception.NoSessionFoundException
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
// Supabase Kotlin 3.9.0 exposes UserSession.expiresAt as kotlin.time.Instant.
import kotlin.time.Instant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NativeSupabaseSessionManagerTest {

    @Test
    fun missingSessionUsesExpectedSignedOutState() = runTest {
        val manager = NativeSupabaseSessionManager(
            supabaseUrl = "https://project.example",
            storage = FakeSupabaseSessionStorage(),
        )

        assertFailsWith<NoSessionFoundException> { manager.loadSession() }
    }

    @Test
    fun scopedLegacySessionMigratesOnlyAfterEncryptedCopyIsVerified() = runTest {
        val storage = FakeSupabaseSessionStorage()
        val expected = testSession("scoped")
        val key = NativeSupabaseSessionManager.storageKeyFor(URL)
        val serialized = NativeSupabaseSessionManager.sessionJson.encodeToString(expected)
        storage.legacyValues[key] = serialized
        val manager = NativeSupabaseSessionManager(URL, storage)

        val restored = manager.loadSession()

        assertEquals(expected, restored)
        assertEquals(serialized, storage.encryptedValues[key])
        assertNull(storage.legacyValues[key])
        assertEquals(
            NativeSupabaseSessionManager.LEGACY_MIGRATION_MARKER,
            storage.encryptedValues[NativeSupabaseSessionManager.LEGACY_MIGRATION_KEY],
        )
    }

    @Test
    fun unscopedLegacySessionMigratesOnceToTheActiveBackend() = runTest {
        val storage = FakeSupabaseSessionStorage()
        val expected = testSession("unscoped")
        storage.legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY] =
            NativeSupabaseSessionManager.sessionJson.encodeToString(expected)
        val first = NativeSupabaseSessionManager(URL, storage)
        val second = NativeSupabaseSessionManager("https://other.example", storage)

        assertEquals(expected, first.loadSession())
        assertNull(storage.legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY])
        assertFailsWith<NoSessionFoundException> { second.loadSession() }
    }

    @Test
    fun concurrentBackendManagersCannotBothClaimTheUnscopedLegacySession() = runTest {
        val storage = FakeSupabaseSessionStorage(trackConcurrency = true).apply {
            legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY] =
                NativeSupabaseSessionManager.sessionJson.encodeToString(testSession("unscoped"))
        }
        val first = NativeSupabaseSessionManager(URL, storage)
        val second = NativeSupabaseSessionManager("https://other.example", storage)

        val results = coroutineScope {
            val firstLoad = async { runCatching { first.loadSession() } }
            val secondLoad = async { runCatching { second.loadSession() } }
            listOf(firstLoad.await(), secondLoad.await())
        }

        assertEquals(1, results.count { it.isSuccess })
        assertEquals(1, results.count { it.exceptionOrNull() is NoSessionFoundException })
        assertEquals(testSession("unscoped"), results.single { it.isSuccess }.getOrNull())
        assertEquals(1, storage.maximumConcurrentOperations)
    }

    @Test
    fun consumedUnscopedLegacyIsCleanedWithoutBeingRestored() = runTest {
        val storage = FakeSupabaseSessionStorage().apply {
            encryptedValues[NativeSupabaseSessionManager.LEGACY_MIGRATION_KEY] =
                NativeSupabaseSessionManager.LEGACY_MIGRATION_MARKER
            legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY] =
                NativeSupabaseSessionManager.sessionJson.encodeToString(testSession("stale"))
        }
        val manager = NativeSupabaseSessionManager(URL, storage)

        assertFailsWith<NoSessionFoundException> { manager.loadSession() }
        assertNull(storage.legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY])
    }

    @Test
    fun failedMigrationKeepsLegacySessionIntact() = runTest {
        val storage = FakeSupabaseSessionStorage().apply {
            legacyValues[NativeSupabaseSessionManager.storageKeyFor(URL)] =
                NativeSupabaseSessionManager.sessionJson.encodeToString(testSession("legacy"))
            failEncryptedWrites = true
        }
        val manager = NativeSupabaseSessionManager(URL, storage)

        assertFailsWith<IllegalStateException> { manager.loadSession() }
        assertNotNull(storage.legacyValues[NativeSupabaseSessionManager.storageKeyFor(URL)])
        assertNull(storage.encryptedValues[NativeSupabaseSessionManager.storageKeyFor(URL)])
    }

    @Test
    fun corruptEncryptedSessionNeverFallsBackToLegacyCopy() = runTest {
        val key = NativeSupabaseSessionManager.storageKeyFor(URL)
        val storage = FakeSupabaseSessionStorage().apply {
            encryptedValues[key] = "{corrupt"
            legacyValues[key] = NativeSupabaseSessionManager.sessionJson.encodeToString(testSession("legacy"))
        }
        val manager = NativeSupabaseSessionManager(URL, storage)

        assertFailsWith<SerializationException> { manager.loadSession() }
        assertNotNull(storage.legacyValues[key])
    }

    @Test
    fun deleteWritesTombstoneAndMigrationMarkerBeforeRemovingLegacyValues() = runTest {
        val key = NativeSupabaseSessionManager.storageKeyFor(URL)
        val storage = FakeSupabaseSessionStorage().apply {
            legacyValues[key] = NativeSupabaseSessionManager.sessionJson.encodeToString(testSession("scoped"))
            legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY] =
                NativeSupabaseSessionManager.sessionJson.encodeToString(testSession("unscoped"))
            failLegacyDelete = true
        }
        val manager = NativeSupabaseSessionManager(URL, storage)

        assertFailsWith<IllegalStateException> { manager.deleteSession() }
        assertEquals(NativeSupabaseSessionManager.DELETED_SESSION_MARKER, storage.encryptedValues[key])
        assertEquals(
            NativeSupabaseSessionManager.LEGACY_MIGRATION_MARKER,
            storage.encryptedValues[NativeSupabaseSessionManager.LEGACY_MIGRATION_KEY],
        )
        assertNotNull(storage.legacyValues[key])
        assertNotNull(storage.legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY])

        storage.failLegacyDelete = false
        assertFailsWith<NoSessionFoundException> { manager.loadSession() }
        assertNull(storage.legacyValues[key])
        assertNull(storage.legacyValues[NativeSupabaseSessionManager.LEGACY_UNSCOPED_SESSION_KEY])
    }

    @Test
    fun newLoginCanReplaceSignedOutTombstone() = runTest {
        val manager = NativeSupabaseSessionManager(URL, FakeSupabaseSessionStorage())
        manager.deleteSession()

        val expected = testSession("new-login")
        manager.saveSession(expected)

        assertEquals(expected, manager.loadSession())
    }

    @Test
    fun storageKeyMatchesSupabaseUrlScopedLegacyKey() {
        assertEquals(
            "sb-https:--project-example-session",
            NativeSupabaseSessionManager.storageKeyFor("https://project.example/"),
        )
    }

    @Test
    fun backendUrlsUseSeparateEncryptedSessionKeys() = runTest {
        val storage = FakeSupabaseSessionStorage()
        val first = NativeSupabaseSessionManager("https://one.example/", storage)
        val second = NativeSupabaseSessionManager("https://two.example/", storage)
        val firstSession = testSession("first")
        val secondSession = testSession("second")

        first.saveSession(firstSession)
        second.saveSession(secondSession)

        assertEquals(firstSession, first.loadSession())
        assertEquals(secondSession, second.loadSession())
        assertEquals(
            NativeSupabaseSessionManager.LEGACY_MIGRATION_MARKER,
            storage.encryptedValues[NativeSupabaseSessionManager.LEGACY_MIGRATION_KEY],
        )
    }

    @Test
    fun storageOperationsAreSerializedAcrossConcurrentAuthCallbacks() = runTest {
        val storage = FakeSupabaseSessionStorage(trackConcurrency = true)
        val manager = NativeSupabaseSessionManager(URL, storage)

        coroutineScope {
            repeat(8) { index ->
                launch { manager.saveSession(testSession("token-$index")) }
            }
            launch { manager.deleteSession() }
        }

        assertEquals(1, storage.maximumConcurrentOperations)
    }

    private fun testSession(token: String) = UserSession(
        accessToken = "access-$token",
        refreshToken = "refresh-$token",
        expiresIn = 3600,
        tokenType = "bearer",
        expiresAt = Instant.fromEpochMilliseconds(1_900_000_000_000),
    )

    private class FakeSupabaseSessionStorage(
        private val trackConcurrency: Boolean = false,
    ) : SupabaseSessionStorage {
        val encryptedValues = mutableMapOf<String, String>()
        val legacyValues = mutableMapOf<String, String>()
        var failEncryptedWrites = false
        var failLegacyDelete = false
        var maximumConcurrentOperations = 0
            private set
        private var activeOperations = 0

        private suspend fun enterOperation() {
            if (!trackConcurrency) return
            activeOperations++
            maximumConcurrentOperations = maxOf(maximumConcurrentOperations, activeOperations)
            delay(1)
        }

        private fun leaveOperation() {
            if (trackConcurrency) activeOperations--
        }

        override suspend fun readEncrypted(key: String): String? {
            enterOperation()
            return try {
                encryptedValues[key]
            } finally {
                leaveOperation()
            }
        }

        override suspend fun writeEncrypted(key: String, value: String) {
            enterOperation()
            try {
                check(!failEncryptedWrites) { "simulated secure-storage write failure" }
                encryptedValues[key] = value
            } finally {
                leaveOperation()
            }
        }

        override suspend fun readLegacy(key: String): String? {
            enterOperation()
            return try {
                legacyValues[key]
            } finally {
                leaveOperation()
            }
        }

        override suspend fun deleteLegacy(key: String) {
            enterOperation()
            try {
                check(!failLegacyDelete) { "simulated legacy cleanup failure" }
                legacyValues.remove(key)
            } finally {
                leaveOperation()
            }
        }
    }

    private companion object {
        const val URL = "https://project.example"
    }
}
