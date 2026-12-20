package com.nuvio.app.core.ui

import android.content.Context
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NuvioAsyncImageDecoderPolicyTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private fun posterRequest(imageUrl: String, animateIfPossible: Boolean): ImageRequest =
        ImageRequest.Builder(context)
            .data(imageUrl)
            .configurePlatformPosterImageRequest(imageUrl, animateIfPossible)
            .build()

    @Test
    fun staticGifAndWebpRequestsUseTheFirstFrameDecoder() {
        assertTrue(shouldUseStaticImageDecoder("https://images.example/poster.gif", animateIfPossible = false))
        assertTrue(shouldUseStaticImageDecoder("https://images.example/poster.webp?token=abc", animateIfPossible = false))
        assertTrue(shouldUseStaticImageDecoder("https://images.example/poster.gif#frame", animateIfPossible = false))
    }

    @Test
    fun explicitAnimationOptInKeepsTheAnimatedDecoderAvailable() {
        assertFalse(shouldUseStaticImageDecoder("https://images.example/poster.gif", animateIfPossible = true))
        assertFalse(shouldUseStaticImageDecoder("https://images.example/poster.webp", animateIfPossible = true))
    }

    @Test
    fun staticAndAnimatedRequestsDoNotShareTheSameMemoryCacheEntry() {
        val staticKey = imageMemoryCacheKey(
            "https://images.example/poster.gif",
            animateIfPossible = false,
        )
        val animatedKey = imageMemoryCacheKey(
            "https://images.example/poster.gif",
            animateIfPossible = true,
        )

        assertFalse(staticKey == animatedKey)
    }

    @Test
    fun changingAnimationPolicyInvalidatesTheRememberedImageRequest() {
        val imageUrl = "https://images.example/poster.webp"
        val staticPolicy = imageRequestPolicyKey(imageUrl, animateIfPossible = false)
        val animatedPolicy = imageRequestPolicyKey(imageUrl, animateIfPossible = true)

        assertFalse(staticPolicy == animatedPolicy)
        assertTrue(staticPolicy == imageRequestPolicyKey(imageUrl, animateIfPossible = false))
    }

    @Test
    fun staticFormatsKeepTheDefaultDecoderPipeline() {
        assertFalse(shouldUseStaticImageDecoder("https://images.example/poster.jpg", animateIfPossible = false))
        assertFalse(shouldUseStaticImageDecoder("https://images.example/poster.svg", animateIfPossible = false))
    }

    @Test
    fun posterRequestBuilderUsesTheVisibleMemoryAndDiskKeys() {
        val imageUrl = "https://images.example/poster.gif"

        val visibleRequest = posterRequest(imageUrl, animateIfPossible = false)
        val prefetchRequest = posterRequest(imageUrl, animateIfPossible = false)

        assertEquals("home-collection:https://images.example/poster.gif:static", visibleRequest.memoryCacheKey)
        assertEquals(visibleRequest.memoryCacheKey, prefetchRequest.memoryCacheKey)
        assertEquals(imageUrl, visibleRequest.diskCacheKey)
        assertEquals(visibleRequest.diskCacheKey, prefetchRequest.diskCacheKey)
        assertEquals(emptyMap(), visibleRequest.memoryCacheKeyExtras)
    }

    @Test
    fun staticGifAndWebpPosterRequestsUseTheFirstFrameDecoder() {
        val gif = posterRequest("https://images.example/poster.gif", animateIfPossible = false)
        val webp = posterRequest("https://images.example/poster.webp?token=abc", animateIfPossible = false)

        assertTrue(gif.decoderFactory is BitmapFactoryDecoder.Factory)
        assertTrue(webp.decoderFactory is BitmapFactoryDecoder.Factory)
    }

    @Test
    fun animatedPosterRequestsKeepTheirDistinctKeyAndDefaultDecoder() {
        val imageUrl = "https://images.example/poster.gif"

        val request = posterRequest(imageUrl, animateIfPossible = true)

        assertEquals("home-collection:https://images.example/poster.gif:default", request.memoryCacheKey)
        assertNull(request.decoderFactory)
    }

    @Test
    fun ordinaryStaticFormatsKeepTheDefaultDecoderPipeline() {
        assertNull(posterRequest("https://images.example/poster.jpg", false).decoderFactory)
        assertNull(posterRequest("https://images.example/poster.svg", false).decoderFactory)
    }
}
