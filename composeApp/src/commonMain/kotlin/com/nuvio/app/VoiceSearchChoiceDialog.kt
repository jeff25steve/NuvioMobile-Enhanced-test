package com.nuvio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalNuvioSheetBackdrop
import com.nuvio.app.core.ui.nuvioSheetSurface
import com.nuvio.app.features.voice.VoiceSearchCandidate
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.voice_search_cancel
import nuvio.composeapp.generated.resources.voice_search_filter_button
import nuvio.composeapp.generated.resources.voice_search_filter_all
import nuvio.composeapp.generated.resources.voice_search_filter_movies
import nuvio.composeapp.generated.resources.voice_search_filter_tv
import nuvio.composeapp.generated.resources.voice_search_no_filtered_results
import nuvio.composeapp.generated.resources.voice_search_results_loading
import nuvio.composeapp.generated.resources.voice_search_local_search_prompt
import nuvio.composeapp.generated.resources.voice_search_results_subtitle
import nuvio.composeapp.generated.resources.voice_search_choose_title
import nuvio.composeapp.generated.resources.voice_search_media_movie
import nuvio.composeapp.generated.resources.voice_search_media_tv_show
import org.jetbrains.compose.resources.stringResource

private enum class VoiceSearchChoiceFilter {
    All,
    Movies,
    TvShows,
}

internal enum class VoiceSearchArtworkLoadState {
    Missing,
    Loading,
    Loaded,
    Failed,
}

internal data class VoiceSearchArtworkPresentation(
    val showImage: Boolean,
    val showProgress: Boolean,
    val showFallback: Boolean,
)

internal fun voiceSearchArtworkPresentation(
    state: VoiceSearchArtworkLoadState,
): VoiceSearchArtworkPresentation = when (state) {
    VoiceSearchArtworkLoadState.Missing ->
        VoiceSearchArtworkPresentation(showImage = false, showProgress = false, showFallback = true)
    VoiceSearchArtworkLoadState.Loading ->
        VoiceSearchArtworkPresentation(showImage = true, showProgress = true, showFallback = false)
    VoiceSearchArtworkLoadState.Loaded ->
        VoiceSearchArtworkPresentation(showImage = true, showProgress = false, showFallback = false)
    VoiceSearchArtworkLoadState.Failed ->
        VoiceSearchArtworkPresentation(showImage = true, showProgress = false, showFallback = true)
}

