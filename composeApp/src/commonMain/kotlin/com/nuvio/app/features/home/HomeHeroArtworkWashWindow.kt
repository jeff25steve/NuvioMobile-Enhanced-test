package com.nuvio.app.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** A real-hero availability window, independent of lazy item attachment. */
internal class HomeHeroArtworkWashWindow(private val realHeroPresent: Boolean) {
    var artworkUrl by mutableStateOf<String?>(null)
        private set

    fun publish(url: String?) {
        if (realHeroPresent) artworkUrl = url
    }
}

/**
 * Clear on disappearance or reenable, not on ordinary lazy scroll disposal.
 * An outgoing child callback captures its original window, never its replacement.
 */
@Composable
internal fun rememberHomeHeroArtworkWashWindow(realHeroPresent: Boolean): HomeHeroArtworkWashWindow =
    remember(realHeroPresent) { HomeHeroArtworkWashWindow(realHeroPresent) }
