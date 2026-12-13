package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartHdrCapabilityTest {
    @Test
    fun hlgIsDistinctFromHdr10AndDolbyVision() {
        assertEquals(SmartHdr.HLG, SmartStreamQuality.readHdrForTest("Show.HLG.2160p"))
        assertEquals(SmartHdr.HLG_PLUS, SmartStreamQuality.readHdrForTest("Show.HLGPlus.2160p"))
        assertEquals(SmartHdr.HLG_PLUS, SmartStreamQuality.readHdrForTest("Show.HLG+.2160p"))
        assertEquals(SmartHdr.HDR10, SmartStreamQuality.readHdrForTest("Show.HDR10.2160p"))
        assertEquals(SmartHdr.HDR10_PLUS, SmartStreamQuality.readHdrForTest("Show.HDR10Plus.2160p"))
        assertEquals(SmartHdr.DOLBY_VISION, SmartStreamQuality.readHdrForTest("Show.DOVI.2160p"))
    }

    @Test
    fun hdr10PlusBaseLayerIsCompatibleWhileHlgRemainsDistinct() {
        assertTrue(SmartHdr.HDR10.isDisplayCompatibleWith(setOf(SmartHdr.HDR10)))
        assertTrue(SmartHdr.HLG.isDisplayCompatibleWith(setOf(SmartHdr.HLG)))
        assertTrue(SmartHdr.HDR10_PLUS.isDisplayCompatibleWith(setOf(SmartHdr.HDR10)))
        assertFalse(SmartHdr.DOLBY_VISION.isDisplayCompatibleWith(setOf(SmartHdr.HDR10)))
        assertFalse(SmartHdr.HLG.isDisplayCompatibleWith(setOf(SmartHdr.HDR10)))
        assertTrue(SmartHdr.HLG_PLUS.isDisplayCompatibleWith(setOf(SmartHdr.HLG_PLUS)))
        assertFalse(SmartHdr.HLG_PLUS.isDisplayCompatibleWith(setOf(SmartHdr.HLG)))
    }

    @Test
    fun hdr10AndHdr10PlusShareBackwardCompatibleBaseLayer() {
        assertTrue(SmartHdr.HDR10.isDisplayCompatibleWith(setOf(SmartHdr.HDR10_PLUS)))
        assertTrue(SmartHdr.HDR10_PLUS.isDisplayCompatibleWith(setOf(SmartHdr.HDR10)))
        assertTrue(SmartHdr.HDR10_PLUS.isDisplayCompatibleWith(setOf(SmartHdr.HDR10_PLUS)))
    }

    @Test
    fun hdr10PlusBaseLayerFallbackDoesNotClaimDynamicMetadataSupport() {
        val hdr10OnlyDisplay = setOf(SmartHdr.HDR10)
        assertTrue(SmartHdr.HDR10_PLUS.isDisplayCompatibleWith(hdr10OnlyDisplay))
        assertFalse(SmartHdr.HDR10_PLUS in hdr10OnlyDisplay)
    }

    @Test
    fun hdr10PlusTokenMustEndAtAFormatBoundary() {
        assertEquals(null, SmartStreamQuality.readHdrForTest("Show.HDR10PlusExtra.2160p"))
        assertEquals(SmartHdr.HDR10_PLUS, SmartStreamQuality.readHdrForTest("Show.HDR10Plus.2160p"))
        assertEquals(SmartHdr.HDR10_PLUS, SmartStreamQuality.readHdrForTest("Show.HDR10P.2160p"))
    }

    @Test
    fun codec4kCapabilityDoesNotLeakAcrossCodecs() {
        val hevcOnly = SmartScreenInfo(
            longSidePx = 3840,
            shortSidePx = 2160,
            hdrFormats = emptySet(),
            hevcHardware = true,
            av1Hardware = true,
            decodes4k = true,
            hevc4k = true,
            av1_4k = false,
            externalDisplay = false,
            isTablet = false,
        )
        assertTrue(hevcOnly.supports4k(SmartCodec.HEVC))
        assertFalse(hevcOnly.supports4k(SmartCodec.AV1))

        val av1Only = hevcOnly.copy(hevc4k = false, av1_4k = true)
        assertFalse(av1Only.supports4k(SmartCodec.HEVC))
        assertTrue(av1Only.supports4k(SmartCodec.AV1))
    }

    @Test
    fun hdrDisplayCapabilityUnknownIsNotAssumedToSupportAnyHdrFormat() {
        assertFalse(smartHdrFormatsFromDisplayTypes(null).isKnown)
        val knownSdr = smartHdrFormatsFromDisplayTypes(emptySet())
        assertTrue(knownSdr.isKnown)
        assertTrue(knownSdr.formats.isEmpty())
        assertEquals(setOf(SmartHdr.HDR10, SmartHdr.HLG, SmartHdr.HLG_PLUS), smartHdrFormatsFromDisplayTypes(setOf(2, 3, 6)).formats)
    }
}