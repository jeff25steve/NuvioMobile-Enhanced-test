package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSearchRecognizerRmsTest {

    @Test
    fun recognizerRmsFallbackPreservesQuietSpeechBelowOneDecibel() {
        assertEquals(0f, normalizeVoiceSearchRecognizerRms(-2f), 0.0001f)
        assertEquals(1f / 6f, normalizeVoiceSearchRecognizerRms(0f), 0.0001f)
        assertEquals(0.25f, normalizeVoiceSearchRecognizerRms(1f), 0.0001f)
        assertEquals(0.5f, normalizeVoiceSearchRecognizerRms(4f), 0.0001f)
        assertEquals(1f, normalizeVoiceSearchRecognizerRms(10f), 0.0001f)
    }

    @Test
    fun recognizerRmsFallbackClampsOutOfRangeAndInvalidMeterValues() {
        assertEquals(0f, normalizeVoiceSearchRecognizerRms(-100f), 0.0001f)
        assertEquals(1f, normalizeVoiceSearchRecognizerRms(100f), 0.0001f)
        assertEquals(0f, normalizeVoiceSearchRecognizerRms(Float.NaN), 0.0001f)
        assertEquals(0f, normalizeVoiceSearchRecognizerRms(Float.NEGATIVE_INFINITY), 0.0001f)
        assertEquals(1f, normalizeVoiceSearchRecognizerRms(Float.POSITIVE_INFINITY), 0.0001f)
    }
}
