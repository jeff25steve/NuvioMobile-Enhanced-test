/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package androidx.media3.decoder.ffmpeg;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Guards the public FFmpeg downmix API consumed by Nuvio's Android player. */
@RunWith(AndroidJUnit4.class)
public final class FfmpegDownmixApiContractTest {

  @Test
  public void outputGrowthUsesGeometricCapacityWithoutShrinking() {
    assertEquals(120, FfmpegAudioDecoder.getGeometricOutputBufferCapacity(64, 120));
    assertEquals(150, FfmpegAudioDecoder.getGeometricOutputBufferCapacity(100, 120));
    assertEquals(4096, FfmpegAudioDecoder.getGeometricOutputBufferCapacity(0, 4096));
  }

  @Test
  public void outputGrowthIsCappedAndRejectsInvalidSizes() {
    int maximum = 64 * 1024 * 1024;
    assertEquals(
        maximum,
        FfmpegAudioDecoder.getGeometricOutputBufferCapacity(maximum - 1, maximum - 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> FfmpegAudioDecoder.getGeometricOutputBufferCapacity(0, maximum + 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> FfmpegAudioDecoder.getGeometricOutputBufferCapacity(-1, 1));
  }

  @Test
  public void rendererExposesTheAppDownmixControlSurface() throws Exception {
    assertNotNull(
        FfmpegAudioRenderer.class.getMethod("setAudioOutputChannels", String.class, int.class));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("setCenterMixLevelDb", int.class));
    assertNotNull(
        FfmpegAudioRenderer.class.getMethod("setDownmixNormalizationEnabled", boolean.class));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("isCenterMixActive"));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("isAudioPathActive"));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("getActiveDecoderName"));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("getActiveOutputChannelCount"));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("getActiveOutputSampleRate"));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("getActiveOutputEncoding"));
  }

  @Test
  public void decoderExposesLiveCenterAndNormalizationControls() throws Exception {
    assertNotNull(FfmpegAudioDecoder.class.getMethod("setCenterMixLevelDb", int.class));
    assertNotNull(FfmpegAudioDecoder.class.getMethod("setDownmixNormalizationEnabled", boolean.class));
  }
}
