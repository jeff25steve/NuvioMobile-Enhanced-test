package com.nuvio.app.features.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.i18n.localizedMediaStatusLabel
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundColor
import com.nuvio.app.features.details.components.DetailHeroMetaBadge
import com.nuvio.app.features.details.components.ImdbRatingSourceLabel
import com.nuvio.app.features.details.components.ImdbYellow
import com.nuvio.app.features.details.components.RatingsRow
import com.nuvio.app.features.details.components.RatingValueContrast
import com.nuvio.app.features.details.parseRuntimeMinutes
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.homeHeroReleaseInfo
import com.nuvio.app.features.home.resolveHomeHeroRatings
import com.nuvio.app.features.home.HOME_HERO_RATING_LIMIT
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_runtime_hours_minutes
import nuvio.composeapp.generated.resources.details_runtime_hours_only
import nuvio.composeapp.generated.resources.details_runtime_minutes_only
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import org.jetbrains.compose.resources.stringResource


@Composable
internal fun HomeHeroMetaRows(
    item: MetaPreview,
    isTablet: Boolean,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
    ratingOrder: List<String> = emptyList(),
    compact: Boolean = false,
    inlineGenre: Boolean = true,
) {
    val type = item.type.trim().lowercase()
    val isSeries = type == "series" || type == "tv"
    val typeLabel = when (type) {
        "movie" -> stringResource(Res.string.media_movie)
        "series", "tv" -> stringResource(Res.string.media_series)
        else -> item.type.trim().takeIf { it.isNotBlank() }?.replaceFirstChar(Char::uppercase)
    }
    val genre = if (inlineGenre) item.genres.firstOrNull { it.isNotBlank() }?.trim() else null
    val runtime = heroRuntimeForDisplay(item.runtime)
    val releaseInfo = remember(item.releaseInfo, item.rawReleaseDate, item.type) { item.homeHeroReleaseInfo() }
    val release = releaseInfo?.let(::formatReleaseDateForDisplay)
    val status = item.status?.trim()?.takeIf { it.isNotBlank() }
        ?.let { localizedMediaStatusLabel(it, isSeries).uppercase() }
    val badges = listOfNotNull(item.ageRating?.trim()?.takeIf { it.isNotBlank() }, status)
    val language = item.language?.trim()?.takeIf { it.isNotBlank() }?.uppercase()
    val ratingPresentation = remember(item.imdbRating, item.externalRatings, item.homeHeroAddonRatings,
        showImdbRating, showMdbListRatings, ratingOrder) {
        resolveHomeHeroRatings(item, showImdbRating, showMdbListRatings, ratingOrder)
    }
    val ratings = ratingPresentation.ratings
    val imdbRating = ratingPresentation.nativeImdb
    // Keep a movie's standalone IMDb score with its facts even when age/status
    // or language arrives later. Actual measured width decides whether it wraps.
    // Preserve the established series and other-type secondary-row hierarchy.
    val primaryImdbRating = imdbRating?.takeIf {
        type == "movie" || (!compact && !isSeries && badges.isEmpty())
    }
    val secondaryImdbRating = imdbRating?.takeIf { primaryImdbRating == null }
    val primaryFacts = listOfNotNull(typeLabel, genre, runtime, release)
    val horizontalAlignment = if (isTablet) Alignment.Start else Alignment.CenterHorizontally
    val expandCompactGaps = compact && !isTablet && LocalDensity.current.fontScale >= 1.3f
    val hasSecondary = badges.isNotEmpty() || secondaryImdbRating != null || language != null
    val background = MaterialTheme.colorScheme.background
    val onBackground = MaterialTheme.colorScheme.onBackground
    val wash = LocalDynamicArtworkBackgroundColor.current
    val ratingContrast = remember(background, wash, onBackground) {
        RatingValueContrast(background, wash, onBackground)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Preserve the regular layout's explicit row hierarchy, but let
        // individual facts wrap at actual measured width, even with localized
        // long dates, genres or large accessibility text. Draw separators only
        // between facts on the same row, never at the start of a wrapped row.
        if (primaryFacts.isNotEmpty() || primaryImdbRating != null) {
            HeroMetaFactFlow(
                isTablet = isTablet,
                gap = if (compact) 3.dp else 8.dp,
                expandCompactGaps = expandCompactGaps,
            ) {
                primaryFacts.forEach { fact ->
                    HeroMetaFact(compact = compact) { HeroMetaText(text = fact) }
                }
                primaryImdbRating?.let {
                    HeroMetaFact(compact = compact) {
                        HeroImdbRating(rating = it, valueContrast = ratingContrast)
                    }
                }
            }
        }
        if (hasSecondary) {
            HeroMetaFactFlow(
                isTablet = isTablet,
                // Compact secondary badges have less width; keep the rhythm
                // but allow a whole fact to wrap without a stranded dot.
                gap = if (compact) 2.dp else 8.dp,
                expandCompactGaps = expandCompactGaps,
            ) {
                if (badges.isNotEmpty()) HeroMetaFact(compact = compact) {
                    HeroStatusBadge(badges, isTablet)
                }
                secondaryImdbRating?.let {
                    HeroMetaFact(compact = compact) {
                        HeroImdbRating(rating = it, valueContrast = ratingContrast)
                    }
                }
                language?.let {
                    HeroMetaFact(compact = compact) {
                        HeroMetaText(text = it)
                    }
                }
            }
        }

        if (ratings.isNotEmpty()) {
            RatingsRow(
                ratings = ratings,
                maxItems = HOME_HERO_RATING_LIMIT - if (imdbRating != null) 1 else 0,
                order = ratingOrder,
                wrap = true,
                wrapAlignment = horizontalAlignment,
                valueContrast = ratingContrast,
            )
        }
    }
}

