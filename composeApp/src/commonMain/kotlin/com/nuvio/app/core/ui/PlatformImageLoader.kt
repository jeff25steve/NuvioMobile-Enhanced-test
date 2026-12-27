package com.nuvio.app.core.ui

import coil3.ImageLoader
import coil3.request.ImageRequest

internal expect fun ImageLoader.Builder.configurePlatformImageLoader(): ImageLoader.Builder

/**
 * Returns `true` when the platform already provides a singleton [ImageLoader]
 * (e.g. via `Application` implementing `SingletonImageLoader.Factory` on Android).
 * When `true`, the composable [setSingletonImageLoaderFactory] must be skipped
 * so it doesn't overwrite the platform-provided loader.
 */
internal expect val platformProvidesImageLoader: Boolean

/**
 * Apply platform-specific poster cache identity and decoder policy.
 * Display and prefetch requests must call the same policy for a given URL.
 */
internal expect fun ImageRequest.Builder.configurePlatformPosterImageRequest(
    imageUrl: String,
    animateIfPossible: Boolean,
): ImageRequest.Builder