@Composable
internal fun VoiceSearchChoiceDialog(
    choices: List<VoiceSearchCandidate>,
    transcript: String,
    isSearchingLocalCatalogue: Boolean,
    isSearchingConnectedSources: Boolean,
    onSelect: (VoiceSearchCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf(VoiceSearchChoiceFilter.All) }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val filteredChoices = remember(choices, filter) {
        choices.filter { candidate ->
            when (filter) {
                VoiceSearchChoiceFilter.All -> true
                VoiceSearchChoiceFilter.Movies -> candidate.mediaType.equals("movie", ignoreCase = true)
                VoiceSearchChoiceFilter.TvShows -> candidate.mediaType.equals("series", ignoreCase = true)
            }
        }
    }
    val sheetBackdrop = LocalNuvioSheetBackdrop.current
    DisposableEffect(sheetBackdrop) {
        if (sheetBackdrop != null) sheetBackdrop.activeSheets += 1
        onDispose {
            if (sheetBackdrop != null) sheetBackdrop.activeSheets -= 1
        }
    }
    val backdrop = sheetBackdrop?.backdrop
    val shape = RoundedCornerShape(28.dp)
    val listState = rememberLazyListState()
    val surfaceColor = MaterialTheme.colorScheme.surface
    val primary = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(0.92f)
                    .heightIn(min = minOf(300.dp, maxHeight * 0.82f), max = maxHeight * 0.82f)
                    .nuvioSheetSurface(
                        backdrop = backdrop,
                        shape = shape,
                        containerColor = surfaceColor,
                    )
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.voice_search_choose_title),
                            color = primary,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (transcript.isNotBlank()) {
                            Text(
                                text = stringResource(Res.string.voice_search_results_subtitle, transcript),
                                color = secondary,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { filterMenuExpanded = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FilterList,
                                contentDescription = stringResource(Res.string.voice_search_filter_button),
                                tint = if (filter == VoiceSearchChoiceFilter.All) secondary else accent,
                            )
                        }
                        DropdownMenu(
                            expanded = filterMenuExpanded,
                            onDismissRequest = { filterMenuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.voice_search_filter_all)) },
                                onClick = {
                                    filter = VoiceSearchChoiceFilter.All
                                    filterMenuExpanded = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.voice_search_filter_movies)) },
                                onClick = {
                                    filter = VoiceSearchChoiceFilter.Movies
                                    filterMenuExpanded = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.voice_search_filter_tv)) },
                                onClick = {
                                    filter = VoiceSearchChoiceFilter.TvShows
                                    filterMenuExpanded = false
                                },
                            )
                        }
                    }
                }

                if (isSearchingLocalCatalogue || isSearchingConnectedSources) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            color = accent,
                            strokeWidth = 1.8.dp,
                        )
                        Text(
                            text = stringResource(
                                if (isSearchingLocalCatalogue) {
                                    Res.string.voice_search_local_search_prompt
                                } else {
                                    Res.string.voice_search_results_loading
                                },
                            ),
                            color = secondary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                } else {
                    Spacer(Modifier.size(8.dp))
                }

                HorizontalDivider(color = primary.copy(alpha = 0.10f))

                when {
                    filteredChoices.isNotEmpty() -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            items(
                                items = filteredChoices,
                                key = { it.identity },
                                contentType = { "voice-search-candidate" },
                            ) { candidate ->
                                VoiceSearchChoiceRow(
                                    candidate = candidate,
                                    onClick = { onSelect(candidate) },
                                )
                            }
                        }
                    }
                    (isSearchingLocalCatalogue || isSearchingConnectedSources) &&
                        filteredChoices.isEmpty() -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            items(
                                items = listOf(0, 1, 2),
                                key = { "voice-search-skeleton-$it" },
                                contentType = { "voice-search-skeleton" },
                            ) {
                                VoiceSearchChoiceSkeletonRow()
                            }
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(Res.string.voice_search_no_filtered_results),
                                color = secondary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                HorizontalDivider(color = primary.copy(alpha = 0.10f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = stringResource(Res.string.voice_search_cancel),
                            color = primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceSearchChoiceRow(
    candidate: VoiceSearchCandidate,
    onClick: () -> Unit,
) {
    val isMovie = candidate.mediaType.equals("movie", ignoreCase = true)
    val mediaType = if (isMovie) {
        stringResource(Res.string.voice_search_media_movie)
    } else {
        stringResource(Res.string.voice_search_media_tv_show)
    }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.onSurface
    val imagePlaceholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
    var artworkState by remember(candidate.identity, candidate.artworkUrl) {
        mutableStateOf(
            if (candidate.artworkUrl.isNullOrBlank()) {
                VoiceSearchArtworkLoadState.Missing
            } else {
                VoiceSearchArtworkLoadState.Loading
            },
        )
    }
    val artworkPresentation = voiceSearchArtworkPresentation(artworkState)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 86.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 124.dp, height = 70.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (artworkPresentation.showImage) {
                AsyncImage(
                    model = candidate.artworkUrl,
                    contentDescription = null,
                    placeholder = imagePlaceholder,
                    error = imagePlaceholder,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    onLoading = { artworkState = VoiceSearchArtworkLoadState.Loading },
                    onSuccess = { artworkState = VoiceSearchArtworkLoadState.Loaded },
                    onError = { artworkState = VoiceSearchArtworkLoadState.Failed },
                )
            }
            if (artworkPresentation.showFallback) {
                Icon(
                    imageVector = if (isMovie) Icons.Filled.Movie else Icons.Filled.Tv,
                    contentDescription = null,
                    tint = secondary,
                    modifier = Modifier.size(30.dp),
                )
            }
            if (artworkPresentation.showProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = secondary,
                    strokeWidth = 1.7.dp,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = candidate.title,
                color = primary,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$mediaType  ·  ${candidate.sourceLabel}",
                color = secondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VoiceSearchChoiceSkeletonRow() {
    val placeholder = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 86.dp)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 124.dp, height = 70.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(placeholder),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .heightIn(min = 12.dp, max = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(placeholder),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.52f)
                    .heightIn(min = 9.dp, max = 9.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(placeholder),
            )
        }
    }
}
