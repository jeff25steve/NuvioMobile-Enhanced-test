package com.nuvio.app.features.details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DuplicateSafeLazyKeysCache
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.PosterGridTile
import com.nuvio.app.features.home.components.rememberPosterGridColumnCount
import com.nuvio.app.features.home.stableKey
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.credit_rail_loaded_title_count
import nuvio.composeapp.generated.resources.credit_catalogue_page_title_count
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A local, adaptive view of the caller's already admitted credit rail. No
 * provider search or copied metadata list is retained here. Optional caller-owned
 * paging controls only navigate the admitted bounded catalogue window.
 * The caller remains responsible for current-owner/consent admission on clicks.
 */
@Composable
internal fun CreditRailGrid(
    title: String,
    subtitle: String,
    items: List<MetaPreview>,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onBack: () -> Unit,
    onOpenMeta: (MetaPreview) -> Unit,
    modifier: Modifier = Modifier,
    pageIdentity: Any? = null,
    pageCountOnly: Boolean = false,
    emptyPageMessage: String? = null,
    pageFooter: (@Composable () -> Unit)? = null,
    headerContent: (@Composable () -> Unit)? = null,
) {
    val keyCache = remember { DuplicateSafeLazyKeysCache<MetaPreview> { it.stableKey() } }
    val keyedItems = keyCache.getOrCreate(items)
    val state = rememberLazyGridState()
    LaunchedEffect(pageIdentity) { if (pageIdentity != null) state.scrollToItem(0) }
    val posterStyle = rememberPosterCardStyleUiState()
    val largeText = LocalDensity.current.fontScale >= 1.5f
    val count = pluralStringResource(
        if (pageCountOnly) Res.plurals.credit_catalogue_page_title_count else Res.plurals.credit_rail_loaded_title_count,
        items.size, items.size,
    )
    val detail = listOfNotNull(count, subtitle.takeIf { it.isNotBlank() }).joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("credit_rail_screen")
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconButton(
                onClick = onBack,
                // Constrain the actual semantic/clickable component, not merely
                // Material's expanded hit slop around a smaller visual box.
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("credit_rail_back"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.action_back),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    modifier = Modifier.fillMaxWidth().testTag("credit_rail_title"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detail,
                    modifier = Modifier.fillMaxWidth().testTag("credit_rail_detail"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (largeText) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        headerContent?.invoke()
        if (items.isEmpty() && emptyPageMessage != null) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(emptyPageMessage, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val columns = rememberPosterGridColumnCount(maxWidth, LocalDensity.current.fontScale)
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = state,
                modifier = Modifier.fillMaxSize().testTag("credit_rail_grid"),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp,
                    bottom = if (pageFooter == null) nuvioSafeBottomPadding(24.dp) else 12.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(
                    items = keyedItems,
                    key = { it.lazyKey },
                    contentType = { "credit_rail_poster" },
                ) { entry ->
                    // Keep the existing accessible poster/title actions, missing-art
                    // fallback, watched overlay and poster appearance. Only visible
                    // grid cells participate, rather than composing every rail title.
                    val item = entry.value
                    val openItem = { onOpenMeta(item) }
                    PosterGridTile(
                        item = item,
                        cornerRadiusDp = posterStyle.cornerRadiusDp,
                        hideLabels = posterStyle.hideLabelsEnabled,
                        modifier = Modifier.fillMaxWidth(),
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        onClick = openItem,
                        onTitleClick = openItem,
                    )
                }
            }
        }
        pageFooter?.invoke()
    }
}
