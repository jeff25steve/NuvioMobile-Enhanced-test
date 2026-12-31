package com.nuvio.app.features.home

import android.app.Application
import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import com.nuvio.app.features.profiles.cachedProfileAssociation
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class HomeSnapshotWriteOwnershipTest {
    private lateinit var cacheDirectory: File
    private val a = NuvioProfile(id = "row-a", userId = "account-a", profileIndex = 1)
    private val b = NuvioProfile(id = "row-b", userId = "account-b", profileIndex = 2)
    private val movie = MetaPreview(id = "private-a", type = "movie", name = "Private A")
    private val section = HomeCatalogSection(
        key = "test", title = "Test", subtitle = "Addon", addonName = "Addon",
        target = CatalogTarget.Addon(
            manifestUrl = "https://example.invalid/manifest.json",
            contentType = "movie", catalogId = "test", supportsPagination = false,
        ),
        items = listOf(movie),
    )

    @Before
    fun setUp() {
        val application = RuntimeEnvironment.getApplication()
        cacheDirectory = File(application.cacheDir, "nuvio_file_cache")
        cacheDirectory.deleteRecursively()
        AppFileCache.initialize(application)
    }

    @After
    fun tearDown() {
        cacheDirectory.deleteRecursively()
    }

    private class ProfileFixture {
        private val ownership = ProfileSettingsOwnership(1)
        private var row: NuvioProfile? = null
        private var loadedAccount: String? = null

        fun select(profile: NuvioProfile, ready: Boolean = true, account: String = profile.userId) {
            val lease = ownership.beginSelection(profile.profileIndex) { }
            row = profile
            loadedAccount = account
            if (ready) assertTrue(ownership.finishSelection(lease))
        }

        private fun association(profile: NuvioProfile) = cachedProfileAssociation(
            loadedAccount, profile.profileIndex, profile.profileIndex, profile.userId, profile.id,
        )

        fun admit(): HomeSnapshotWriteOwner? {
            val profile = row ?: return null
            return homeSnapshotWriteOwner(ownership.capture(profile.profileIndex), association(profile), profile)
        }

        fun isCurrent(owner: HomeSnapshotWriteOwner): Boolean =
            ownership.runIfCurrent(owner.lease) {
                val profile = row ?: return@runIfCurrent false
                homeSnapshotWriteOwner(owner.lease, association(profile), profile) == owner
            } == true
    }

    private fun save(owner: HomeSnapshotWriteOwner, isCurrent: () -> Boolean) {
        HomeSnapshotStore.save(owner, 100L, listOf("test" to section), listOf(movie), isCurrent)
    }

    @Test
    fun oldCompletionCannotRelabelPrivateSnapshotWithNewProfileKey() {
        val profile = ProfileFixture()
        profile.select(a)
        val admitted = assertNotNull(profile.admit())
        profile.select(b)
        val current = assertNotNull(profile.admit())
        save(admitted) { profile.isCurrent(admitted) }
        assertNull(HomeSnapshotStore.load(admitted.profileKey))
        assertNull(HomeSnapshotStore.load(current.profileKey))
    }

    @Test
    fun delayedSaveRejectsSameKeyAfterOwnerReappearance() = runTest {
        val profile = ProfileFixture()
        profile.select(a)
        val admitted = assertNotNull(profile.admit())
        launch {
            delay(100)
            save(admitted) { profile.isCurrent(admitted) }
        }
        runCurrent()
        profile.select(b)
        profile.select(a)
        val current = assertNotNull(profile.admit())
        assertEquals(admitted.profileKey, current.profileKey)
        assertTrue(admitted.lease != current.lease)
        advanceUntilIdle()
        assertNull(HomeSnapshotStore.load(admitted.profileKey))
        save(current) { profile.isCurrent(current) }
        assertEquals(listOf(movie.id), HomeSnapshotStore.load(current.profileKey)?.heroItems?.map { it.id })
    }

    @Test
    fun currentOwnerRetainsExistingSnapshotKeyAndRestoresContent() {
        val profile = ProfileFixture()
        profile.select(a)
        val admitted = assertNotNull(profile.admit())
        assertEquals("account-a|row-a|1", admitted.profileKey)
        save(admitted) { profile.isCurrent(admitted) }
        val restored = assertNotNull(HomeSnapshotStore.load(admitted.profileKey))
        assertEquals(listOf(movie.id), restored.heroItems.map { it.id })
        assertEquals("test", restored.sections.single().second.key)
        assertEquals(100L, restored.savedAtMillis)
    }

    @Test
    fun revocationDuringEncodingIsCheckedAgainBeforeDisk() {
        val profile = ProfileFixture()
        profile.select(a)
        val admitted = assertNotNull(profile.admit())
        var checks = 0
        save(admitted) {
            if (++checks == 2) profile.select(b)
            profile.isCurrent(admitted)
        }
        assertEquals(2, checks)
        assertNull(HomeSnapshotStore.load(admitted.profileKey))
    }

    @Test
    fun replacedRefreshBufferCannotWriteEvenUnderTheSameProfile() = runTest {
        val profile = ProfileFixture()
        profile.select(a)
        val admitted = assertNotNull(profile.admit())
        val sections = HomeSectionStore()
        val producer = sections.current
        var generation = 1L
        launch {
            delay(100)
            save(admitted) {
                generation == 1L && sections.current === producer && profile.isCurrent(admitted)
            }
        }
        runCurrent()
        generation += 1
        sections.replace(HomeSectionBuffer())
        advanceUntilIdle()
        assertNull(HomeSnapshotStore.load(admitted.profileKey))
    }

    @Test
    fun unknownAccountOrUnreadyLeaseNeverAdmitsPersistence() {
        val profile = ProfileFixture()
        profile.select(a, ready = false)
        assertNull(profile.admit())
        profile.select(a.copy(userId = ""), account = "account-a")
        assertNull(profile.admit())
        // Local profile creation can leave the record id blank even when
        // the account, index and exact ready revision are authoritative.
        profile.select(a.copy(id = ""))
        assertEquals("account-a||1", profile.admit()?.profileKey)
    }
}
