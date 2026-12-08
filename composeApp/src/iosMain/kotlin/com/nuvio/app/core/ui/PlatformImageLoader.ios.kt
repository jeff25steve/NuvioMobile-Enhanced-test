package com.nuvio.app.core.ui

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification

private const val IosImageMemoryCacheBytes = 256L * 1024 * 1024
private const val IosImageMemoryCacheDuringPlaybackBytes = 64L * 1024 * 1024

private var memoryWarningObserver: Any? = null
private val playbackImageResumeGeneration = PlaybackImageResumeGeneration()

internal actual fun ImageLoader.Builder.configurePlatformImageLoader(): ImageLoader.Builder {
    installMemoryWarningObserver()
    return memoryCache {
        MemoryCache.Builder()
            .maxSizeBytes(IosImageMemoryCacheBytes)
            .build()
    }
}

internal actual val platformProvidesImageLoader: Boolean = false

private fun installMemoryWarningObserver() {
    if (memoryWarningObserver != null) return
    memoryWarningObserver = NSNotificationCenter.defaultCenter.addObserverForName(
        name = UIApplicationDidReceiveMemoryWarningNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _ ->
        clearIosImageMemoryCacheOnWarning(
            SingletonImageLoader.get(PlatformContext.INSTANCE).memoryCache,
        )
    }
}

internal fun clearIosImageMemoryCacheOnWarning(memoryCache: MemoryCache?) {
    memoryCache?.clear()
}


@OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
internal fun trimImageMemoryForPlayback() {
    // Invalidate any resume callback left over from an earlier playback session.
    playbackImageResumeGeneration.beginPlayback()
    SingletonImageLoader.get(PlatformContext.INSTANCE)
        .memoryCache
        ?.trimToSize(IosImageMemoryCacheDuringPlaybackBytes)
    suspendAnimatedImagesForPlayback()
    kotlin.native.runtime.GC.collect()
}

@OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
internal fun collectAfterPlayback() {
    val resumeGeneration = playbackImageResumeGeneration.captureForResume()
    kotlin.native.runtime.GC.collect()
    platform.darwin.dispatch_after(
        platform.darwin.dispatch_time(platform.darwin.DISPATCH_TIME_NOW, 600_000_000L),
        platform.darwin.dispatch_get_main_queue(),
    ) {
        if (!playbackImageResumeGeneration.isCurrent(resumeGeneration)) return@dispatch_after
        kotlin.native.runtime.GC.collect()
        if (!playbackImageResumeGeneration.isCurrent(resumeGeneration)) return@dispatch_after
        resumeAnimatedImagesAfterPlayback()
    }
}
