package com.nuvio.app.core.auth

import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.exception.NoSessionFoundException
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * Persists Supabase sessions in Android Keystore-backed encrypted preferences or iOS Keychain.
 *
 * The current URL-scoped multiplatform-settings key and the older unscoped "session" key are
 * migrated lazily. Plaintext is removed only after the encrypted copy is written and verified.
 * A single encrypted migration marker prevents an interrupted old-key cleanup from migrating
 * the same unscoped session into a different backend account.
 */
internal class NativeSupabaseSessionManager(
    supabaseUrl: String,
    private val storage: SupabaseSessionStorage = createNativeSupabaseSessionStorage(),
) : SessionManager {

    private val storageKey = storageKeyFor(supabaseUrl)
    // All clients share the migration marker and legacy unscoped key. A process-wide lock keeps
    // two backend clients from concurrently claiming the same legacy session during a switch.
    private val mutex = storageOperationsMutex

    override suspend fun saveSession(session: UserSession) = mutex.withLock {
        val serialized = sessionJson.encodeToString(session)
        storage.writeEncrypted(storageKey, serialized)
        markLegacyMigrationConsumed()
        storage.deleteLegacy(storageKey)
        storage.deleteLegacy(LEGACY_UNSCOPED_SESSION_KEY)
    }

    override suspend fun loadSession(): UserSession = mutex.withLock {
        val encrypted = storage.readEncrypted(storageKey)
        if (encrypted != null) {
            if (encrypted == DELETED_SESSION_MARKER) {
                markLegacyMigrationConsumed()
                storage.deleteLegacy(storageKey)
                storage.deleteLegacy(LEGACY_UNSCOPED_SESSION_KEY)
                throw NoSessionFoundException()
            }

            val restored = sessionJson.decodeFromString<UserSession>(encrypted)
            markLegacyMigrationConsumed()
            // Retry cleanup if a previous save/migration was interrupted after secure persistence.
            storage.deleteLegacy(storageKey)
            storage.deleteLegacy(LEGACY_UNSCOPED_SESSION_KEY)
            return@withLock restored
        }

        val scopedLegacy = storage.readLegacy(storageKey)
        val legacy = scopedLegacy ?: readUnscopedLegacyIfAvailable()
        if (legacy == null) {
            markLegacyMigrationConsumed()
            // A consumed unscoped key may remain if a prior cleanup was interrupted.
            storage.deleteLegacy(storageKey)
            storage.deleteLegacy(LEGACY_UNSCOPED_SESSION_KEY)
            throw NoSessionFoundException()
        }

        val migratedSession = sessionJson.decodeFromString<UserSession>(legacy)
        storage.writeEncrypted(storageKey, legacy)
        val encryptedCopy = storage.readEncrypted(storageKey)
            ?: error("Secure Supabase session migration did not persist a value")
        check(encryptedCopy != DELETED_SESSION_MARKER) {
            "Secure Supabase session migration was replaced before verification"
        }
        val verifiedSession = sessionJson.decodeFromString<UserSession>(encryptedCopy)
        check(verifiedSession == migratedSession) {
            "Secure Supabase session migration failed verification"
        }

        // Persist the global marker before deleting either legacy key. If cleanup is interrupted,
        // another backend cannot claim the old unscoped session.
        markLegacyMigrationConsumed()
        storage.deleteLegacy(storageKey)
        storage.deleteLegacy(LEGACY_UNSCOPED_SESSION_KEY)
        verifiedSession
    }

    override suspend fun deleteSession() = mutex.withLock {
        // Persist the tombstone first. If legacy cleanup is interrupted, the next load must never
        // restore the old refresh token.
        storage.writeEncrypted(storageKey, DELETED_SESSION_MARKER)
        markLegacyMigrationConsumed()
        storage.deleteLegacy(storageKey)
        storage.deleteLegacy(LEGACY_UNSCOPED_SESSION_KEY)
    }

    private suspend fun readUnscopedLegacyIfAvailable(): String? =
        when (val marker = storage.readEncrypted(LEGACY_MIGRATION_KEY)) {
            null -> storage.readLegacy(LEGACY_UNSCOPED_SESSION_KEY)
            LEGACY_MIGRATION_MARKER -> null
            else -> error("Corrupt Supabase legacy-session migration marker")
        }

    private suspend fun markLegacyMigrationConsumed() {
        when (val marker = storage.readEncrypted(LEGACY_MIGRATION_KEY)) {
            null -> storage.writeEncrypted(LEGACY_MIGRATION_KEY, LEGACY_MIGRATION_MARKER)
            LEGACY_MIGRATION_MARKER -> Unit
            else -> error("Corrupt Supabase legacy-session migration marker")
        }
    }

    internal companion object {
        private val storageOperationsMutex = Mutex()

        const val DELETED_SESSION_MARKER = "nuvio:supabase-session-deleted:v1"
        const val LEGACY_UNSCOPED_SESSION_KEY = "session"
        const val LEGACY_MIGRATION_KEY = "nuvio:supabase-session-legacy-migration:v1"
        const val LEGACY_MIGRATION_MARKER = "nuvio:supabase-session-legacy-migrated:v1"

        val sessionJson = Json {
            // Supabase explicitly requires defaults to be encoded when persisting UserSession.
            encodeDefaults = true
        }

        fun storageKeyFor(supabaseUrl: String): String {
            val normalizedUrl = supabaseUrl.removeSuffix("/")
            require(normalizedUrl.isNotBlank()) { "Supabase URL must not be blank" }
            // Matches Supabase 3.9.0 SettingsSessionManager's URL-scoped legacy key exactly.
            return "sb-${normalizedUrl.replace('/', '-').replace('.', '-')}-session"
        }
    }
}