// Use Compose's localized resources directly rather than blocking the UI
// thread through the synchronous details formatter's runBlocking bridge.
@Composable
private fun heroRuntimeForDisplay(rawRuntime: String?): String? {
    val normalized = rawRuntime?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val totalMinutes = remember(normalized) { parseRuntimeMinutes(normalized) } ?: return normalized
    if (totalMinutes <= 0) return null
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> stringResource(Res.string.details_runtime_hours_minutes, hours, minutes)
        hours > 0 -> stringResource(Res.string.details_runtime_hours_only, hours)
        else -> stringResource(Res.string.details_runtime_minutes_only, minutes)
    }
}

/**
 * The small fact flow has at most five primary and three secondary entries.
 * Each marker is measured independently of its fact, then is placed only
 * between facts on the same row. The next fact can use the full row width
 * after wrapping, including large and localized text, without a leading dot.
 */
@Composable
private fun HeroMetaFactFlow(
    isTablet: Boolean,
    gap: Dp,
    expandCompactGaps: Boolean,
    content: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = content,
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val spacing = gap.roundToPx().coerceAtLeast(0)
        val maxExtraSpacing = if (expandCompactGaps) 1.dp.roundToPx().coerceAtLeast(0) else 0
        val verticalSpacing = 6.dp.roundToPx()
        val rows = mutableListOf<HeroFactRow>()
        var row = HeroFactRow()
        var index = 0
        while (index < measurables.size) {
            val dot = measurables[index++].measure(childConstraints)
            val fact = measurables[index++].measure(childConstraints)
            if (row.entries.isNotEmpty()) {
                val required = row.width.toLong() + 2L * spacing + dot.width + fact.width
                if (required > constraints.maxWidth) {
                    rows += row
                    row = HeroFactRow()
                } else {
                    row.add(dot, spacing)
                    row.add(fact, spacing)
                    continue
                }
            }
            row.add(fact, 0)
        }
        if (row.entries.isNotEmpty()) rows += row
        val width = constraints.constrainWidth(rows.maxOfOrNull { it.width } ?: 0)
        val contentHeight = rows.sumOf { it.height } + verticalSpacing * (rows.size - 1).coerceAtLeast(0)
        val height = constraints.constrainHeight(contentHeight)
        layout(width, height) {
            var top = 0
            rows.forEach { line ->
                // At enlarged phone text sizes, breathe a little around the
                // visual dots, but only spend slack already left in this row.
                // Packing and child constraints are unchanged, so this cannot
                // force an additional line or clip a fact to gain spacing.
                val gapCount = (line.entries.size - 1).coerceAtLeast(0)
                val extra = heroMetaExtraSpacing(width, line.width, gapCount, maxExtraSpacing)
                val expandedWidth = line.width + gapCount * extra
                val start = if (isTablet) 0 else ((width - expandedWidth) / 2).coerceAtLeast(0)
                line.entries.forEachIndexed { index, (child, left) ->
                    child.placeRelative(start + left + index * extra, top + (line.height - child.height) / 2)
                }
                top += line.height + verticalSpacing
            }
        }
    }
}

