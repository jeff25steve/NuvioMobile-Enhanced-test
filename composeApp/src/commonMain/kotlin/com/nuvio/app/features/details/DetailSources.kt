package com.nuvio.app.features.details

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

@Composable
internal fun DetailSources(meta: MetaDetails) {
    var expanded by remember(meta.id) { mutableStateOf(false) }
    val handler = LocalUriHandler.current

    @Composable
    fun SourceLink(text: String, url: String) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clickable { runCatching { handler.openUri(url) } }
                .padding(vertical = 16.dp, horizontal = 8.dp),
        )
    }

    Column {
        meta.tvMazeShowId?.let { id ->
            Row {
                SourceLink("TVmaze", "https://www.tvmaze.com/shows/$id")
                SourceLink("CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/")
            }
        }
        if (meta.imageCredits.isNotEmpty()) {
            Text(
                if (expanded) "Wikimedia Commons  −" else "Wikimedia Commons  +",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 16.dp, horizontal = 8.dp),
            )
            if (expanded) {
                for (credit in meta.imageCredits) {
                    SourceLink(listOf(credit.title, credit.author).filter(String::isNotBlank).joinToString(" · "), credit.source)
                    SourceLink(credit.license, credit.licenseUrl ?: credit.source)
                }
            }
        }
    }
}
