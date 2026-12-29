package com.nuvio.app.features.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.LiquidGlassSurface
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSurfaceEffectivelyEnabled
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.systemReduceMotionEnabled
import com.nuvio.app.features.home.components.AccessibleHeroPageIndicator
import com.nuvio.app.features.home.components.heroIndicatorSpan
import com.nuvio.app.features.home.components.heroIndicatorTonalStrip
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_next
import nuvio.composeapp.generated.resources.action_previous
import nuvio.composeapp.generated.resources.home_hero_carousel_label
import nuvio.composeapp.generated.resources.home_hero_carousel_position
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private const val HERO_PREVIEW_PAGE_COUNT = 8

/** The real hero control over a small, synthetic artwork-like source: no remote images or auto-cycle. */
@Composable
internal fun LiquidGlassHeroIndicatorPreview(modifier: Modifier = Modifier) {
    // Use a nearby virtual page so first ↔ last crosses the same visual seam as Home.
    var targetPage by rememberSaveable { mutableStateOf(0) }
    val selected = (targetPage % HERO_PREVIEW_PAGE_COUNT + HERO_PREVIEW_PAGE_COUNT) % HERO_PREVIEW_PAGE_COUNT
    val reduceMotion = systemReduceMotionEnabled
    val current = animateFloatAsState(
        targetValue = targetPage.toFloat(),
        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 360),
        label = "heroIndicatorStudioPosition",
    )
    val captureGlass = isLiquidGlassAvailable() &&
        isLiquidGlassSurfaceEffectivelyEnabled(LiquidGlassSurface.HOME_HERO_INDICATOR, preview = true)
    val backdrop = if (captureGlass) rememberNuvioBackdrop() else null
    val background = MaterialTheme.colorScheme.background
    val onBackground = MaterialTheme.colorScheme.onBackground

    Box(modifier.fillMaxSize()) {
        // Synthetic artwork-like context stays visible, but is not captured by the lens.
        Box(
            modifier = Modifier.fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFF3B596C), Color(0xFF8C634C), Color(0xFF4A475C)),
                    ),
                ),
        ) {
            Box(
                Modifier.fillMaxSize().background(
                    // Match the live hero's settled canvas before the lower
                    // 48dp sampling strip begins. The visible Studio artwork
                    // gently recedes into the theme rather than placing an
                    // opaque oval on a still-colored backdrop.
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.38f to background.copy(alpha = 0.70f),
                        0.55f to background,
                        1f to background,
                    ),
                ),
            )
        }
        // Exact same small tonal strip and lens bounds used on the live Home hero.
        // No surrounding Studio controls or synthetic artwork are captured.
        Box(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                .width((maxOf(48f, heroIndicatorSpan(HERO_PREVIEW_PAGE_COUNT)) + 32f).dp)
                .height(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (backdrop != null) {
                Box(
                    Modifier.matchParentSize()
                        .nuvioBackdropSource(backdrop)
                        .heroIndicatorTonalStrip(baseColor = { background }, onBackground = onBackground),
                )
            }
            AccessibleHeroPageIndicator(
                itemCount = HERO_PREVIEW_PAGE_COUNT,
                selectedIndex = selected,
                currentPage = { current.value.roundToInt() },
                currentOffset = { current.value - current.value.roundToInt() },
                contentLabel = stringResource(Res.string.home_hero_carousel_label),
                positionLabel = stringResource(Res.string.home_hero_carousel_position, selected + 1, HERO_PREVIEW_PAGE_COUNT),
                previousLabel = stringResource(Res.string.action_previous),
                nextLabel = stringResource(Res.string.action_next),
                onSelect = { index ->
                    val page = current.value.roundToInt()
                    val logicalPage = (page % HERO_PREVIEW_PAGE_COUNT + HERO_PREVIEW_PAGE_COUNT) % HERO_PREVIEW_PAGE_COUNT
                    val delta = index - logicalPage
                    targetPage = page + when {
                        delta > HERO_PREVIEW_PAGE_COUNT / 2 -> delta - HERO_PREVIEW_PAGE_COUNT
                        delta < -HERO_PREVIEW_PAGE_COUNT / 2 -> delta + HERO_PREVIEW_PAGE_COUNT
                        else -> delta
                    }
                },
                backdrop = backdrop,
                reduceMotion = reduceMotion,
                previewGlass = true,
            )
        }
    }
}
