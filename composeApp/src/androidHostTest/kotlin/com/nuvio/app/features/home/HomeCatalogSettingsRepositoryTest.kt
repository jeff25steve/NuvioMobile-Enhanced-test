package com.nuvio.app.features.home

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonStorage
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.CollectionMobileSettingsRepository
import com.nuvio.app.features.collection.CollectionMobileSettingsStorage
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.CollectionStorage
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeCatalogSettingsRepositoryTest {
    private lateinit var preferences: RecordingPreferences
    private lateinit var originalLocale: Locale

    @BeforeTest
    fun initialize() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        val context = RuntimeEnvironment.getApplication()
        val stored = context.getSharedPreferences("nuvio_home_catalog_settings", Context.MODE_PRIVATE)
        stored.edit().clear().commit()
        preferences = RecordingPreferences(stored)
        HomeCatalogSettingsStorage.initialize(object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        })
        CollectionRepository.clearLocalState()
        HomeRepository.clear()
        HomeCatalogSettingsRepository.clearLocalState()
        HomeCatalogSettingsRepository.setHeroEnabled(false)
    }

    @AfterTest
    fun clearState() {
        Locale.setDefault(originalLocale)
        HomeCatalogSettingsRepository.clearLocalState()
        CollectionRepository.clearLocalState()
        HomeRepository.clear()
    }

    @Test
    fun repeatedSnapshotsShareUnchangedRowsUntilEditOrProfileReload() {
        val repository = HomeCatalogSettingsRepository
        HomeCatalogSettingsStorage.savePayload(
            """{"items":[{"key":"popular","customTitle":"First","titleStyle":{"fontSizeSp":99}}]}""",
        )
        repository.onProfileChanged()
        val initial = repository.snapshot()
        assertEquals(32, initial.preferences.getValue("popular").titleStyle.fontSizeSp)
        assertSame(initial.preferences, repository.snapshot().preferences)

        repository.setHeroEnabled(false)
        val hidden = repository.snapshot()
        assertFalse(hidden.heroEnabled)
        assertSame(initial.preferences, hidden.preferences)

        repository.setRowPlacement("popular", HomeCatalogRowPlacement.PINNED_BOTTOM)
        val pinned = repository.snapshot()
        assertEquals(HomeCatalogRowPlacement.PINNED_BOTTOM, pinned.preferences.getValue("popular").rowPlacement)
        assertEquals(HomeCatalogRowPlacement.NORMAL, initial.preferences.getValue("popular").rowPlacement)
        assertSame(pinned.preferences, repository.snapshot().preferences)

        // Simulate a profile reload with the same key in a legacy payload.
        HomeCatalogSettingsStorage.savePayload("""[{"key":"popular","customTitle":"Second"}]""")
        repository.onProfileChanged()
        val switched = repository.snapshot().preferences.getValue("popular")
        assertEquals("Second", switched.customTitle)
        assertEquals(HomeCatalogRowPlacement.NORMAL, switched.rowPlacement)
        assertEquals("First", pinned.preferences.getValue("popular").customTitle)

        HomeCatalogSettingsStorage.savePayload("")
        repository.clearLocalState()
        assertTrue(repository.snapshot().preferences.isEmpty())
    }

    @Test
    fun pinTopAndBottomPlacementPersistsAndControlsHomeOrder() = runTest {
        val addons = listOf(addon(listOf("popular", "latest", "trending")))
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        val topKey = "test:movie:latest"
        val bottomKey = "test:movie:trending"
        HomeCatalogSettingsRepository.setRowPlacement(topKey, HomeCatalogRowPlacement.PINNED_TOP)
        HomeCatalogSettingsRepository.setRowPlacement(bottomKey, HomeCatalogRowPlacement.PINNED_BOTTOM)
        assertEquals(listOf(topKey, "test:movie:popular", bottomKey), HomeCatalogSettingsRepository.uiState.value.items.map { it.key })
        HomeCatalogSettingsRepository.clearLocalState()
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        assertEquals(listOf(topKey, "test:movie:popular", bottomKey), HomeCatalogSettingsRepository.uiState.value.items.map { it.key })
    }

    @Test
    fun hiddenRowsCanBeReorderedWithoutChangingVisibleRowsOrVisibility() = runTest {
        HomeCatalogSettingsRepository.syncCatalogs(
            listOf(addon(listOf("popular", "latest", "trending"))),
        )
        val initialKeys = HomeCatalogSettingsRepository.uiState.value.items.map { it.key }
        val firstHiddenKey = initialKeys[0]
        val secondHiddenKey = initialKeys[1]
        HomeCatalogSettingsRepository.setEnabled(firstHiddenKey, false)
        HomeCatalogSettingsRepository.setEnabled(secondHiddenKey, false)

        val visibleBefore = HomeCatalogSettingsRepository.uiState.value.items
            .filter { it.enabled }
            .map { it.key }
        val hiddenBefore = HomeCatalogSettingsRepository.uiState.value.items
            .filterNot { it.enabled }
            .map { it.key }

        HomeCatalogSettingsRepository.moveByVisibilityIndex(
            fromIndex = 0,
            toIndex = 1,
            visible = false,
        )

        val after = HomeCatalogSettingsRepository.uiState.value.items
        assertEquals(visibleBefore, after.filter { it.enabled }.map { it.key })
        assertEquals(hiddenBefore.reversed(), after.filterNot { it.enabled }.map { it.key })
        assertTrue(after.filter { it.key == firstHiddenKey || it.key == secondHiddenKey }.all { !it.enabled })
    }

    @Test
    fun rowPlacementIsExcludedFromProfileSyncPayload() = runTest {
        HomeCatalogSettingsRepository.syncCatalogs(listOf(addon()))
        HomeCatalogSettingsRepository.setRowPlacement("test:movie:popular", HomeCatalogRowPlacement.PINNED_BOTTOM)

        val payload = HomeCatalogSettingsRepository.exportToSyncPayload()
        val serialized = Json.encodeToString(SyncHomeCatalogPayload.serializer(), payload)

        assertTrue("row_placement" !in serialized)
    }

    @Test
    fun applyingRemoteSettingsPreservesLocalRowPlacement() = runTest {
        HomeCatalogSettingsRepository.syncCatalogs(listOf(addon()))
        HomeCatalogSettingsRepository.setRowPlacement("test:movie:popular", HomeCatalogRowPlacement.PINNED_BOTTOM)

        HomeCatalogSettingsRepository.applyFromRemote(
            SyncHomeCatalogPayload(
                items = listOf(
                    SyncCatalogItem(
                        addonId = "test",
                        type = "movie",
                        catalogId = "popular",
                        enabled = false,
                        order = 0,
                        key = "test:movie:popular",
                    ),
                ),
            ),
        )

        val item = HomeCatalogSettingsRepository.uiState.value.items.single()
        assertEquals(HomeCatalogRowPlacement.PINNED_BOTTOM, item.rowPlacement)
        assertEquals(false, item.enabled)
    }

    @Test
    fun catalogTitleStylePersistsAndIsIncludedInTheSharedPayload() = runTest {
        val addons = listOf(addon())
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        val key = "test:movie:popular"
        val style = HomeCatalogTitleStyle(
            fontId = "serif",
            fontSizeSp = 27,
            bold = true,
            colorId = "cyan",
        )

        HomeCatalogSettingsRepository.setTitleStyle(key, style)
        assertEquals(style, HomeCatalogSettingsRepository.uiState.value.items.single { it.key == key }.titleStyle)
        assertEquals(style, HomeCatalogSettingsRepository.exportToSyncPayload().items.single { it.key == key }.titleStyle)

        HomeCatalogSettingsRepository.clearLocalState()
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        assertEquals(style, HomeCatalogSettingsRepository.uiState.value.items.single { it.key == key }.titleStyle)

        // Old clients omit title_style; preserve the style already stored on this device.
        HomeCatalogSettingsRepository.applyFromRemote(
            SyncHomeCatalogPayload(items = listOf(
                SyncCatalogItem(
                    addonId = "test",
                    type = "movie",
                    catalogId = "popular",
                    key = key,
                ),
            )),
        )
        assertEquals(style, HomeCatalogSettingsRepository.uiState.value.items.single { it.key == key }.titleStyle)

        // New clients send an explicit default style when the user resets the heading.
        HomeCatalogSettingsRepository.applyFromRemote(
            SyncHomeCatalogPayload(items = listOf(
                SyncCatalogItem(
                    addonId = "test",
                    type = "movie",
                    catalogId = "popular",
                    key = key,
                    titleStyle = HomeCatalogTitleStyle.DEFAULT,
                ),
            )),
        )
        assertEquals(
            HomeCatalogTitleStyle.DEFAULT,
            HomeCatalogSettingsRepository.uiState.value.items.single { it.key == key }.titleStyle,
        )
    }

    @Test
    fun shuffleCatalogPostersDefaultsOffPersistsAndAppliesLegacySyncSafely() = runTest {
        val addons = listOf(addon())
        val key = "test:movie:popular"
        HomeCatalogSettingsRepository.syncCatalogs(addons)

        assertFalse(HomeCatalogSettingsRepository.uiState.value.shuffleCatalogPosters)
        assertEquals(false, HomeCatalogSettingsRepository.exportToSyncPayload().shuffleCatalogPosters)

        HomeCatalogSettingsRepository.setShuffleCatalogPosters(true)
        assertTrue(HomeCatalogSettingsRepository.uiState.value.shuffleCatalogPosters)
        assertEquals(true, HomeCatalogSettingsRepository.exportToSyncPayload().shuffleCatalogPosters)

        // Simulate a settings screen recreation/reload from the same local profile store.
        HomeCatalogSettingsRepository.clearLocalState()
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        assertTrue(HomeCatalogSettingsRepository.uiState.value.shuffleCatalogPosters)

        // Old clients omit the field; they must not reset the local choice.
        HomeCatalogSettingsRepository.applyFromRemote(
            SyncHomeCatalogPayload(
                items = listOf(
                    SyncCatalogItem(
                        addonId = "test",
                        type = "movie",
                        catalogId = "popular",
                        key = key,
                    ),
                ),
            ),
        )
        assertTrue(HomeCatalogSettingsRepository.uiState.value.shuffleCatalogPosters)

        // An explicit false from a new client is an intentional change.
        HomeCatalogSettingsRepository.applyFromRemote(
            SyncHomeCatalogPayload(
                shuffleCatalogPosters = false,
                items = listOf(
                    SyncCatalogItem(
                        addonId = "test",
                        type = "movie",
                        catalogId = "popular",
                        key = key,
                    ),
                ),
            ),
        )
        assertFalse(HomeCatalogSettingsRepository.uiState.value.shuffleCatalogPosters)

        HomeCatalogSettingsRepository.setShuffleCatalogPosters(true)
        HomeCatalogSettingsRepository.resetToDefaults()
        assertFalse(HomeCatalogSettingsRepository.uiState.value.shuffleCatalogPosters)
        assertEquals(false, HomeCatalogSettingsRepository.exportToSyncPayload().shuffleCatalogPosters)
    }

    @Test
    fun unchangedCatalogsDoNotRewriteSettings() = runTest {
        val addons = listOf(addon())
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        val editCount = preferences.editCount

        HomeCatalogSettingsRepository.syncCatalogs(addons.map { it.copy() })

        assertEquals(editCount, preferences.editCount)
        assertEquals("test:movie:popular", HomeCatalogSettingsRepository.uiState.value.items.single().key)
    }

    @Test
    fun unchangedCollectionsDoNotRewriteSettings() = runTest {
        val collections = listOf(collection())
        HomeCatalogSettingsRepository.syncCollections(collections)
        val editCount = preferences.editCount

        HomeCatalogSettingsRepository.syncCollections(collections.map { it.copy() })

        assertEquals(editCount, preferences.editCount)
        assertEquals("Favorites", HomeCatalogSettingsRepository.uiState.value.items.single().defaultTitle)
    }

    @Test
    fun collectionSyncReappliesInputsAfterCatalogSyncReplacedCollections() = runTest {
        val collections = listOf(collection())
        HomeCatalogSettingsRepository.syncCollections(collections)
        HomeCatalogSettingsRepository.syncCatalogs(listOf(addon()))
        assertTrue(HomeCatalogSettingsRepository.uiState.value.items.none { it.isCollection })

        HomeCatalogSettingsRepository.syncCollections(collections)

        assertEquals(
            listOf("Favorites"),
            HomeCatalogSettingsRepository.uiState.value.items.filter { it.isCollection }.map { it.defaultTitle },
        )
    }

    @Test
    fun catalogSyncReappliesInputsAfterCollectionSyncReplacedCollections() = runTest {
        val addons = listOf(addon())
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        HomeCatalogSettingsRepository.syncCollections(listOf(collection()))
        assertTrue(HomeCatalogSettingsRepository.uiState.value.items.any { it.isCollection })

        HomeCatalogSettingsRepository.syncCatalogs(addons)

        assertTrue(HomeCatalogSettingsRepository.uiState.value.items.none { it.isCollection })
        assertEquals("test:movie:popular", HomeCatalogSettingsRepository.uiState.value.items.single().key)
    }

    @Test
    fun catalogSyncPreservesPendingCollectionHeroSourceChanges(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        listOf("nuvio_addons", "nuvio_collections", "nuvio_collection_mobile_settings").forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        // Robolectric uses a plain Application; own the same HTTP initialization as app startup.
        AddonHttpClientProvider.initialize(context)
        AddonStorage.initialize(context)
        CollectionStorage.initialize(context)
        CollectionMobileSettingsStorage.initialize(context)
        AddonRepository.clearLocalState()
        CollectionMobileSettingsRepository.clearLocalState()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""
                {"id":"test","name":"Catalogs","description":"","version":"1","resources":["catalog"],
                 "types":["movie"],"catalogs":[{"type":"movie","id":"old"},{"type":"movie","id":"new"}]}
            """.trimIndent()))
            server.enqueue(MockResponse().setBody("""{"metas":[{"id":"old","type":"movie","name":"Old"}]}"""))
            server.enqueue(MockResponse().setBody("""{"metas":[{"id":"new","type":"movie","name":"New"}]}"""))
            try {
                AddonStorage.saveInstalledAddonUrls(ProfileRepository.activeProfileId, listOf(server.url("/manifest.json").toString()))
                AddonRepository.initialize()
                withTimeout(5_000) { AddonRepository.awaitManifestsLoaded() }
                val addons = AddonRepository.uiState.value.addons
                assertNotNull(addons.single().manifest, "Manifest missing: ${addons.single().errorMessage}")
                HomeCatalogSettingsRepository.setHeroEnabled(true)
                val initialCollection = collection().copy(
                    folders = listOf(CollectionFolder(
                        id = "movies",
                        title = "Movies",
                        sources = listOf(CollectionSource(addonId = "test", type = "movie", catalogId = "old")),
                    )),
                )
                CollectionRepository.setCollections(listOf(initialCollection))
                HomeCatalogSettingsRepository.syncCatalogs(addons)
                HomeCatalogSettingsRepository.syncCollections(CollectionRepository.collections.value)
                withTimeout(5_000) { HomeRepository.uiState.first { it.heroItems.singleOrNull()?.id == "old" } }
                val settings = HomeCatalogSettingsRepository.uiState.value
                CollectionRepository.updateCollection(initialCollection.copy(
                    folders = initialCollection.folders.map { folder ->
                        folder.copy(sources = listOf(CollectionSource(addonId = "test", type = "movie", catalogId = "new")))
                    },
                ))

                HomeCatalogSettingsRepository.syncCatalogs(addons)
                val editCount = preferences.editCount
                assertEquals(settings, HomeCatalogSettingsRepository.uiState.value)
                assertEquals("old", HomeRepository.uiState.value.heroItems.single().id)
                HomeCatalogSettingsRepository.syncCollections(CollectionRepository.collections.value)

                withTimeout(5_000) { HomeRepository.uiState.first { it.heroItems.singleOrNull()?.id == "new" } }
                assertEquals(editCount + 1, preferences.editCount)
                HomeCatalogSettingsRepository.syncCatalogs(addons)
                HomeCatalogSettingsRepository.syncCollections(CollectionRepository.collections.value)
                assertEquals(editCount + 1, preferences.editCount)
                assertEquals(3, server.requestCount)
            } finally {
                HomeRepository.clear()
                AddonRepository.clearLocalState()
                CollectionMobileSettingsRepository.clearLocalState()
            }
        }
    }

    @Test
    fun collectionSourceChangesAreAppliedWithTheSameTitleAndFolderCount() = runTest {
        val collection = collection()
        HomeCatalogSettingsRepository.syncCollections(listOf(collection))
        val editCount = preferences.editCount
        val settings = HomeCatalogSettingsRepository.uiState.value
        val changed = collection.copy(
            folders = collection.folders.map { folder ->
                folder.copy(sources = listOf(CollectionSource(addonId = "other", type = "movie", catalogId = "new")))
            },
        )

        HomeCatalogSettingsRepository.syncCollections(listOf(changed))

        assertTrue(preferences.editCount > editCount)
        assertEquals(settings, HomeCatalogSettingsRepository.uiState.value)
    }

    @Test
    fun localeChangesRebuildCatalogAndCollectionLabels() = runTest {
        val addons = listOf(addon())
        val collections = listOf(collection())
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        HomeCatalogSettingsRepository.syncCollections(collections)
        val editCount = preferences.editCount

        Locale.setDefault(Locale.FRENCH)
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        HomeCatalogSettingsRepository.syncCollections(collections)

        assertEquals(editCount + 2, preferences.editCount)
    }

    @Test
    fun profileChangesRebuildTheSameCatalogAndCollectionInputs() = runTest {
        val addons = listOf(addon())
        val collections = listOf(collection())
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        HomeCatalogSettingsRepository.syncCollections(collections)
        val settings = HomeCatalogSettingsRepository.uiState.value

        HomeCatalogSettingsRepository.onProfileChanged()
        HomeCatalogSettingsRepository.syncCatalogs(addons)
        HomeCatalogSettingsRepository.syncCollections(collections)

        assertEquals(settings, HomeCatalogSettingsRepository.uiState.value)
    }

    private fun addon(catalogIds: List<String> = listOf("popular")) = ManagedAddon(
        manifestUrl = "https://example.com/manifest.json",
        manifest = AddonManifest(
            id = "test",
            name = "Catalogs",
            description = "",
            version = "1",
            resources = emptyList(),
            types = listOf("movie"),
            catalogs = catalogIds.map { id -> AddonCatalog(type = "movie", id = id, name = id) },
            transportUrl = "https://example.com",
        ),
    )

    private fun collection() = Collection(
        id = "favorites",
        title = "Favorites",
        folders = listOf(CollectionFolder(id = "movies", title = "Movies")),
    )

    private class RecordingPreferences(
        private val delegate: SharedPreferences,
    ) : SharedPreferences by delegate {
        var editCount = 0

        override fun edit(): SharedPreferences.Editor {
            editCount += 1
            return delegate.edit()
        }
    }
}
