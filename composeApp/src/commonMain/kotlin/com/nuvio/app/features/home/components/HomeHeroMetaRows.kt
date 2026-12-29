package com.nuvio.app.features.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.i18n.localizedMediaStatusLabel
import com.nuvio.app.features.details.components.DetailHeroMetaBadge
import com.nuvio.app.features.details.components.ImdbRatingSourceLabel
import com.nuvio.app.features.details.components.ImdbYellow
import com.nuvio.app.features.details.components.RatingsRow
import com.nuvio.app.features.details.components.formatOneDecimal
import com.nuvio.app.features.details.parseRuntimeMinutes
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.homeHeroReleaseInfo
import com.nuvio.app.features.home.heroImdbScoreValue
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_runtime_hours_minutes
import nuvio.composeapp.generated.resources.details_runtime_hours_only
import nuvio.composeapp.generated.resources.details_runtime_minutes_only
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import org.jetbrains.compose.resources.stringResource

private const val HERO_RATINGS_LIMIT = 3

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
    val ratings = if (showMdbListRatings) item.externalRatings else emptyList()
    val imdbRating = item.imdbRating
        .takeIf { showImdbRating && ratings.isEmpty() }
        .heroImdbScoreValue()
        ?.let(::formatOneDecimal)
    // Keep a movie's standalone IMDb score with its facts even when age/status
    // or language arrives later. Actual measured width decides whether it wraps.
    // Preserve the established series and other-type secondary-row hierarchy.
    val primaryImdbRating = imdbRating?.takeIf {
        type == "movie" || (!compact && !isSeries && badges.isEmpty())
    }
    val secondaryImdbRating = imdbRating?.takeIf { primaryImdbRating == null }
    val primaryFacts = listOfNotNull(typeLabel, genre, runtime, release)
    val horizontalAlignment = if (isTablet) Alignment.Start else Alignment.CenterHorizontally
    val rowArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp, horizontalAlignment)
    val secondaryArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp, horizontalAlignment)
    val hasSecondary = badges.isNotEmpty() || secondaryImdbRating != null || language != null

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Preserve the regular layout's explicit row hierarchy, but let
        // individual facts wrap at actual measured width, even with localized
        // long dates, genres or large accessibility text. Separators belong
        // to the following fact, so they cannot be stranded on their own.
        if (primaryFacts.isNotEmpty() || primaryImdbRating != null) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = rowArrangement,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                primaryFacts.forEachIndexed { index, fact ->
                    HeroMetaFact(separated = index > 0, compact = compact) { HeroMetaText(text = fact) }
                }
                primaryImdbRating?.let {
                    HeroMetaFact(separated = primaryFacts.isNotEmpty(), compact = compact) {
                        HeroImdbRating(rating = it)
                    }
                }
            }
        }
        if (hasSecondary) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                // Compact secondary badges have less spare width. Smaller
                // separators keep the familiar rhythm without sacrificing a
                // field; FlowRow still wraps a whole fact when needed.
                horizontalArrangement = secondaryArrangement,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (badges.isNotEmpty()) HeroStatusBadge(badges)
                secondaryImdbRating?.let {
                    HeroMetaFact(separated = badges.isNotEmpty(), compact = compact) {
                        HeroImdbRating(rating = it)
                    }
                }
                language?.let {
                    HeroMetaFact(separated = badges.isNotEmpty() || secondaryImdbRating != null, compact = compact) {
                        HeroMetaText(text = it)
                    }
                }
            }
        }

        if (ratings.isNotEmpty()) {
            RatingsRow(
                ratings = ratings,
                maxItems = HERO_RATINGS_LIMIT,
                order = ratingOrder,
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

@Composable
private fun HeroMetaFact(separated: Boolean, compact: Boolean, content: @Composable () -> Unit) {
    if (separated) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroMetaDot(compact)
            content()
        }
    } else {
        content()
    }
}

@Composable
private fun HeroStatusBadge(badges: List<String>) {
    DetailHeroMetaBadge(
        text = badges.first(),
        secondaryText = badges.getOrNull(1),
        contentColor = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun HeroImdbRating(rating: String) {
    val textStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        ImdbRatingSourceLabel(storeTextStyle = textStyle)
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = rating,
            style = textStyle,
            color = ImdbYellow,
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
    Box(
        modifier = Modifier
            .size(if (compact) 2.dp else 3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)),
    )
}
