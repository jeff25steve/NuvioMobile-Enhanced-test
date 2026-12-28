package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.format.formatUsdAmountForDisplay
import com.nuvio.app.core.i18n.localizedMediaStatusLabel
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.detailSupplementalFacts
import com.nuvio.app.features.details.formatRuntimeForDisplay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun DetailAdditionalInfoSection(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    showWebsite: Boolean = false,
    canOpenWebsite: () -> Boolean = { false },
) {
    val isSeriesLike = meta.type == "series" || meta.videos.any { it.season != null || it.episode != null }
    val title = if (isSeriesLike) {
        stringResource(Res.string.details_show_details)
    } else {
        stringResource(Res.string.details_movie_details)
    }
    val rows = buildList {
        meta.status?.let {
            add(stringResource(Res.string.details_status) to localizedMediaStatusLabel(it, isSeriesLike))
        }
        meta.releaseInfo?.let {
            add(stringResource(Res.string.details_release_info) to formatReleaseDateForDisplay(it))
        }
        formatRuntimeForDisplay(meta.runtime)?.let {
            add(stringResource(Res.string.details_runtime) to it)
        }
        meta.ageRating?.let { add(stringResource(Res.string.details_certification) to it) }
        meta.country?.let { add(stringResource(Res.string.details_origin_country) to it) }
        meta.language?.let {
            add(stringResource(Res.string.details_original_language) to it.uppercase())
        }
        formatUsdAmountForDisplay(meta.budget)?.let {
            add(stringResource(Res.string.details_budget) to it)
        }
        formatUsdAmountForDisplay(meta.revenue)?.let {
            add(stringResource(Res.string.details_revenue) to it)
        }
    }
    val supplemental = remember(meta.genres, meta.awards, meta.website, showWebsite) {
        detailSupplementalFacts(meta, includeWebsite = showWebsite)
    }
    val fullRows = buildList {
        supplemental.genreText?.let { add(stringResource(Res.string.library_filter_genre) to it) }
        supplemental.awardsText?.let { add(stringResource(Res.string.details_additional_awards_label) to it) }
    }
    val rowCount = rows.size + fullRows.size + if (supplemental.websiteUrl != null) 1 else 0
    if (rowCount == 0) return
    val uriHandler = LocalUriHandler.current

    DetailSection(
        title = title,
        modifier = modifier,
        showHeader = showHeader,
    ) {
        rows.forEachIndexed { index, (label, value) ->
            DetailInfoRow(
                label = label,
                value = value,
                showDivider = index < rowCount - 1,
            )
        }
        fullRows.forEachIndexed { index, (label, value) ->
            DetailInfoRow(
                label = label,
                value = value,
                showDivider = rows.size + index < rowCount - 1,
                expandable = true,
            )
        }
        supplemental.websiteUrl?.let { url ->
            DetailInfoRow(
                label = stringResource(Res.string.details_additional_website_label),
                value = url.substringAfter("://").substringBefore('/'),
                showDivider = false,
                onClick = { if (canOpenWebsite()) runCatching { uriHandler.openUri(url) } },
            )
        }
    }
}

@Composable
private fun DetailInfoRow(
    label: String,
    value: String,
    showDivider: Boolean,
    expandable: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    androidx.compose.foundation.layout.Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                fontWeight = FontWeight.SemiBold,
            )
            when {
                onClick != null -> Box(
                    modifier = Modifier.weight(1f).padding(start = 16.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    TextButton(onClick = onClick) {
                        Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                expandable -> ExpandableDescription(
                    text = value,
                    collapsedMaxLines = 2,
                    modifier = Modifier.weight(1f).padding(start = 16.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.End,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                else -> Text(
                    text = value,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
            )
        }
    }
}