/** Extra spacing can never consume more than the already measured row's spare pixels. */
internal fun heroMetaExtraSpacing(containerWidth: Int, rowWidth: Int, gapCount: Int, maxExtra: Int): Int {
    if (gapCount <= 0 || maxExtra <= 0 || rowWidth < 0 || containerWidth <= rowWidth) return 0
    return minOf(maxExtra, (containerWidth - rowWidth) / gapCount)
}

private class HeroFactRow {
    val entries = mutableListOf<Pair<Placeable, Int>>()
    var width = 0
        private set
    var height = 0
        private set

    fun add(child: Placeable, gap: Int) {
        entries += child to (width + gap)
        width += gap + child.width
        height = maxOf(height, child.height)
    }
}

@Composable
private fun HeroMetaFact(compact: Boolean, content: @Composable () -> Unit) {
    HeroMetaDot(compact)
    Box { content() }
}

@Composable
private fun HeroStatusBadge(badges: List<String>, isTablet: Boolean) {
    val color = MaterialTheme.colorScheme.onBackground
    val textStyle = MaterialTheme.typography.labelMedium
    val textMeasurer = rememberTextMeasurer(cacheSize = 4)
    val density = LocalDensity.current
    // Match the exact shared chip's typography, rounded padding, divider and
    // spacing. Avoid guessing by language length or hard-coded font scale.
    val labelWidthPx = remember(badges, textStyle, textMeasurer) {
        badges.sumOf { label ->
            textMeasurer.measure(
                text = AnnotatedString(label), style = textStyle,
                softWrap = false, maxLines = 1,
            ).size.width
        }
    }
    val chromeWidthPx = with(density) {
        val horizontalPadding = 2 * 8.dp.roundToPx()
        val betweenLabels = if (badges.size > 1) 2 * 8.dp.roundToPx() + 1.dp.roundToPx() else 0
        horizontalPadding + betweenLabels
    }

    BoxWithConstraints {
        if (labelWidthPx.toLong() + chromeWidthPx <= constraints.maxWidth) {
            DetailHeroMetaBadge(
                text = badges.first(),
                secondaryText = badges.getOrNull(1),
                contentColor = color,
            )
        } else {
            // Keep each real label readable instead of forcing the combined
            // pill to ellipsize one. Single chips can themselves use two lines.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp,
                    if (isTablet) Alignment.Start else Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                badges.forEach { label ->
                    DetailHeroMetaBadge(
                        text = label,
                        contentColor = color,
                        allowLabelWrap = true,
                        labelTextAlign = if (isTablet) null else TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroImdbRating(rating: String, valueContrast: RatingValueContrast) {
    val textStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        ImdbRatingSourceLabel(storeTextStyle = textStyle)
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = rating,
            style = textStyle,
            color = valueContrast.resolve(ImdbYellow),
            maxLines = 1,
        )
    }
}

@Composable
private fun HeroMetaText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onBackground,
        fontWeight = FontWeight.SemiBold,
        // Normal facts remain one line. A long localized label may use a
        // second line rather than losing information at larger font scales.
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun HeroMetaDot(compact: Boolean) {
    val largeText = LocalDensity.current.fontScale >= 1.5f
    Box(
        modifier = Modifier
            .size(if (compact && !largeText) 2.dp else 3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)),
    )
}
