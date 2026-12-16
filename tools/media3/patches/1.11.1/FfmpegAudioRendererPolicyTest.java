/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package androidx.media3.decoder.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.media3.common.Format;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Regression tests for renderer policies when container audio metadata is incomplete. */
@RunWith(AndroidJUnit4.class)
public final class FfmpegAudioRendererPolicyTest {

  @Test
  public void unknownInputChannelsPreserveConfiguredOutputTarget() {
    assertEquals(
        2,
        FfmpegAudioRenderer.resolveOutputChannelCount(Format.NO_VALUE, 2));
    assertEquals(
        0,
        FfmpegAudioRenderer.resolveOutputChannelCount(Format.NO_VALUE, 0));
    assertEquals(
        2,
        FfmpegAudioRenderer.resolveOutputChannelCount(0, 2));
  }

  @Test
  public void knownInputChannelsNeverUpscaleToRequestedTarget() {
    assertEquals(2, FfmpegAudioRenderer.resolveOutputChannelCount(8, 2));
    assertEquals(2, FfmpegAudioRenderer.resolveOutputChannelCount(2, 2));
    assertEquals(1, FfmpegAudioRenderer.resolveOutputChannelCount(1, 2));
    assertEquals(8, FfmpegAudioRenderer.resolveOutputChannelCount(8, 0));
  }

  @Test
  public void requestedLayoutSurvivesUnknownInputMetadata() {
    assertEquals(
        "stereo",
        FfmpegAudioRenderer.resolveRequestedOutputLayoutName("stereo", Format.NO_VALUE, 2));
    assertEquals(
        "stereo",
        FfmpegAudioRenderer.resolveRequestedOutputLayoutName("stereo", 8, 2));
    assertNull(
        FfmpegAudioRenderer.resolveRequestedOutputLayoutName("stereo", 2, 2));
    assertNull(
        FfmpegAudioRenderer.resolveRequestedOutputLayoutName("stereo", Format.NO_VALUE, 0));
  }
}
