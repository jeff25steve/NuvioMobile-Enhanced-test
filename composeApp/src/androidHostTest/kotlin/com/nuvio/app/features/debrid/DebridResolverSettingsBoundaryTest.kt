package com.nuvio.app.features.debrid

import android.app.Application
import android.content.Context
import com.nuvio.app.core.auth.AuthSessionOperationGate
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Real profile/storage/Cloud publication; isolated auth reset gate, no SDK session or I/O. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DebridResolverSettingsBoundaryTest {
    private val authGate = AuthSessionOperationGate()

    @BeforeTest
    fun initialize() {
        ProfileRepository.clearInMemory()
        clearStorage()
        DebridSettingsRepository.onProfileChanged()
        // The real selection reload starts many unrelated repositories. Admit only
        // the local ready-settings owner through the existing private gate here.
        selectCurrentProfile()
        DebridSettingsRepository.setTorboxApiKey("synthetic-A")
        DebridSettingsRepository.setEnabled(true)
    }

    @AfterTest
    fun cleanup() {
        ProfileRepository.clearInMemory()
        clearStorage()
        DebridSettingsRepository.onProfileChanged()
    }

    private fun clearStorage() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_debrid_settings", Context.MODE_PRIVATE).edit().clear().commit()
        DebridSettingsStorage.initialize(context)
    }

    private fun selectCurrentProfile() {
        val gate = ProfileRepository::class.java.getDeclaredField("settingsOwnership")
            .apply { isAccessible = true }.get(ProfileRepository) as ProfileSettingsOwnership
        val owner = gate.beginSelection(ProfileRepository.activeProfileId) {}
        assertTrue(gate.finishSelection(owner))
    }

    private fun capture(): DebridResolverGrant<DebridServiceCredential> {
        val profile = assertNotNull(ProfileRepository.captureProfileSettingsOwner(ProfileRepository.activeProfileId))
        val reset = assertNotNull(authGate.captureOpenResetRevision { it })
        val snapshot = assertNotNull(ProfileRepository.runIfCurrentSettingsOwner(profile) {
            DebridSettingsRepository.resolverCredentialSnapshotForProfile(profile.profileId)
        })
        return DebridResolverGrant(
            Triple(profile, reset, snapshot.token),
            snapshot.credential,
            combine(authGate.resetRevisions, ProfileRepository.profileSettingsRevocations,
                DebridSettingsRepository.resolverCredentialChanges) { _, _, _ -> Unit },
        ) { action ->
            var admitted = false
            authGate.runIfOpenAtResetRevision(reset) {
                admitted = ProfileRepository.runIfCurrentSettingsOwner(profile) {
                    DebridSettingsRepository.withCurrentResolverCredential(profile.profileId, snapshot.token) {
                        action()
                        true
                    }
                } == true
            }
            admitted
        }
    }

    @Test
    fun actualStoragePublicationPreservesUnrelatedPreferencesAndRevokesCredentialAba() = runTest {
        val profileId = ProfileRepository.activeProfileId
        val first = assertNotNull(DebridSettingsRepository.resolverCredentialSnapshotForProfile(profileId))
        val old = capture()
        val cache = OwnerScopedDebridResolveCache<DebridServiceCredential, String>(backgroundScope) { 0L }
        val result = DirectDebridResolveResult.Success("fixture:local", null, null)
        assertEquals(result, cache.resolve(old, "same") { result })
        DebridSettingsRepository.setStreamSortMode(DebridStreamSortMode.SIZE_DESC)
        DebridSettingsRepository.setCloudLibraryEnabled(false)
        assertSame(first.token, DebridSettingsRepository.resolverCredentialSnapshotForProfile(profileId)?.token)
        assertEquals(result, cache.cached(capture(), "same"))

        DebridSettingsRepository.setTorboxApiKey("synthetic-B")
        val changed = assertNotNull(DebridSettingsRepository.resolverCredentialSnapshotForProfile(profileId))
        assertNotSame(first.token, changed.token)
        assertFalse(old.isCurrent())
        assertNull(cache.cached(old, "same"))
        DebridSettingsRepository.setTorboxApiKey("synthetic-A")
        val again = assertNotNull(DebridSettingsRepository.resolverCredentialSnapshotForProfile(profileId))
        assertNotSame(first.token, again.token)
        assertNotSame(changed.token, again.token)
        assertNull(cache.cached(capture(), "same"))
        assertEquals(DirectDebridResolveResult.Stale, cache.resolve(old, "same") { error("stale admission") })
    }

    @Test
    fun actualProfileReselectionAndAuthResetInvalidateCachedResultWithoutCredentialChange() = runTest {
        val cache = OwnerScopedDebridResolveCache<DebridServiceCredential, String>(backgroundScope) { 0L }
        val result = DirectDebridResolveResult.Success("fixture:local", null, null)
        val old = capture()
        assertEquals(result, cache.resolve(old, "same") { result })
        selectCurrentProfile()
        assertNull(cache.cached(old, "same"))
        val next = capture()
        assertNull(cache.cached(next, "same"))
        assertEquals(result, cache.resolve(next, "same") { result })
        authGate.beginReset()
        try {
            assertNull(cache.cached(next, "same"))
        } finally {
            authGate.endReset()
        }
        assertFalse(next.isCurrent())
        assertNull(cache.cached(capture(), "same"))
    }
}
