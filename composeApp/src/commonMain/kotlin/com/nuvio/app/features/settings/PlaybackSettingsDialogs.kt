package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.details.captureMetadataAccessOwner
import com.nuvio.app.features.details.metadataOwnershipChanges
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal data class LanguageSelectionOption(
    val value: String?,
    val label: String,
    val description: String? = null,
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun LanguageSelectionDialog(
    title: String,
    options: List<LanguageSelectionOption>,
    selectedValue: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    captureOwner: () -> MetadataAccessOwner? = ::captureMetadataAccessOwner,
    ownerChanges: () -> Flow<Unit> = ::metadataOwnershipChanges,
) {
    val longList = languageSelectionHasSearch(options.size)
    var query by remember { mutableStateOf("") }
    val effectiveQuery = if (longList) query else ""
    val visibleOptions = remember(options, effectiveQuery) { filterLanguageSelectionOptions(options, effectiveQuery) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = languageSelectionInitialIndex(options, selectedValue),
    )
    var queryInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(effectiveQuery, longList) {
        if (queryInitialized && visibleOptions.isNotEmpty()) {
            listState.scrollToItem(if (effectiveQuery.isBlank()) languageSelectionInitialIndex(options, selectedValue) else 0)
        }
        queryInitialized = true
    }

    // The existing callbacks persist the chosen value only after an explicit row click.
    // Bind that callback to the exact ready account/profile that opened this dialog.
    val owner = remember { captureOwner() }
    val alive = remember { mutableStateOf(true) }
    val latestOptions by rememberUpdatedState(options)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismiss() {
        if (alive.value) {
            alive.value = false
            keyboard?.hide()
            latestOnDismiss()
        }
    }
    DisposableEffect(Unit) { onDispose { alive.value = false } }
    LaunchedEffect(owner) {
        if (owner == null || !owner.isCurrent()) {
            dismiss()
            return@LaunchedEffect
        }
        ownerChanges().collect { if (!owner.isCurrent()) dismiss() }
    }

    val canChoose = alive.value && owner?.isCurrent() == true
    val focusManager = LocalFocusManager.current
    DialogSurface(
        onDismissRequest = ::dismiss,
        title = title,
        scrollContent = !longList,
    ) {
        if (longList) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(128) },
                modifier = Modifier.fillMaxWidth().testTag("language-selection-search"),
                label = { Text(stringResource(Res.string.settings_language_selection_search)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus(); keyboard?.hide() }),
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(Res.string.action_clear))
                        }
                    }
                } else null,
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (longList) Modifier.weight(1f, fill = false) else Modifier)
                .heightIn(max = 420.dp)
                .selectableGroup()
                .testTag("language-selection-list"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (visibleOptions.isEmpty()) {
                item {
                    Text(stringResource(Res.string.settings_language_selection_empty))
                }
            } else {
                items(visibleOptions) { option ->
                    val isSelected = option.value == selectedValue
                    DialogOption(
                        text = option.label,
                        description = option.description?.takeIf { it.isNotBlank() },
                        selected = isSelected,
                        enabled = canChoose,
                        onClick = {
                            if (alive.value && owner != null) {
                                val picked = owner.readIfCurrent {
                                    val currentQuery = if (languageSelectionHasSearch(latestOptions.size)) query else ""
                                    val current = filterLanguageSelectionOptions(latestOptions, currentQuery)
                                        .singleOrNull { it == option }
                                    if (alive.value && current != null) {
                                        alive.value = false
                                        latestOnSelect(current.value)
                                        true
                                    } else false
                                } == true
                                if (picked) keyboard?.hide()
                            }
                        },
                    )
                }
            }
        }

        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_done),
                onClick = ::dismiss,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun <T> SettingsChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    description: @Composable (T) -> String? = { null },
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(
        onDismissRequest = onDismiss,
        title = title,
    ) {
        // Long lists (up to 50 options) scroll and open with the selected option in view, so the
        // last options and the button stay reachable; short lists keep their natural height.
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = (options.indexOf(selected) - 2).coerceAtLeast(0),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(options) { option ->
                val isSelected = option == selected
                val optionDescription = description(option)
                DialogOption(
                    text = label(option),
                    description = optionDescription,
                    selected = isSelected,
                    onClick = { onSelect(option) },
                )
            }
        }

        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_done),
                onClick = onDismiss,
            )
        }
    }
}
