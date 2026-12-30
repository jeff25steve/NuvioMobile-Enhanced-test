package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import com.nuvio.app.core.ui.nuvio
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import com.nuvio.app.core.ui.NuvioActionLabel
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.action_delete_confirm_message
import nuvio.composeapp.generated.resources.collections_editor_tmdb_sort
import nuvio.composeapp.generated.resources.compose_settings_page_root
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.downloads_delete_message
import nuvio.composeapp.generated.resources.downloads_delete_title
import nuvio.composeapp.generated.resources.downloads_empty_episodes
import nuvio.composeapp.generated.resources.downloads_empty_message
import nuvio.composeapp.generated.resources.downloads_empty_title
import nuvio.composeapp.generated.resources.downloads_enqueue_requires_wifi
import nuvio.composeapp.generated.resources.downloads_episodes
import nuvio.composeapp.generated.resources.downloads_open_directory
import nuvio.composeapp.generated.resources.downloads_open_directory_failed
import nuvio.composeapp.generated.resources.downloads_pause_all
import nuvio.composeapp.generated.resources.downloads_resume_all
import nuvio.composeapp.generated.resources.downloads_section_active
import nuvio.composeapp.generated.resources.downloads_section_downloaded
import nuvio.composeapp.generated.resources.downloads_show_downloads
import nuvio.composeapp.generated.resources.downloads_titles
import nuvio.composeapp.generated.resources.downloads_watched_count
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_specials
import nuvio.composeapp.generated.resources.library_sort_added_desc
import nuvio.composeapp.generated.resources.settings_debrid_sort_largest
import nuvio.composeapp.generated.resources.settings_debrid_sort_smallest
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenDetails: (DownloadItem) -> Unit,
    initialShowId: String? = null,
    onNavigateToShow: ((showId: String, title: String) -> Unit)? = null,
    onBackFromShow: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            DownloadsPlatformDownloader.preloadTransferStore()
        }
        DownloadsRepository.ensureLoaded()
    }
    val uiState by DownloadsRepository.uiState.collectAsStateWithLifecycle()
    val watchProgressState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.completedItems.size) {
        DownloadsRepository.markCompletedSeen()
    }

    var selectedShowId by rememberSaveable(initialShowId) { mutableStateOf(initialShowId) }
    var actionsItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var storageOrderName by rememberSaveable { mutableStateOf(DownloadStorageOrder.Original.name) }
    val storageOrder = DownloadStorageOrder.entries.firstOrNull { it.name == storageOrderName }
        ?: DownloadStorageOrder.Original
    val downloadedEntries = remember(uiState.items, storageOrder, selectedShowId) {
        if (selectedShowId == null) uiState.items.downloadedEntries(storageOrder) else emptyList()
    }
    val speeds = rememberDownloadSpeeds(uiState.items)
    val watchStatusOf: (DownloadItem) -> DownloadWatchStatus = remember(watchProgressState, watchedState) {
        { item -> item.watchStatus(watchProgressState) }
    }
    val requiresWifiMessage = stringResource(Res.string.downloads_enqueue_requires_wifi)

    fun resumeOrRetryDownload(downloadId: String) {
        if (DownloadsRepository.resumeDownload(downloadId) == DownloadEnqueueResult.RequiresWifi) {
            NuvioToastController.show(requiresWifiMessage)
        }
    }

    val selectedShowTitle = remember(selectedShowId, uiState.items) {
        selectedShowId?.let { showId ->
            uiState.items.firstOrNull { it.isEpisode && it.parentMetaId == showId }?.title
        }
    }
    val onOpenActions: (DownloadItem) -> Unit = { actionsItemId = it.id }

    PlatformBackHandler(enabled = selectedShowId != null && onBackFromShow == null) {
        selectedShowId = null
    }

    NuvioScreen {
        stickyHeader {
            NuvioScreenHeader(
                title = if (selectedShowId == null) {
                    stringResource(Res.string.compose_settings_root_downloads_title)
                } else {
                    selectedShowTitle ?: stringResource(Res.string.downloads_show_downloads)
                },
                onBack = {
                    if (selectedShowId != null) {
                        onBackFromShow?.invoke() ?: run { selectedShowId = null }
                    } else {
                        onBack()
                    }
                },
                actions = {
                    OpenDownloadsFolderButton(tint = MaterialTheme.nuvio.colors.textPrimary)
                    if (selectedShowId == null && onOpenSettings != null) {
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = stringResource(Res.string.compose_settings_page_root),
                                tint = MaterialTheme.nuvio.colors.textPrimary,
                            )
                        }
                    }
                },
            )
        }

        val showId = selectedShowId
        if (showId == null) {
            downloadsRootContent(
                uiState = uiState,
                entries = downloadedEntries,
                storageOrder = storageOrder,
                onStorageOrderSelected = { storageOrderName = it.name },
                speeds = speeds,
                watchStatusOf = watchStatusOf,
                onPlay = onOpenDownload,
                onOpenShow = { item ->
                    if (onNavigateToShow != null) onNavigateToShow(item.parentMetaId, item.title)
                    else selectedShowId = item.parentMetaId
                },
                onResumeOrRetry = ::resumeOrRetryDownload,
                onOpenActions = onOpenActions,
            )
        } else {
            downloadsShowContent(
                showId = showId,
                episodes = uiState.items,
                speeds = speeds,
                watchStatusOf = watchStatusOf,
                onOpenDownload = onOpenDownload,
                onOpenActions = onOpenActions,
                onResumeOrRetry = ::resumeOrRetryDownload,
            )
        }
    }

    val actionsItem = actionsItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    DownloadActionSheet(
        item = actionsItem,
        watchStatus = actionsItem?.let(watchStatusOf) ?: DownloadWatchStatus(),
        onDismiss = { actionsItemId = null },
        onPlay = { actionsItem?.let(onOpenDownload) },
        onToggleTransfer = { actionsItem?.toggleTransfer() },
        onOpenDetails = { actionsItem?.let(onOpenDetails) },
        onDelete = { deleteItemId = actionsItem?.id },
    )

    val deleteItem = deleteItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    if (deleteItem != null) {
        DeleteDownloadDialog(
            item = deleteItem,
            onConfirm = {
                DownloadsRepository.cancelDownload(deleteItem.id)
                deleteItemId = null
            },
            onDismiss = { deleteItemId = null },
        )
    }
}

