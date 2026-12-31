package com.nuvio.app.features.collection

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlinx.coroutines.flow.MutableStateFlow

/** A duplicate is only meaningful for an existing folder in the current open draft. */
internal fun CollectionEditorUiState.canDuplicateFolderDraft(): Boolean {
    val folder = editingFolder ?: return false
    return !isLoading && collectionId.isNotBlank() && showFolderEditor &&
        !showCatalogPicker && !showTmdbSourcePicker && !showTraktSourcePicker &&
        genrePickerSourceIndex == null && editingTraktSourceIndex == null &&
        folder.title.isNotBlank() && folders.count { it.id == folder.id } == 1
}

/**
 * Stage an independent draft from the exact current editor, including unsaved edits.
 * Nothing is added to the folder list until the existing explicit Save flow.
 */
internal fun MutableStateFlow<CollectionEditorUiState>.claimCollectionFolderDuplicateDraft(
    expected: CollectionEditorUiState,
    newId: String,
    copyTitle: String,
    owner: MetadataAccessOwner,
    isRouteCurrent: () -> Boolean,
): Boolean {
    if (value !== expected || !expected.canDuplicateFolderDraft() ||
        newId.isBlank() || copyTitle.isBlank() ||
        expected.folders.any { it.id == newId } || !isRouteCurrent()
    ) return false
    val folder = expected.editingFolder ?: return false
    // Keep both modern and legacy source representations in their exact order.
    // Copy nested immutable values too, so no mutable input list can alias this draft.
    val copied = folder.copy(
        id = newId,
        title = copyTitle,
        sources = folder.sources.map { it.copy(filters = it.filters?.copy()) },
        catalogSources = folder.catalogSources.map { it.copy() },
    )
    val next = expected.copy(editingFolder = copied)
    // The true account/profile fence is held only during a short recheck + CAS,
    // never while copying the source lists.
    return owner.readIfCurrent {
        isRouteCurrent() && value === expected && compareAndSet(expected, next)
    } == true
}
