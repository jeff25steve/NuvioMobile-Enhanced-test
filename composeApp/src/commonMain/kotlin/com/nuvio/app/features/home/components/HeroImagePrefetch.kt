package com.nuvio.app.features.home.components

import com.nuvio.app.features.home.MetaPreview
import kotlin.math.roundToInt

private const val HERO_LOGO_ASPECT_RATIO = 2.6f

internal data class HeroPrefetchArtworkInput(
    val artworkUrl: String?,
    val logoUrl: String?,
)

internal fun heroPrefetchArtworkInputs(
    items: List<MetaPreview>,
    includeLogo: Boolean = true,
    artworkUrl: (MetaPreview) -> String?,
): List<HeroPrefetchArtworkInput> = items.map { item ->
    HeroPrefetchArtworkInput(
        artworkUrl = artworkUrl(item),
        logoUrl = item.logo.takeIf { includeLogo },
    )
}

internal enum class HeroPrefetchScale {
    CROP,
    FIT,
}

internal data class HeroPrefetchSize(
    val widthPx: Int,
    val heightPx: Int,
)

internal data class HeroPrefetchTarget(
    val url: String,
    val size: HeroPrefetchSize,
    val scale: HeroPrefetchScale,
)

internal fun heroPrefetchSize(widthPx: Float, heightPx: Float): HeroPrefetchSize? {
    if (!widthPx.isFinite() || !heightPx.isFinite() || widthPx <= 0f || heightPx <= 0f) {
        return null
    }

    return HeroPrefetchSize(
        widthPx = widthPx.roundToInt().coerceAtLeast(1),
        heightPx = heightPx.roundToInt().coerceAtLeast(1),
    )
}

internal fun heroLogoPrefetchSize(
    heroWidthPx: Float,
    horizontalStartPaddingPx: Float,
    horizontalEndPaddingPx: Float,
    contentWidthFraction: Float,
    contentMaxWidthPx: Float,
    logoWidthFraction: Float,
): HeroPrefetchSize? {
    if (
        !heroWidthPx.isFinite() ||
        !horizontalStartPaddingPx.isFinite() ||
        !horizontalEndPaddingPx.isFinite() ||
        !contentWidthFraction.isFinite() ||
        !contentMaxWidthPx.isFinite() ||
        !logoWidthFraction.isFinite() ||
        heroWidthPx <= 0f ||
        horizontalStartPaddingPx < 0f ||
        horizontalEndPaddingPx < 0f ||
        contentWidthFraction <= 0f ||
        contentWidthFraction > 1f ||
        contentMaxWidthPx <= 0f ||
        logoWidthFraction <= 0f ||
        logoWidthFraction > 1f
    ) {
        return null
    }

    val availableWidthPx = heroWidthPx - horizontalStartPaddingPx - horizontalEndPaddingPx
    if (availableWidthPx <= 0f) return null

    val contentWidthPx = minOf(
        availableWidthPx * contentWidthFraction,
        contentMaxWidthPx,
    )
    val logoWidthPx = contentWidthPx * logoWidthFraction
    return heroPrefetchSize(
        widthPx = logoWidthPx,
        heightPx = logoWidthPx / HERO_LOGO_ASPECT_RATIO,
    )
}

internal fun homeHeroPrefetchTargets(
    artworkUrl: String?,
    logoUrl: String?,
    isCardStyle: Boolean,
    artworkSize: HeroPrefetchSize?,
    logoSize: HeroPrefetchSize?,
): List<HeroPrefetchTarget> = buildList {
    val validArtworkSize = artworkSize?.takeIf { it.widthPx > 0 && it.heightPx > 0 }
    if (!artworkUrl.isNullOrBlank() && validArtworkSize != null) {
        add(
            HeroPrefetchTarget(
                url = artworkUrl,
                size = validArtworkSize,
                scale = HeroPrefetchScale.CROP,
            ),
        )
    }

    val validLogoSize = logoSize?.takeIf { it.widthPx > 0 && it.heightPx > 0 }
    if (!isCardStyle && !logoUrl.isNullOrBlank() && validLogoSize != null) {
        add(
            HeroPrefetchTarget(
                url = logoUrl,
                size = validLogoSize,
                scale = HeroPrefetchScale.FIT,
            ),
        )
    }
}

/**
 * Return unique artwork requests for the pages immediately before and after the settled page.
 * Hero paging is effectively unbounded, so map page indexes back onto the item list.
 */
internal fun heroNeighbourPrefetchTargets(
    settledPage: Int,
    targetsByItem: List<List<HeroPrefetchTarget>>,
): Set<HeroPrefetchTarget> {
    if (targetsByItem.size <= 1) return emptySet()

    return listOf(settledPage + 1, settledPage - 1)
        .filter { page -> page >= 0 }
        .flatMapTo(linkedSetOf()) { page -> targetsByItem[page % targetsByItem.size] }
}

/**
 * Keep a request alive while its page is visible or immediately adjacent. The current page
 * is included for retention only; [heroNeighbourPrefetchTargets] remains the enqueue set.
 */
internal fun heroActivePrefetchTargets(
    settledPage: Int,
    targetsByItem: List<List<HeroPrefetchTarget>>,
): Set<HeroPrefetchTarget> {
    if (targetsByItem.isEmpty()) return emptySet()

    return buildSet {
        addAll(targetsByItem[settledPage % targetsByItem.size])
        addAll(heroNeighbourPrefetchTargets(settledPage, targetsByItem))
    }
}

/** Cancel requests that no longer belong to the hero's adjacent-page lookahead window. */
internal fun <T> disposeHeroPrefetchRequestsOutsideWindow(
    activeRequests: MutableMap<HeroPrefetchTarget, T>,
    requiredTargets: Set<HeroPrefetchTarget>,
    dispose: (T) -> Unit,
) {
    // Remove every stale entry before invoking callbacks: a disposer may re-enter
    // this owner and add requests, which must not invalidate an active map iterator.
    var staleRequests: ArrayList<T>? = null
    val iterator = activeRequests.entries.iterator()
    while (iterator.hasNext()) {
        val entry = iterator.next()
        if (entry.key !in requiredTargets) {
            val requests = staleRequests ?: ArrayList<T>().also { staleRequests = it }
            requests.add(entry.value)
            iterator.remove()
        }
    }
    staleRequests?.forEach(dispose)
}
