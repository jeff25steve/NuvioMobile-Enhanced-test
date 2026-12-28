package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.features.details.MetaCompany
import com.nuvio.app.features.details.MetaDetails
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class DetailProductionKind {
    NETWORKS,
    PRODUCTION_COMPANIES,
}

internal data class DetailProductionGroup(
    val kind: DetailProductionKind,
    val items: List<MetaCompany>,
)

internal fun detailProductionGroups(meta: MetaDetails): List<DetailProductionGroup> {
    val isSeriesLike = when (meta.type.trim().lowercase()) {
        "series", "tv", "show", "tvshow" -> true
        else -> meta.videos.any { it.season != null || it.episode != null }
    }
    return buildList {
        if (isSeriesLike) {
            if (meta.networks.isNotEmpty()) {
                add(DetailProductionGroup(DetailProductionKind.NETWORKS, meta.networks))
            }
            if (meta.productionCompanies.isNotEmpty()) {
                add(DetailProductionGroup(DetailProductionKind.PRODUCTION_COMPANIES, meta.productionCompanies))
            }
        } else {
            val hasProductionCompanies = meta.productionCompanies.isNotEmpty()
            val items = if (hasProductionCompanies) meta.productionCompanies else meta.networks
            if (items.isNotEmpty()) {
                add(
                    DetailProductionGroup(
                        kind = if (hasProductionCompanies) {
                            DetailProductionKind.PRODUCTION_COMPANIES
                        } else {
                            DetailProductionKind.NETWORKS
                        },
                        items = items,
                    ),
                )
            }
        }
    }
}

internal data class DetailProductionChipProjection(
    val primary: List<MetaCompany>,
    val overflow: List<MetaCompany>,
)

internal fun detailProductionChipProjection(type: String, items: List<MetaCompany>): DetailProductionChipProjection {
    // Match the existing compact movie logo priority, but retain every remaining entity.
    val ordered = if (type == "movie") items.sortedBy { it.logo.isNullOrBlank() } else items
    val primaryCount = minOf(6, ordered.size)
    return DetailProductionChipProjection(
        primary = ordered.subList(0, primaryCount),
        overflow = ordered.subList(primaryCount, ordered.size),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailProductionSection(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    onCompanyClick: ((MetaCompany, String) -> Unit)? = null,
) {
    val groups = detailProductionGroups(meta)
    if (groups.isEmpty()) return

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        groups.forEach { group ->
            val isNetworkGroup = group.kind == DetailProductionKind.NETWORKS
            val entityKind = if (isNetworkGroup) "network" else "company"
            val projection = remember(meta.type, group.items) { detailProductionChipProjection(meta.type, group.items) }
            var expanded by remember(meta.type, meta.id, group.kind) { mutableStateOf(false) }
            if (projection.primary.isNotEmpty()) {
                val sectionTitle = if (isNetworkGroup) {
                    stringResource(Res.string.details_networks)
                } else {
                    stringResource(Res.string.meta_section_production_title)
                }
                DetailSection(
                    title = sectionTitle,
                    showHeader = showHeader,
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val chipHeight = when {
                            maxWidth >= 1024.dp -> 44.dp
                            maxWidth >= 720.dp -> 40.dp
                            else -> 36.dp
                        }
                        val logoWidth = when {
                            maxWidth >= 1024.dp -> 72.dp
                            maxWidth >= 720.dp -> 68.dp
                            else -> 64.dp
                        }
                        val logoHeight = when {
                            maxWidth >= 1024.dp -> 26.dp
                            maxWidth >= 720.dp -> 24.dp
                            else -> 22.dp
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                projection.primary.forEach { item ->
                                    ProductionChip(
                                        item = item,
                                        chipHeight = chipHeight,
                                        logoWidth = logoWidth,
                                        logoHeight = logoHeight,
                                        onClick = if (onCompanyClick != null && item.name.isNotBlank()) {
                                            { onCompanyClick(item, entityKind) }
                                        } else null,
                                    )
                                }
                            }
                            if (projection.overflow.isNotEmpty()) {
                                if (expanded) {
                                    // Additional companies are lazy, even for long metadata-provider lists.
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth().testTag("production-overflow-$entityKind"),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        itemsIndexed(
                                            items = projection.overflow,
                                            key = { index, item -> "${item.tmdbId}:${item.wikiId}:${item.name}:$index" },
                                        ) { _, item ->
                                            ProductionChip(
                                                item = item,
                                                chipHeight = chipHeight,
                                                logoWidth = logoWidth,
                                                logoHeight = logoHeight,
                                                onClick = if (onCompanyClick != null && item.name.isNotBlank()) {
                                                    { onCompanyClick(item, entityKind) }
                                                } else null,
                                            )
                                        }
                                    }
                                }
                                val actionLabel = stringResource(
                                    if (expanded) Res.string.details_show_less else Res.string.details_show_more,
                                )
                                TextButton(
                                    onClick = { expanded = !expanded },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("production-more-$entityKind")
                                        .semantics { contentDescription = "$sectionTitle, $actionLabel" },
                                ) {
                                    Text(actionLabel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductionChip(
    item: MetaCompany,
    chipHeight: androidx.compose.ui.unit.Dp,
    logoWidth: androidx.compose.ui.unit.Dp,
    logoHeight: androidx.compose.ui.unit.Dp,
    onClick: (() -> Unit)? = null,
) {
    val failed = remember(item.logo) { mutableStateOf(false) }
    val showLogo = !item.logo.isNullOrBlank() && !failed.value
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (showLogo) ProductionChipBackground else MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .heightIn(min = chipHeight),
        contentAlignment = Alignment.Center,
    ) {
        if (showLogo) {
            AsyncImage(
                model = item.logo,
                contentDescription = item.name,
                modifier = Modifier
                    .width(logoWidth)
                    .height(logoHeight),
                contentScale = ContentScale.Fit,
                onError = { failed.value = true },
            )
        } else {
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val ProductionChipBackground = androidx.compose.ui.graphics.Color(0xE6F5F5F5)
