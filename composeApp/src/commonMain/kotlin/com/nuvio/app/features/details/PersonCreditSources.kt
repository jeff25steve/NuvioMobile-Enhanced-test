package com.nuvio.app.features.details

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

internal fun tvMazePersonCreditLinks(personId: Int?): List<Pair<String, String>> =
    if (personId == null || personId <= 0) emptyList() else listOf(
        "TVmaze" to "https://www.tvmaze.com/people/$personId",
        "CC BY-SA 4.0" to "https://creativecommons.org/licenses/by-sa/4.0/",
    )

@Composable
internal fun PersonCreditSources(mazePersonId: Int?, modifier: Modifier = Modifier) {
    val links = tvMazePersonCreditLinks(mazePersonId)
    if (links.isEmpty()) return
    val handler = LocalUriHandler.current
    Row(modifier) {
        links.forEach { (text, url) ->
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable { runCatching { handler.openUri(url) } }
                    .padding(vertical = 16.dp, horizontal = 8.dp),
            )
        }
    }
}
