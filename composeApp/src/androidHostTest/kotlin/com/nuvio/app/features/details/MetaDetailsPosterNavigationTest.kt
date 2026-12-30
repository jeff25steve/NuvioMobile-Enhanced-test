package com.nuvio.app.features.details

import android.app.Application
import android.content.Context
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.CustomPosterUrlStorage
import com.nuvio.app.features.downloads.DownloadsStorage
import com.nuvio.app.features.downloads.OfflineMetadataRepository
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.mdblist.MdbListSettings
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.trakt.MoreLikeThisSourcePreference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MetaDetailsPosterNavigationTest {
    private val recommendation = MetaPreview(
        id = "tt1000002",
        type = "movie",
        name = "Recommended title",
        poster = "https://original.example/tt1000002.jpg",
    )
    private val parent = MetaDetails(
        id = "tt1000001",
        type = "movie",
        name = "Parent title",
        moreLikeThis = listOf(recommendation),
        moreLikeThisSource = MoreLikeThisSource.TMDB,
    )
    private val child = MetaDetails(
        id = recommendation.id,
        type = recommendation.type,
        name = recommendation.name,
    )
    @Volatile private var fixtureOwnerActive = false
    private val customPoster = "https://posters.example/tt1000002.jpg"

    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        // The metadata fingerprint reads private-viewing settings, which also
        // migrate subtitle preferences on first load. This fixture must own
        // its storage rather than relying on an earlier player test's setup.
        context.getSharedPreferences("nuvio_player_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("nuvio_subtitle_device_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        PlayerSettingsStorage.initialize(context)
        PlayerSettingsRepository.clearLocalState()
        ProfileRepository.clearInMemory()
        MetaDetailsRepository.clear()
        // This fixture directly injects the shared cache below. Give it an
        // isolated synthetic metadata owner rather than signing in or starting
        // repository-wide profile reloads. Production owner capture is not altered.
        fixtureOwnerActive = true
        assertTrue(metadataOwnerSlot().admit(MetadataAccessOwner(Any()) { action ->
            if (!fixtureOwnerActive) false else { action(); true }
        }) {})
        CustomPosterUrlStorage.initialize(context)
        CustomPosterUrlStorage.savePattern("https://posters.example/{imdb_id}.jpg")
        CustomPosterUrlStorage.saveEnabledScreens(null)
        CustomPosterUrlRepository.onProfileChanged()
        TmdbSettingsRepository.setEnabled(true)
        TrackingSettingsRepository.setMoreLikeThisSource(MoreLikeThisSourcePreference.TMDB)
        MdbListSettingsRepository.setEnabled(false)
        HomeCatalogSettingsRepository.setHideUnreleasedContent(false)
    }

    @AfterTest
    fun clearState() {
        fixtureOwnerActive = false
        MetaDetailsRepository.clear()
        metadataOwnerSlot().clear {}
        ProfileRepository.clearInMemory()
        CustomPosterUrlStorage.savePattern(null)
        CustomPosterUrlRepository.clearLocalState()
        TmdbSettingsRepository.onProfileChanged()
        TrackingSettingsRepository.clearLocalState()
        MdbListSettingsRepository.onProfileChanged()
        HomeCatalogSettingsRepository.onProfileChanged()
        PlayerSettingsRepository.clearLocalState()
    }

    @Test
    fun explicitMetadataClearsAdvanceRevisionButMemoryTrimDoesNot() {
        val revision = MetaDetailsRepository.metadataRevision.value
        MetaDetailsRepository.trimCachedMetadata()
        assertEquals(revision, MetaDetailsRepository.metadataRevision.value)

        MetaDetailsRepository.clearCachedMetadata()
        assertEquals(revision + 1L, MetaDetailsRepository.metadataRevision.value)

        MetaDetailsRepository.clear()
        assertEquals(revision + 2L, MetaDetailsRepository.metadataRevision.value)
    }

    @Test
    fun heroCacheCannotResurrectActiveDetailsAcrossAnExplicitClear() {
        val old = parent.copy(id = "tt98765432101")
        cache(old, enriched = true)
        MetaDetailsRepository.load(old.type, old.id)
        val oldRevision = MetaDetailsRepository.metadataRevision.value
        assertEquals(old.name, MetaDetailsRepository.currentUiState().meta?.name)
        assertEquals(old.name, MetaDetailsRepository.peekForHomeHero(old.type, old.id, oldRevision)?.name)

        MetaDetailsRepository.clearCachedMetadata()
        val newRevision = MetaDetailsRepository.metadataRevision.value
        assertEquals(oldRevision + 1L, newRevision)
        // The visible detail screen (and its existing general lookup) stays intact.
        assertEquals(old.name, MetaDetailsRepository.currentUiState().meta?.name)
        assertEquals(old.name, MetaDetailsRepository.peek(old.type, old.id)?.name)
        assertNull(MetaDetailsRepository.peekForHomeHero(old.type, old.id, oldRevision))
        assertNull(MetaDetailsRepository.peekForHomeHero(old.type, old.id, newRevision))

        val fresh = old.copy(name = "Fresh metadata")
        cache(fresh, enriched = true)
        assertEquals(old.name, MetaDetailsRepository.currentUiState().meta?.name)
        assertNull(MetaDetailsRepository.peekForHomeHero(old.type, old.id, oldRevision))
        assertEquals(fresh.name, MetaDetailsRepository.peekForHomeHero(old.type, old.id, newRevision)?.name)
    }

    @Test
    fun offlineHeroFallbackDoesNotMasqueradeAsCompletedProviderMetadata() {
        DownloadsStorage.initialize(RuntimeEnvironment.getApplication())
        OfflineMetadataRepository.reload()
        val id = "tt98765432102"
        try {
            OfflineMetadataRepository.recordBasic(id, "movie", "Saved title", null, null, null, null)
            val revision = MetaDetailsRepository.metadataRevision.value
            assertEquals("Saved title", MetaDetailsRepository.peek("movie", id)?.name)
            assertNull(MetaDetailsRepository.peekForHomeHero("movie", id, revision))
            assertEquals("Saved title", MetaDetailsRepository.peekOfflineForHomeHero("movie", id, revision)?.name)

            val full = MetaDetails(id, "movie", "Fresh title", imdbRating = "8.4", ageRating = "R")
            cache(full, enriched = true)
            assertEquals("8.4", MetaDetailsRepository.peekForHomeHero("movie", id, revision)?.imdbRating)
            assertEquals("Fresh title", MetaDetailsRepository.peek("movie", id)?.name)
            MetaDetailsRepository.clearCachedMetadata()
            assertNull(MetaDetailsRepository.peekOfflineForHomeHero("movie", id, revision))
        } finally {
            OfflineMetadataRepository.remove(id)
        }
    }

    @Test
    fun inMemoryOfflineSourceIsFallbackOnlyAndOnlineSourceIsReused() = runBlocking {
        val offline = MetaDetails(id = "tt98765432103", type = "movie", name = "Offline memory title")
        cache(offline, source = MetaDetailsSource.Offline)
        val revision = MetaDetailsRepository.metadataRevision.value
        assertEquals(offline.name, MetaDetailsRepository.peek(offline.type, offline.id)?.name)
        assertEquals(offline.name, MetaDetailsRepository.fetch(offline.type, offline.id)?.name)
        assertNull(MetaDetailsRepository.peekForHomeHero(offline.type, offline.id, revision))
        assertEquals(offline.name, MetaDetailsRepository.peekOfflineForHomeHero(offline.type, offline.id, revision)?.name)

        val online = offline.copy(name = "Online metadata", ageRating = "R")
        cache(online, source = MetaDetailsSource.Server)
        assertEquals(online.name, MetaDetailsRepository.peekForHomeHero(online.type, online.id, revision)?.name)
        assertEquals("R", MetaDetailsRepository.fetchForHomeHero(online.type, online.id, revision)?.ageRating)
    }

    @Test
    fun queuedHeroHydrationCannotReadReplacementOwnersCache() = runBlocking {
        val old = parent.copy(id = "tt98765432104", ageRating = "PG")
        cache(old)
        val oldRevision = MetaDetailsRepository.metadataRevision.value
        val beforeFetch = CompletableDeferred<Unit>()
        val resumeFetch = CompletableDeferred<Unit>()
        val oldHydration = async {
            assertTrue(MetaDetailsRepository.isCurrentMetadataOwner(oldRevision))
            beforeFetch.complete(Unit)
            resumeFetch.await()
            MetaDetailsRepository.fetchForHomeHero(old.type, old.id, oldRevision)
        }
        beforeFetch.await()

        // Recreate the owner transition's revision increment and cache
        // replacement with the same synthetic slot fixture used above.
        MetaDetailsRepository.clearCachedMetadata()
        val newRevision = MetaDetailsRepository.metadataRevision.value
        assertEquals(oldRevision + 1L, newRevision)
        assertTrue(metadataOwnerSlot().admit(MetadataAccessOwner(Any()) { action ->
            if (!fixtureOwnerActive) false else { action(); true }
        }) {})
        val replacement = old.copy(ageRating = "R")
        cache(replacement)
        resumeFetch.complete(Unit)

        assertNull(oldHydration.await())
        assertEquals("R", MetaDetailsRepository.fetchForHomeHero(old.type, old.id, newRevision)?.ageRating)
    }

    @Test
    fun activeDetailsKeepCustomRecommendationPosters() {
        cache(parent)
        MetaDetailsRepository.load(parent.type, parent.id)

        assertCustomPoster(assertNotNull(MetaDetailsRepository.peek(parent.type, parent.id)))
    }

    @Test
    fun cachedBaseDetailsKeepCustomPostersAfterOpeningRecommendation() {
        assertPostersAfterOpeningRecommendation(enriched = false)
    }

    @Test
    fun cachedEnrichedDetailsKeepCustomPostersAfterOpeningRecommendation() {
        assertPostersAfterOpeningRecommendation(enriched = true)
    }

    @Test
    fun reloadingParentDetailsKeepsCustomRecommendationPosters() {
        openParentThenRecommendation(enriched = false)
        MetaDetailsRepository.load(parent.type, parent.id)

        assertCustomPoster(assertNotNull(MetaDetailsRepository.peek(parent.type, parent.id)))
    }

    private fun assertPostersAfterOpeningRecommendation(enriched: Boolean) {
        openParentThenRecommendation(enriched)

        assertCustomPoster(assertNotNull(MetaDetailsRepository.peek(parent.type, parent.id)))
    }

    private fun openParentThenRecommendation(enriched: Boolean) {
        cache(parent, enriched)
        cache(child)
        MetaDetailsRepository.load(parent.type, parent.id)
        assertCustomPoster(assertNotNull(MetaDetailsRepository.currentUiState().meta))

        MetaDetailsRepository.load(child.type, child.id)
        assertEquals(child.id, MetaDetailsRepository.currentUiState().meta?.id)
    }

    private fun assertCustomPoster(meta: MetaDetails) {
        val poster = meta.moreLikeThis.single()
        assertEquals(customPoster, poster.poster)
        assertEquals(recommendation.poster, poster.rawPosterUrl)
    }

    // The existing fixture injects internal cache data directly; obtain the
    // corresponding private slot without exposing a production testing seam.
    private fun metadataOwnerSlot(): MetadataOwnerSlot =
        MetaDetailsRepository::class.java.getDeclaredField("ownerSlot")
            .apply { isAccessible = true }
            .get(MetaDetailsRepository) as MetadataOwnerSlot

    private fun cache(
        meta: MetaDetails,
        enriched: Boolean = false,
        source: MetaDetailsSource = MetaDetailsSource.Server,
    ) {
        val repositoryClass = MetaDetailsRepository::class.java
        val fingerprint = repositoryClass.getDeclaredMethod(
            "buildMetaScreenSettingsFingerprint",
            MdbListSettings::class.java,
        ).apply { isAccessible = true }
            .invoke(MetaDetailsRepository, MdbListSettingsRepository.snapshot()) as String
        val entryClass = repositoryClass.declaredClasses.single { it.simpleName == "CachedMetaEntry" }
        val entry = entryClass.getDeclaredConstructor(
            MetaDetails::class.java,
            MetaDetailsSource::class.java,
            PreferredProviderRefreshState::class.java,
            MetaDetails::class.java,
            String::class.java,
        ).apply { isAccessible = true }
            .newInstance(
                meta,
                source,
                null,
                meta.takeIf { enriched },
                fingerprint.takeIf { enriched },
            )
        val cache = repositoryClass.getDeclaredField("cachedMetaByRequestKey")
            .apply { isAccessible = true }
            .get(MetaDetailsRepository)
        cache.javaClass.getDeclaredMethod("set", String::class.java, Any::class.java)
            .invoke(cache, "${meta.type}:${meta.id}", entry)
    }
}
