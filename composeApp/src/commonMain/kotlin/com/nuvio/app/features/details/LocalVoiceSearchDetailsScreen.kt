package com.nuvio.app.features.details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A deliberately network-free result page for voice search.
 * URL-backed artwork, trailers, playback resolution, comments, tracking and metadata lookups
 * are intentionally not invoked from this destination.
 */
@Composable
internal fun LocalVoiceSearchDetailsScreen(
    meta: MetaDetails?,
    fallbackTitle: String? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(
                PaddingValues(
                    start = 22.dp,
                    end = 22.dp,
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp,
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
                ),
            ),
    ) {
        TextButton(onClick = onBack) {
            Text("Back")
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = meta?.type?.let {
                if (it.equals("movie", ignoreCase = true)) "Movie" else "TV show"
            } ?: "Local result",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = meta?.name ?: fallbackTitle?.takeIf(String::isNotBlank)
                ?: "This title is no longer available on this device",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Only information already saved on this device is shown here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (meta != null) {
            val subtitle = listOfNotNull(meta.releaseInfo, meta.runtime).filter(String::isNotBlank)
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = subtitle.joinToString(" · "),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (!meta.imdbRating.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Rating " + meta.imdbRating,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!meta.status.isNullOrBlank() || !meta.ageRating.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = listOfNotNull(meta.status, meta.ageRating).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (meta.genres.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = meta.genres.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!meta.description.isNullOrBlank()) {
                Spacer(Modifier.height(24.dp))
                Text(
                    text = "Overview",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = meta.description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.large,
        ) {
            Text(
                text = "Voice search stays on this device. This page won't look up extra details online.",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
