package com.nuvio.app.features.collection

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CollectionFolderDuplicateDraftTest {
    private val saved = CollectionFolder(id = "original", title = "Movies")
    private val sibling = CollectionFolder(id = "other", title = "Other")
    private val addon = CollectionCatalogSource("addon", "movie", "catalog", "Drama")
    private val filters = TmdbCollectionFilters(
        withGenres = "18,80",
        withWatchProviders = "8|9",
        watchRegion = "IE",
        voteAverageGte = 7.3,
        voteCountGte = 250,
    )
    private val tmdb = CollectionSource(
        provider = "tmdb", tmdbSourceType = "discover", mediaType = "movie",
        sortBy = "release_date.desc", filters = filters,
    )
    private val trakt = CollectionSource(
        provider = "trakt", traktListId = 987L, mediaType = "series",
        sortBy = "rank", sortHow = "asc",
    )
    private fun state(edited: CollectionFolder = saved) = CollectionEditorUiState(
        isNew = false, collectionId = "collection", title = "My collection",
        folders = listOf(saved, sibling), isLoading = false,
        editingFolder = edited, showFolderEditor = true,
    )

    private fun owner(ready: () -> Boolean = { true }) =
        MetadataAccessOwner("owner") { action ->
            if (!ready()) false else { action(); true }
        }

    @Test
    fun copiesCurrentEditedFolderIntoUnsavedDraftWithoutMutatingSavedFolders() {
        val editableSources = mutableListOf(tmdb, trakt)
        val editableLegacy = mutableListOf(addon)
        val edited = saved.copy(
            title = "Current edits", coverImageUrl = "https://example.invalid/art",
            focusGifUrl = "https://example.invalid/focus.gif",
            focusGifEnabled = false, mobileFocusGifEnabled = false,
            coverEmoji = "X", tileShape = "landscape", hideTitle = true,
            sources = editableSources, catalogSources = editableLegacy,
            heroBackdropUrl = "https://example.invalid/backdrop",
            heroVideoUrl = "https://example.invalid/video",
            titleLogoUrl = "https://example.invalid/logo",
        )
        val initial = state(edited)
        val slot = MutableStateFlow(initial)
        assertTrue(slot.claimCollectionFolderDuplicateDraft(
            initial, "new-id", "Current edits (copy)", owner(), { true },
        ))
        val after = slot.value
        val copy = checkNotNull(after.editingFolder)
        assertEquals(edited.copy(id = "new-id", title = "Current edits (copy)"), copy)
        assertSame(initial.folders, after.folders)
        assertEquals(listOf(saved, sibling), after.folders)
        assertTrue(after.showFolderEditor)
        assertNotSame(edited.sources, copy.sources)
        assertNotSame(edited.sources.first(), copy.sources.first())
        assertNotSame(filters, copy.sources.first().filters)
        assertNotSame(edited.catalogSources, copy.catalogSources)
        editableSources.clear()
        editableLegacy.clear()
        assertEquals(listOf(tmdb, trakt), copy.sources)
        assertEquals(listOf(addon), copy.catalogSources)
    }

    @Test
    fun rejectsCollisionsBlankIdsAndUnsavedOrPickerOwnedFolders() {
        for ((initial, id) in listOf(
            state() to "other", state(saved.copy(id = "not-committed")) to "new-id",
            state().copy(showCatalogPicker = true) to "new-id",
            state().copy(showFolderEditor = false) to "new-id",
        )) {
            val slot = MutableStateFlow(initial)
            assertFalse(slot.claimCollectionFolderDuplicateDraft(initial, id, "Copy", owner(), { true }))
            assertSame(initial, slot.value)
        }
        val initial = state()
        val slot = MutableStateFlow(initial)
        assertFalse(slot.claimCollectionFolderDuplicateDraft(initial, "", "Copy", owner(), { true }))
        assertFalse(slot.claimCollectionFolderDuplicateDraft(initial, "new-id", "", owner(), { true }))
        assertFalse(slot.claimCollectionFolderDuplicateDraft(initial, "original", "Copy", owner(), { true }))
        assertSame(initial, slot.value)
    }

    @Test
    fun rejectsRetiredStateOwnerOrRouteAndDoesNotReplay() {
        val initial = state()
        val slot = MutableStateFlow(initial)
        var live = false
        assertFalse(slot.claimCollectionFolderDuplicateDraft(initial, "new-id", "Copy", owner { live }, { true }))
        assertSame(initial, slot.value)
        live = true
        assertFalse(slot.claimCollectionFolderDuplicateDraft(initial, "new-id", "Copy", owner { live }, { false }))
        val edited = initial.copy(editingFolder = saved.copy(title = "Changed"))
        slot.value = edited
        assertFalse(slot.claimCollectionFolderDuplicateDraft(initial, "new-id", "Copy", owner(), { true }))
        assertSame(edited, slot.value)
        assertTrue(slot.claimCollectionFolderDuplicateDraft(edited, "new-id", "Copy", owner(), { true }))
        val newDraft = slot.value
        assertFalse(slot.claimCollectionFolderDuplicateDraft(edited, "second-id", "Second", owner(), { true }))
        assertSame(newDraft, slot.value)
    }

    @Test
    fun equalLookingReinitializationAndLateRouteRetirementCannotReuseAnOldAction() {
        val previous = state()
        val replacement = state()
        val slot = MutableStateFlow(previous)
        slot.value = replacement
        assertSame(replacement, slot.value)
        assertFalse(slot.claimCollectionFolderDuplicateDraft(previous, "copy", "Copy", owner(), { true }))
        var routeChecks = 0
        assertFalse(slot.claimCollectionFolderDuplicateDraft(replacement, "copy", "Copy", owner()) {
            ++routeChecks == 1
        })
        assertSame(replacement, slot.value)
    }

    @Test
    fun preservesLegacyOnlySourcesWithoutConvertingOrReordering() {
        val initial = state(saved.copy(catalogSources = listOf(addon, addon.copy(genre = "Comedy"))))
        val slot = MutableStateFlow(initial)
        assertTrue(slot.claimCollectionFolderDuplicateDraft(initial, "copy", "Copy", owner(), { true }))
        val draft = checkNotNull(slot.value.editingFolder)
        assertTrue(draft.sources.isEmpty())
        val edited = checkNotNull(initial.editingFolder)
        assertEquals(edited.catalogSources, draft.catalogSources)
        assertEquals(edited.resolvedSources, draft.resolvedSources)
        assertEquals(initial.folders, slot.value.folders)
    }
}
