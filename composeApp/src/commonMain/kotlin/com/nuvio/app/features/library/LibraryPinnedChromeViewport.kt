package com.nuvio.app.features.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp

private enum class LibraryPinnedViewportSlot {
    Chrome,
    Content,
}

/**
 * Measures pinned chrome and the scrolling viewport together.
 *
 * The measured chrome height is passed directly to content during the same measure pass, so
 * content can reserve its first-frame inset without an onSizeChanged -> MutableState ->
 * composition round trip. Place the content first and chrome second to keep controls above it.
 */
@Composable
internal fun LibraryPinnedChromeViewport(
    modifier: Modifier = Modifier,
    chrome: @Composable () -> Unit,
    content: @Composable (topInset: Dp, viewportWidth: Dp) -> Unit,
) {
    SubcomposeLayout(modifier = modifier) { constraints ->
        val viewportWidth = constraints.maxWidth.toDp()
        val chromePlaceable = subcompose(LibraryPinnedViewportSlot.Chrome) {
            Box(modifier = Modifier.fillMaxWidth()) {
                chrome()
            }
        }.single().measure(constraints.copy(minHeight = 0))
        val chromeHeight = chromePlaceable.height.toDp()

        val contentPlaceable = subcompose(LibraryPinnedViewportSlot.Content) {
            Box(modifier = Modifier.fillMaxSize()) {
                content(chromeHeight, viewportWidth)
            }
        }.single().measure(constraints)

        val layoutWidth = maxOf(
            constraints.minWidth,
            chromePlaceable.width,
            contentPlaceable.width,
        ).coerceAtMost(constraints.maxWidth)
        val layoutHeight = maxOf(
            constraints.minHeight,
            chromePlaceable.height,
            contentPlaceable.height,
        ).coerceAtMost(constraints.maxHeight)
        layout(layoutWidth, layoutHeight) {
            contentPlaceable.placeRelative(0, 0)
            chromePlaceable.placeRelative(0, 0)
        }
    }
}
