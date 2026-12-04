/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package androidx.media3.decoder.ffmpeg;

import static org.junit.Assert.assertNotNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.lang.reflect.Method;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Guards the public FFmpeg downmix API consumed by Nuvio's Android player. */
@RunWith(AndroidJUnit4.class)
public final class FfmpegDownmixApiContractTest {

  @Test
  public void rendererExposesTheAppDownmixControlSurface() throws Exception {
    assertNotNull(FfmpegAudioRenderer.class.getMethod("setAudioOutputChannels", String.class, int.class));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("setCenterMixLevelDb", int.class));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("setDownmixNormalizationEnabled", boolean.class));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("isCenterMixActive"));
    assertNotNull(FfmpegAudioRenderer.class.getMethod("isAudioPathActive"));
  }

  @Test
  public void decoderExposesLiveCenterAndNormalizationControls() throws Exception {
    assertNotNull(FfmpegAudioDecoder.class.getMethod("setCenterMixLevelDb", int.class));
    assertNotNull(FfmpegAudioDecoder.class.getMethod("setDownmixNormalizationEnabled", boolean.class));
  }
}
