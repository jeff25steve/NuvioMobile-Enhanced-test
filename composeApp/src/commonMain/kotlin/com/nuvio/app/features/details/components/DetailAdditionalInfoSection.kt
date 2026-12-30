package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.format.formatUsdAmountForDisplay
import com.nuvio.app.core.i18n.localizedMediaStatusLabel
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.formatRuntimeForDisplay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

// Provider metadata fields are not individually capped by every source. Do not
// increase the existing layout cost for exceptionally large raw values.
private const val MAX_FULL_DETAIL_FACT_CODE_UNITS = 1_024
// A short raw string can still contain hundreds of explicit line breaks.
private const val MAX_FULL_DETAIL_FACT_LINES = 24

@Composable
fun DetailAdditionalInfoSection(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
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
    if (rows.isEmpty()) return

    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
    DetailSection(
        title = title,
        modifier = modifier,
        showHeader = showHeader,
    ) {
        rows.forEachIndexed { index, (label, value) ->
            DetailInfoRow(
                label = label,
                value = value,
                showDivider = index < rows.lastIndex,
                textMeasurer = textMeasurer,
            )
        }
    }
}

@Composable
private fun DetailInfoRow(
    label: String,
    value: String,
    showDivider: Boolean,
    textMeasurer: TextMeasurer,
) {
    val labelStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
    val valueStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    val labelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
    val valueColor = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current
    val gapPx = with(density) { 16.dp.roundToPx() }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val widthPx = constraints.maxWidth
            val stack = if (value.length > MAX_FULL_DETAIL_FACT_CODE_UNITS || !constraints.hasBoundedWidth) {
                false
            } else if (widthPx <= gapPx) {
                true
            } else remember(label, value, labelStyle, valueStyle, widthPx, gapPx, textMeasurer) {
                val measuredLabel = textMeasurer.measure(
                    text = AnnotatedString(label),
                    style = labelStyle,
                    maxLines = 1,
                    constraints = Constraints(maxWidth = widthPx),
                )
                val valueWidth = widthPx - measuredLabel.size.width - gapPx
                if (measuredLabel.hasVisualOverflow || valueWidth <= 0) true
                else {
                    val measuredValue = textMeasurer.measure(
                        text = AnnotatedString(value),
                        style = valueStyle.copy(textAlign = TextAlign.End),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(minWidth = valueWidth, maxWidth = valueWidth),
                    )
                    measuredValue.hasVisualOverflow ||
                        (0 until measuredValue.lineCount).any(measuredValue::isLineEllipsized)
                }
            }

            if (stack) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(text = label, style = labelStyle, color = labelColor)
                    Text(
                        text = value,
                        modifier = Modifier.fillMaxWidth(),
                        style = valueStyle,
                        color = valueColor,
                        textAlign = TextAlign.Start,
                        maxLines = MAX_FULL_DETAIL_FACT_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                // Keep the existing compact geometry when both facts fit, and
                // the existing bounded presentation for pathological raw values.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = label, style = labelStyle, color = labelColor)
                    Text(
                        text = value,
                        modifier = Modifier.weight(1f).padding(start = 16.dp),
                        style = valueStyle,
                        color = valueColor,
                        textAlign = TextAlign.End,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
