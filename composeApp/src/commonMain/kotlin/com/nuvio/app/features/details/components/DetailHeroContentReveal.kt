package com.nuvio.app.features.details.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Reveals detail-hero content only after its artwork handoff is ready.
 *
 * The normal transition uses a short fade and a restrained upward settle. Reduce Motion
 * keeps a brief fade while removing spatial movement and stagger delays.
 */
@Composable
internal fun DetailHeroContentReveal(
    visible: Boolean,
    reduceMotion: Boolean,
    delayMillis: Int = 0,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val safeDelay = if (reduceMotion) 0 else delayMillis.coerceAtLeast(0)
    val enter: EnterTransition = if (reduceMotion) {
        fadeIn(animationSpec = tween(durationMillis = 110))
    } else {
        fadeIn(animationSpec = tween(durationMillis = 250, delayMillis = safeDelay)) +
            slideInVertically(
                animationSpec = tween(durationMillis = 320, delayMillis = safeDelay),
                initialOffsetY = { fullHeight -> (fullHeight * 0.045f).toInt() },
            )
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = enter,
        exit = ExitTransition.None,
    ) {
        content()
    }
}
