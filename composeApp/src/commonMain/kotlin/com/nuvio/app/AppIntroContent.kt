package com.nuvio.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.AppBrandWordmark
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.features.settings.AppIconRepository
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * Skip only the decorative Compose startup logo animation. Profile/authentication work is owned
 * by AppGate and is deliberately not coupled to this visual preference.
 */
internal fun shouldSkipStartupLogoAnimation(
    skipStartupAnimation: Boolean,
    platformPrefersReducedMotion: Boolean,
): Boolean = skipStartupAnimation || platformPrefersReducedMotion

internal fun shouldWaitForStartupLogoAnimation(
    skipStartupAnimation: Boolean,
    platformPrefersReducedMotion: Boolean,
    animationFinished: Boolean,
): Boolean = !shouldSkipStartupLogoAnimation(
    skipStartupAnimation = skipStartupAnimation,
    platformPrefersReducedMotion = platformPrefersReducedMotion,
) && !animationFinished

@Composable
internal expect fun rememberPlatformPrefersReducedMotion(): Boolean

@Composable
internal fun AppIntroContent(
    modifier: Modifier = Modifier,
    skipAnimation: Boolean = false,
    playIntro: Boolean = false,
    onAnimationFinished: () -> Unit = {},
) {
    if (skipAnimation) {
        LaunchedEffect(Unit) {
            onAnimationFinished()
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.nuvio.colors.background),
            contentAlignment = Alignment.Center,
        ) {
            AppBrandWordmark(modifier = Modifier.height(52.dp))
        }
        return
    }
    if (playIntro) {
        LaunchIntroContent(modifier = modifier, onIntroFinished = onAnimationFinished)
        return
    }

    val wordmarkAlpha = remember { Animatable(0f) }
    val wordmarkScale = remember { Animatable(0.55f) }
    val glowAlpha = remember { Animatable(0f) }

    val driftAngle by rememberInfiniteTransition(label = "intro_glow_drift").animateFloat(
        initialValue = 0f,
        targetValue = (2 * kotlin.math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "intro_glow_drift_angle",
    )
    val density = LocalDensity.current
    val driftRadiusPx = with(density) { 36.dp.toPx() }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch {
                glowAlpha.animateTo(1f, tween(durationMillis = 600, easing = FastOutSlowInEasing))
            }
            launch {
                wordmarkAlpha.animateTo(1f, tween(durationMillis = 350, easing = FastOutSlowInEasing))
            }
            wordmarkScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = 120f,
                ),
            )
        }
        onAnimationFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.nuvio.colors.background),
        contentAlignment = Alignment.Center,
    ) {
        val accent = MaterialTheme.nuvio.colors.accent
        Box(
            modifier = Modifier
                .size(190.dp)
                .graphicsLayer {
                    alpha = glowAlpha.value
                    translationX = cos(driftAngle) * driftRadiusPx
                    translationY = sin(driftAngle) * driftRadiusPx * 0.6f
                }
                .background(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to accent.copy(alpha = 0.28f),
                            0.35f to accent.copy(alpha = 0.14f),
                            0.7f to accent.copy(alpha = 0.03f),
                            1.0f to Color.Transparent,
                        ),
                    ),
                ),
        )
        AppBrandWordmark(
            modifier = Modifier
                .height(52.dp)
                .graphicsLayer {
                    alpha = wordmarkAlpha.value
                    scaleX = wordmarkScale.value
                    scaleY = wordmarkScale.value
                },
        )
    }
}

@Composable
private fun LaunchIntroContent(modifier: Modifier, onIntroFinished: () -> Unit) {
    val iconState by remember {
        AppIconRepository.ensureLoaded()
        AppIconRepository.state
    }.collectAsStateWithLifecycle()
    val launchIcon = if (isIos) AppIconOption.ORIGINAL else iconState.selected
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.nuvio.colors.background),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalLaunchIcon provides launchIcon) {
            LaunchAnimation(onFinished = onIntroFinished)
        }
    }
}
