package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackDiskCacheSizingTest {
    private val mb = 1024L * 1024L

    @Test
    fun `automatic cache size stays within available free space`() {
        assertEquals(20L * mb, calculateVodDiskCacheMaxBytes(100L * mb, autoSize = true, configuredSizeMb = 2048))
        assertEquals(100L * mb, calculateVodDiskCacheMaxBytes(500L * mb, autoSize = true, configuredSizeMb = 2048))
    }

    @Test
    fun `automatic cache size handles zero free space and retains ten gigabyte cap`() {
        assertEquals(1L, calculateVodDiskCacheMaxBytes(0L, autoSize = true, configuredSizeMb = 2048))
        assertEquals(10_240L * mb, calculateVodDiskCacheMaxBytes(100L * 1024L * mb, autoSize = true, configuredSizeMb = 2048))
    }

    @Test
    fun `manual cache size continues to use configured size`() {
        assertEquals(2048L * mb, calculateVodDiskCacheMaxBytes(100L * mb, autoSize = false, configuredSizeMb = 2048))
        assertEquals(mb, calculateVodDiskCacheMaxBytes(100L * mb, autoSize = false, configuredSizeMb = 0))
    }
}