private fun LazyListScope.downloadsRootContent(
    uiState: DownloadsUiState,
    entries: List<DownloadedEntry>,
    storageOrder: DownloadStorageOrder,
    onStorageOrderSelected: (DownloadStorageOrder) -> Unit,
    speeds: Map<String, Long>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    onPlay: (DownloadItem) -> Unit,
    onOpenShow: (DownloadItem) -> Unit,
    onResumeOrRetry: (String) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
) {
    val items = uiState.items
    if (items.isEmpty()) {
        item(key = "empty", contentType = "downloads_empty") {
            if (uiState.isLoaded) {
                DownloadsEmptyState(
                    title = stringResource(Res.string.downloads_empty_title),
                    message = stringResource(Res.string.downloads_empty_message),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        }
        return
    }

    val activeItems = items.filter { it.status != DownloadStatus.Completed }

    item(key = "summary", contentType = "downloads_summary") {
        val titleCount = items.distinctBy { it.parentMetaId }.size
        SummaryText(
            listOf(
                pluralStringResource(Res.plurals.downloads_titles, titleCount, titleCount),
                formatBytes(items.sumOf { it.sizeOnDiskBytes }),
            ),
        )
    }

    if (activeItems.isNotEmpty()) {
        item(key = "active_header", contentType = "downloads_section_header") {
            SectionHeader(title = stringResource(Res.string.downloads_section_active))
        }
        items(
            items = activeItems,
            key = { it.id },
            contentType = { "downloads_active_row" },
        ) { item ->
            ActiveDownloadRow(
                item = item,
                speedBytesPerSecond = speeds[item.id],
                inShowPage = false,
                onToggle = {
                    when (item.status) {
                        DownloadStatus.Downloading, DownloadStatus.Queued -> DownloadsRepository.pauseDownload(item.id)
                        DownloadStatus.Paused, DownloadStatus.Failed -> onResumeOrRetry(item.id)
                        DownloadStatus.Completed -> Unit
                    }
                },
                onOpenActions = { onOpenActions(item) },
            )
        }
    }

    if (entries.isNotEmpty()) {
        item(key = "downloaded_header", contentType = "downloads_section_header") {
            DownloadedSectionHeader(entries.size, storageOrder, onStorageOrderSelected)
        }
        items(
            items = entries,
            key = { it.key },
            contentType = { entry ->
                when (entry) {
                    is DownloadedEntry.Movie -> "downloads_movie_row"
                    is DownloadedEntry.Show -> "downloads_show_row"
                }
            },
        ) { entry ->
            when (entry) {
                is DownloadedEntry.Movie -> DownloadedMovieRow(
                    item = entry.item,
                    watchStatus = watchStatusOf(entry.item),
                    onPlay = { onPlay(entry.item) },
                    onOpenActions = { onOpenActions(entry.item) },
                )
                is DownloadedEntry.Show -> DownloadedShowRow(
                    cover = entry.episodes.first(),
                    episodeCount = entry.episodes.size,
                    sizeBytes = entry.knownStorageBytes(),
                    downloadingCount = entry.downloadingCount,
                    onOpen = { onOpenShow(entry.episodes.first()) },
                )
            }
        }
    }
}

private fun LazyListScope.downloadsShowContent(
    showId: String,
    episodes: List<DownloadItem>,
    speeds: Map<String, Long>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
    onResumeOrRetry: (String) -> Unit,
) {
    val showEpisodes = episodes
        .filter { it.parentMetaId == showId }
        .sortedForSeriesDownloads()

    if (showEpisodes.isEmpty()) {
        item(key = "empty", contentType = "downloads_empty") {
            DownloadsEmptyState(title = stringResource(Res.string.downloads_empty_episodes))
        }
        return
    }

    item(key = "summary", contentType = "downloads_summary") {
        val watchedCount = showEpisodes.count { watchStatusOf(it).isWatched }
        SummaryText(
            listOfNotNull(
                pluralStringResource(Res.plurals.downloads_episodes, showEpisodes.size, showEpisodes.size),
                formatBytes(showEpisodes.sumOf { it.sizeOnDiskBytes }),
                stringResource(Res.string.downloads_watched_count, watchedCount).takeIf { watchedCount > 0 },
            ),
        )
    }

    showEpisodes
        .groupBy { it.seasonNumber ?: 0 }
        .toList()
        .sortedWith(
            compareBy<Pair<Int, List<DownloadItem>>> { (season, _) -> if (season == 0) 0 else 1 }
                .thenBy { (season, _) -> if (season == 0) 0 else season },
        )
        .forEach { (season, seasonEpisodes) ->
            item(key = "season_$season", contentType = "downloads_season_header") {
                SectionHeader(
                    title = if (season == 0) {
                        stringResource(Res.string.episodes_specials)
                    } else {
                        stringResource(Res.string.episodes_season, season)
                    },
                    detail = listOf(
                        pluralStringResource(Res.plurals.downloads_episodes, seasonEpisodes.size, seasonEpisodes.size),
                        formatBytes(seasonEpisodes.sumOf { it.sizeOnDiskBytes }),
                    ).joinToString(DownloadTextSeparator),
                )
            }
            items(
                items = seasonEpisodes,
                key = { it.id },
                contentType = { item ->
                    if (item.status == DownloadStatus.Completed) {
                        "downloads_completed_episode"
                    } else {
                        "downloads_active_episode"
                    }
                },
            ) { item ->
                if (item.status == DownloadStatus.Completed) {
                    DownloadedEpisodeRow(
                        item = item,
                        watchStatus = watchStatusOf(item),
                        onPlay = { onOpenDownload(item) },
                        onOpenActions = { onOpenActions(item) },
                    )
                } else {
                    ActiveDownloadRow(
                        item = item,
                        speedBytesPerSecond = speeds[item.id],
                        inShowPage = true,
                        onToggle = {
                            when (item.status) {
                                DownloadStatus.Downloading, DownloadStatus.Queued -> DownloadsRepository.pauseDownload(item.id)
                                DownloadStatus.Paused, DownloadStatus.Failed -> onResumeOrRetry(item.id)
                                DownloadStatus.Completed -> Unit
                            }
                        },
                        onOpenActions = { onOpenActions(item) },
                    )
                }
            }
        }
}

@Composable
private fun SummaryText(parts: List<String>) {
    Text(
        text = parts.joinToString(DownloadTextSeparator),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textSecondary,
    )
}

@Composable
internal fun DownloadedSectionHeader(
    entryCount: Int,
    order: DownloadStorageOrder,
    onOrderSelected: (DownloadStorageOrder) -> Unit,
) {
    val trailing: (@Composable () -> Unit)? = if (entryCount > 1) {
        {
            var expanded by remember { mutableStateOf(false) }
            val sortLabel = stringResource(Res.string.collections_editor_tmdb_sort)
            val orderLabel = downloadStorageOrderLabel(order)
            Box {
                IconButton(
                    onClick = { expanded = true },
                    modifier = Modifier.size(48.dp).testTag("downloads_storage_sort").semantics {
                        stateDescription = orderLabel
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = sortLabel,
                        tint = MaterialTheme.nuvio.colors.textSecondary,
                    )
                }
                Menu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.testTag("downloads_storage_sort_menu"),
                ) {
                    DownloadStorageOrder.entries.forEach { choice ->
                        val isSelected = choice == order
                        MenuItem(
                            text = downloadStorageOrderLabel(choice),
                            selected = isSelected,
                            modifier = Modifier
                                .testTag("downloads_storage_sort_${choice.name.lowercase()}")
                                .semantics { selected = isSelected },
                            onClick = {
                                expanded = false
                                onOrderSelected(choice)
                            },
                        )
                    }
                }
            }
        }
    } else null
    SectionHeader(
        title = stringResource(Res.string.downloads_section_downloaded),
        modifier = Modifier.testTag("downloads_storage_sort_header"),
        trailing = trailing,
    )
}

@Composable
private fun downloadStorageOrderLabel(order: DownloadStorageOrder): String =
    stringResource(
        when (order) {
            DownloadStorageOrder.Original -> Res.string.library_sort_added_desc
            DownloadStorageOrder.Largest -> Res.string.settings_debrid_sort_largest
            DownloadStorageOrder.Smallest -> Res.string.settings_debrid_sort_smallest
        },
    )

@Composable
private fun SectionHeader(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = if (trailing == null) 12.dp else 0.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = if (trailing != null) Modifier.weight(1f) else Modifier,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.nuvio.colors.textSecondary,
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun DownloadsEmptyState(
    title: String,
    message: String? = null,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NuvioTokens.Space.s24, vertical = NuvioTokens.Space.s64),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = NuvioTokens.Space.s8)
                .size(NuvioTokens.Space.s64)
                .clip(tokens.shapes.avatar)
                .background(tokens.colors.surfaceCard),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.size(NuvioTokens.Icon.xl),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DeleteDownloadDialog(
    item: DownloadItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = listOfNotNull(item.title, item.episodeCode()).joinToString(" ")
    val sizeBytes = item.sizeOnDiskBytes
    NuvioStatusModal(
        title = stringResource(Res.string.downloads_delete_title, name),
        message = if (sizeBytes > 0L) {
            stringResource(Res.string.downloads_delete_message, formatBytes(sizeBytes))
        } else {
            stringResource(Res.string.action_delete_confirm_message)
        },
        isVisible = true,
        destructive = true,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

private fun DownloadItem.toggleTransfer() {
    when (status) {
        DownloadStatus.Downloading, DownloadStatus.Queued -> DownloadsRepository.pauseDownload(id)
        DownloadStatus.Paused, DownloadStatus.Failed -> DownloadsRepository.resumeDownload(id)
        DownloadStatus.Completed -> Unit
    }
}
