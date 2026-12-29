package com.nuvio.app.features.home.components

import coil3.BitmapImage
import coil3.Image
import com.nuvio.app.core.ui.SampledPixels
import com.nuvio.app.core.ui.sampleBackdropPixels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val LOGO_SAMPLE_WIDTH = 96
private const val MAX_LOGO_RASTER_DIMENSION = 1024
private const val MAX_LOGO_RASTER_PIXELS = 512 * 1024
private const val MAX_LOGO_SAMPLE_PIXELS = LOGO_SAMPLE_WIDTH * MAX_LOGO_RASTER_DIMENSION

/** Fraction of the already decoded raster occupied by meaningful title ink. */
internal data class HeroLogoInkProfile(val widthFraction: Float, val heightFraction: Float)

/**
 * Ignore transparent padding and isolated edge specks for eligibility only.
 * Never crop, magnify or recolor the artwork from these measurements.
 */
internal fun heroLogoInkProfile(sample: SampledPixels): HeroLogoInkProfile? {
    val width = sample.width
    val height = sample.height
    val count = width.toLong() * height.toLong()
    if (width <= 0 || height <= 0 || count > MAX_LOGO_SAMPLE_PIXELS ||
        count > sample.pixels.size
    ) return null

    val columns = IntArray(width)
    val rows = IntArray(height)
    var totalWeight = 0L
    var visibleCount = 0
    var strongAlphaCount = 0
    for (y in 0 until height) {
        for (x in 0 until width) {
            val alpha = sample.pixels[y * width + x] ushr 24
            if (alpha < 16) continue
            columns[x] += alpha
            rows[y] += alpha
            totalWeight += alpha
            visibleCount++
            if (alpha >= 96) strongAlphaCount++
        }
    }
    // A broad but nearly transparent raster is not a readable title, and one
    // isolated opaque pixel must not qualify a faint padded image.
    if (totalWeight == 0L || strongAlphaCount < maxOf(1, (visibleCount + 19) / 20)) return null
    if (visibleCount.toLong() == count) return HeroLogoInkProfile(1f, 1f)

    // Ignore at most 1% of alpha energy at either edge, then pad one sample
    // cell so isolated noise cannot dominate the measurement and thin strokes
    // aren't penalized for a single nearest-neighbour sampling boundary.
    val cutoff = totalWeight / 100L
    fun fraction(weights: IntArray): Float {
        var first = 0
        var accumulated = 0L
        while (first < weights.lastIndex && accumulated + weights[first] <= cutoff) {
            accumulated += weights[first]
            first++
        }
        var last = weights.lastIndex
        accumulated = 0L
        while (last > first && accumulated + weights[last] <= cutoff) {
            accumulated += weights[last]
            last--
        }
        first = (first - 1).coerceAtLeast(0)
        last = (last + 1).coerceAtMost(weights.lastIndex)
        return (last - first + 1).toFloat() / weights.size
    }

    return HeroLogoInkProfile(fraction(columns), fraction(rows))
}

/**
 * Sample the bitmap Coil already loaded, once for this model. Hardware-backed
 * bitmaps may need a temporary software read; the dimension/area cap keeps it
 * bounded before asking the platform sampler. Never rasterize arbitrary
 * drawables or fetch a second image just to compute a logo's optical bounds.
 */
internal suspend fun analyzeLoadedHeroLogoInk(image: Image): HeroLogoInkProfile? {
    if (image !is BitmapImage || !image.shareable || image.width <= 0 || image.height <= 0 ||
        image.width > MAX_LOGO_RASTER_DIMENSION || image.height > MAX_LOGO_RASTER_DIMENSION ||
        image.width.toLong() * image.height > MAX_LOGO_RASTER_PIXELS
    ) return null
    return withContext(Dispatchers.Default) {
        val sample = try {
            sampleBackdropPixels(image, LOGO_SAMPLE_WIDTH)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        sample?.let(::heroLogoInkProfile)
    }
}

/**
 * A compact upright brand can qualify by height, while a wide wordmark can
 * qualify by width. Both still need readable minimum optical dimensions.
 * This only decides between the existing fitted logo and the real title text.
 */
internal fun isReadableHeroLogo(
    ink: HeroLogoInkProfile?,
    fittedWidthPx: Float,
    fittedHeightPx: Float,
    slotWidthPx: Float,
    slotHeightPx: Float,
    density: Float,
    fontScale: Float,
): Boolean {
    if (ink == null || !ink.widthFraction.isFinite() || !ink.heightFraction.isFinite() ||
        ink.widthFraction <= 0f || ink.widthFraction > 1f ||
        ink.heightFraction <= 0f || ink.heightFraction > 1f ||
        !fittedWidthPx.isFinite() || fittedWidthPx <= 0f ||
        !fittedHeightPx.isFinite() || fittedHeightPx <= 0f ||
        !slotWidthPx.isFinite() || slotWidthPx <= 0f ||
        !slotHeightPx.isFinite() || slotHeightPx <= 0f ||
        !density.isFinite() || density <= 0f ||
        !fontScale.isFinite() || fontScale <= 0f
    ) return false

    val inkWidth = minOf(fittedWidthPx, slotWidthPx) * ink.widthFraction
    val inkHeight = minOf(fittedHeightPx, slotHeightPx) * ink.heightFraction
    val minimumWidth = minOf(slotWidthPx * 0.25f, 56f * density)
    val minimumHeight = minOf(slotHeightPx * 0.36f, 24f * density * fontScale.coerceIn(1f, 1.5f))
    val meaningfulWidth = minOf(slotWidthPx * 0.52f, 120f * density)
    val meaningfulHeight = minOf(slotHeightPx * 0.62f, 46f * density)
    return inkWidth >= minimumWidth && inkHeight >= minimumHeight &&
        (inkWidth >= meaningfulWidth || inkHeight >= meaningfulHeight)
}
