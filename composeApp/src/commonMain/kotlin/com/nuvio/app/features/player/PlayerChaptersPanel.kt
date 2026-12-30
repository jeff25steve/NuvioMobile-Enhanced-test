package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The file's chapters, from the right edge like the sources and episodes panels. The list opens
 * scrolled to the chapter playing; tapping a chapter seeks to its start.
 */
@Composable
internal fun PlayerChaptersPanel(
    visible: Boolean,
    chapters: List<PlayerChapter>,
    positionMs: Long,
    durationMs: Long,
    onChapterSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentIndex = PlayerChapters.indexAt(chapters, positionMs)
    val listState = rememberLazyListState()
    val currentKey = chapters.getOrNull(currentIndex)?.startMs
    val currentOutsideViewport by remember(visible, currentKey, chapters.size, listState) {
        derivedStateOf { visible && listState.currentChapterOffscreen(currentKey, chapters.size) }
    }
    val latestIndex by rememberUpdatedState(currentIndex)
    val latestChapters by rememberUpdatedState(chapters)
    val latestVisible by rememberUpdatedState(visible)
    // An explicit return belongs to one open panel lifetime, not a later reopen.
    var returnRequest by remember(visible) { mutableIntStateOf(0) }
    var handledReturn by remember(visible) { mutableIntStateOf(0) }

    LaunchedEffect(visible, chapters.isNotEmpty()) {
        if (visible && latestChapters.isNotEmpty()) {
            // A large-text/short viewport may show only one chapter row.
            // Start on the playing chapter rather than assuming its predecessor fits too.
            listState.scrollToItem(latestIndex.coerceAtLeast(0))
        }
    }

    LaunchedEffect(visible, chapters, returnRequest) {
        if (!visible || returnRequest == handledReturn) return@LaunchedEffect
        handledReturn = returnRequest
        val index = latestIndex
        val current = latestChapters.getOrNull(index) ?: return@LaunchedEffect
        if (latestVisible && listState.currentChapterOffscreen(current.startMs, latestChapters.size)) {
            listState.scrollToItem(index)
        }
    }

    val tokens = MaterialTheme.nuvio
    val backgroundInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }

    PlatformBackHandler(enabled = visible, onBack = onDismiss)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(160)),
        modifier = modifier,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f))
                .clickable(
                    interactionSource = backgroundInteraction,
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            val layout = playerChapterPanelLayout(maxWidth.value, maxHeight.value, LocalDensity.current.fontScale)
            val panelWidth = layout.widthDp.dp
            val panelHeight = layout.heightDp.dp
            val shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)

            AnimatedVisibility(
                visible = visible,
                enter = slideInHorizontally(tween(250)) { it },
                exit = slideOutHorizontally(tween(200)) { it },
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Column(
                    modifier = Modifier
                        .width(panelWidth)
                        .height(panelHeight)
                        .testTag("player_chapters_panel")
                        .playerLiquidGlass(
                            isControl = false,
                            shape = shape,
                            blurRadius = 24.dp,
                            refractionHeight = 10.dp,
                            refractionAmount = 18.dp,
                            tint = PlayerGlassTint,
                            fallback = tokens.colors.surfaceElevated,
                            backdropOpacity = 1f,
                        )
                        .clickable(
                            interactionSource = panelInteraction,
                            indication = null,
                            onClick = {},
                        )
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.End))
                        .padding(16.dp),
                ) {
                    PlayerPanelHeader(
                        title = stringResource(Res.string.compose_player_panel_chapters, chapters.size),
                    ) {
                        if (currentOutsideViewport && layout.inlineReturnAction) {
                            IconButton(
                                onClick = { returnRequest++ },
                                modifier = Modifier.size(48.dp).testTag("player_chapter_return_current"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = stringResource(Res.string.compose_player_current_chapter),
                                    tint = tokens.colors.textPrimary,
                                )
                            }
                        }
                        PlayerDialogButton(
                            label = stringResource(Res.string.action_close),
                            onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    if (currentOutsideViewport && !layout.inlineReturnAction) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            PlayerDialogButton(
                                label = stringResource(Res.string.compose_player_current_chapter),
                                onClick = { returnRequest++ },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("player_chapter_return_current"),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth().testTag("player_chapter_list"),
                    ) {
                        itemsIndexed(chapters, key = { _, chapter -> chapter.startMs }) { index, chapter ->
                            val endMs = chapters.getOrNull(index + 1)?.startMs ?: durationMs
                            val isCurrent = index == currentIndex
                            ChapterRow(
                                number = index + 1,
                                chapter = chapter,
                                isCurrent = isCurrent,
                                progress = if (isCurrent && endMs > chapter.startMs) {
                                    ((positionMs - chapter.startMs).toFloat() / (endMs - chapter.startMs)).coerceIn(0f, 1f)
                                } else {
                                    null
                                },
                                remainingMs = if (isCurrent) (endMs - positionMs).coerceAtLeast(0L) else null,
                                stack = layout.stackRows,
                                onClick = { onChapterSelected(index) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListState.currentChapterOffscreen(startMs: Long?, expectedCount: Int): Boolean {
    if (startMs == null || expectedCount <= 0) return false
    val info = layoutInfo
    if (info.totalItemsCount != expectedCount) return false
    var anyVisible = false
    for (row in info.visibleItemsInfo) {
        if (!chapterRowIntersectsViewport(row.offset, row.size, info.viewportStartOffset, info.viewportEndOffset)) continue
        anyVisible = true
        if (row.key == startMs) return false
    }
    return anyVisible
}

@Composable
private fun ChapterRow(
    number: Int,
    chapter: PlayerChapter,
    isCurrent: Boolean,
    progress: Float?,
    remainingMs: Long?,
    stack: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("player_chapter_row_${chapter.startMs}")
            .clip(shape)
            .background(Color.White.copy(alpha = 0.08f))
            .then(if (isCurrent) Modifier.border(2.dp, tokens.colors.focusRing, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                if (isCurrent) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = number.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.colors.textMuted,
                    )
                }
            }
            val title = chapter.title?.takeIf { it.isNotBlank() }
                ?: stringResource(Res.string.compose_player_chapter_number, number)
            val start = formatPlaybackTime(chapter.startMs)
            if (stack) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isCurrent) accent else tokens.colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = start,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.colors.textSecondary,
                    )
                }
            } else {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isCurrent) accent else tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = start,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textSecondary,
                )
            }
        }
        if (progress != null && remainingMs != null) {
            Spacer(Modifier.height(8.dp))
            val remaining = stringResource(Res.string.compose_player_chapter_remaining, formatPlaybackTime(remainingMs))
            if (stack) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChapterProgressBar(progress, accent, Modifier.fillMaxWidth())
                    Text(remaining, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted)
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(start = 40.dp),
                ) {
                    ChapterProgressBar(progress, accent, Modifier.weight(1f))
                    Text(remaining, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted)
                }
            }
        }
    }
}

@Composable
private fun ChapterProgressBar(progress: Float, accent: Color, modifier: Modifier) {
    Box(
        modifier = modifier
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.2f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress)
                .background(accent),
        )
    }
}
