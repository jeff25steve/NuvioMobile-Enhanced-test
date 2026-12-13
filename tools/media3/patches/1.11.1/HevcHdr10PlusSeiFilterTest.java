/*
 * Copyright 2026 Nuvio Mobile Enhanced contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.media3.exoplayer.video;

import static com.google.common.truth.Truth.assertThat;

import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.nio.ByteBuffer;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Tests for the HDR10+ HEVC SEI filter. */
@RunWith(AndroidJUnit4.class)
public final class HevcHdr10PlusSeiFilterTest {

  private static final byte[] NON_HDR10_PLUS_MESSAGE = new byte[] {
    5, 3, (byte) 0xAA, (byte) 0xBB, (byte) 0xCC
  };

  private static final byte[] HDR10_PLUS_MESSAGE = new byte[] {
    4, 10, (byte) 0xB5, 0x00, 0x3C, 0x00, 0x01, 0x04, 0x00, 0x11, 0x22, 0x33
  };

  @Test
  public void removesSingleHdr10PlusSeiNalAndPreservesNeighboringVideoNalUnits() {
    byte[] input = join(
        nal(4, 1, new byte[] {0x55}),
        seiNal(4, new byte[][] {HDR10_PLUS_MESSAGE}),
        nal(4, 1, new byte[] {0x66}));
    byte[] expected = join(
        nal(4, 1, new byte[] {0x55}),
        nal(4, 1, new byte[] {0x66}));

    assertFilteredEquals(input, expected);
  }

  @Test
  public void removesOnlyHdr10PlusMessageWhenSeiNalContainsOtherMessages() {
    byte[] input = seiNal(4, new byte[][] {NON_HDR10_PLUS_MESSAGE, HDR10_PLUS_MESSAGE});
    byte[] expected = seiNal(4, new byte[][] {NON_HDR10_PLUS_MESSAGE});

    assertFilteredEquals(input, expected);
  }

  @Test
  public void removesMultipleHdr10PlusMessagesAndPreservesOtherSeiMessages() {
    byte[] input = seiNal(
        3,
        new byte[][] {HDR10_PLUS_MESSAGE, NON_HDR10_PLUS_MESSAGE, HDR10_PLUS_MESSAGE});
    byte[] expected = seiNal(3, new byte[][] {NON_HDR10_PLUS_MESSAGE});

    assertFilteredEquals(input, expected);
  }

  @Test
  public void preservesEmulationPreventionWhenRebuildingMixedSeiNal() {
    byte[] escapedNonHdrMessage = new byte[] {5, 4, 0, 0, 1, 0x55};
    byte[] input = seiNal(4, new byte[][] {escapedNonHdrMessage, HDR10_PLUS_MESSAGE});
    byte[] expected = seiNal(4, new byte[][] {escapedNonHdrMessage});

    assertFilteredEquals(input, expected);
  }

  @Test
  public void preservesLiteralThreeAfterEmulationPreventionByte() {
    byte[] nonHdrMessageWithLiteralThree =
        new byte[] {5, 6, 0, 0, 3, 0, 0, 1};
    byte[] input = seiNal(
        4, new byte[][] {nonHdrMessageWithLiteralThree, HDR10_PLUS_MESSAGE});
    byte[] expected = seiNal(4, new byte[][] {nonHdrMessageWithLiteralThree});

    assertFilteredEquals(input, expected);
  }

  @Test
  public void preservesNonHdr10PlusT35AndUnregisteredMessages() {
    byte[] nonHdrT35 = new byte[] {4, 7, (byte) 0xB5, 0, 0x3C, 0, 2, 1, 0};
    byte[] input = seiNal(4, new byte[][] {NON_HDR10_PLUS_MESSAGE, nonHdrT35});
    assertFilteredEquals(input, input);
  }

  @Test
  public void preservesHdr10PlusApplicationVersionsOutsideSupportedRange() {
    byte[] futureVersion = HDR10_PLUS_MESSAGE.clone();
    futureVersion[8] = 2;
    byte[] input = seiNal(4, new byte[][] {futureVersion});

    assertFilteredEquals(input, input);
  }

  @Test
  public void supportsSuffixSeiAndThreeByteStartCodes() {
    byte[] input = seiNal(3, new byte[][] {HDR10_PLUS_MESSAGE}, /* suffix= */ true);
    assertFilteredEquals(input, new byte[0]);
  }

  @Test
  public void preservesBufferPositionAndCompactsOnlyWithinOriginalLimit() {
    byte[] sample = join(
        new byte[] {9, 8},
        seiNal(4, new byte[][] {HDR10_PLUS_MESSAGE}),
        nal(4, 1, new byte[] {0x44}));
    ByteBuffer buffer = ByteBuffer.wrap(sample);
    buffer.position(2);
    int originalPosition = buffer.position();

    HevcHdr10PlusSeiFilter.stripHdr10PlusSeiFromBuffer(buffer);

    assertThat(buffer.position()).isEqualTo(originalPosition);
    assertThat(buffer.limit()).isEqualTo(sample.length - seiNal(4, new byte[][] {HDR10_PLUS_MESSAGE}).length);
    assertThat(readRange(buffer, originalPosition, buffer.limit()))
        .isEqualTo(nal(4, 1, new byte[] {0x44}));
  }

  @Test
  public void malformedOrTruncatedSeiIsPreserved() {
    byte[] malformed = new byte[] {
      0, 0, 0, 1, 0x4E, 1, 4, 0x40, (byte) 0xB5, 0, 0x3C, 0x80
    };
    assertFilteredEquals(malformed, malformed);
  }

  @Test
  public void doesNotMutateReadOnlyBuffers() {
    byte[] input = seiNal(4, new byte[][] {HDR10_PLUS_MESSAGE});
    ByteBuffer readOnly = ByteBuffer.wrap(input).asReadOnlyBuffer();
    HevcHdr10PlusSeiFilter.stripHdr10PlusSeiFromBuffer(readOnly);
    assertThat(readRange(readOnly, 0, readOnly.limit())).isEqualTo(input);
  }

  @Test
  public void nativeDolbyVisionProfile8IsTheOnlyCodecPathThatEnablesFiltering() {
    Format profile8 = new Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
        .setCodecs("dvhe.08.06")
        .build();
    Format profile7 = new Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
        .setCodecs("dvhe.07.06")
        .build();
    Format profile5 = new Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
        .setCodecs("dvhe.05.06")
        .build();

    assertThat(MediaCodecVideoRenderer.shouldSuppressHdr10PlusMetadataForNativeDolbyVisionProfile8(
        profile8, MimeTypes.VIDEO_DOLBY_VISION)).isTrue();
    assertThat(MediaCodecVideoRenderer.shouldSuppressHdr10PlusMetadataForNativeDolbyVisionProfile8(
        profile8, MimeTypes.VIDEO_H265)).isFalse();
    assertThat(MediaCodecVideoRenderer.shouldSuppressHdr10PlusMetadataForNativeDolbyVisionProfile8(
        profile7, MimeTypes.VIDEO_DOLBY_VISION)).isFalse();
    assertThat(MediaCodecVideoRenderer.shouldSuppressHdr10PlusMetadataForNativeDolbyVisionProfile8(
        profile5, MimeTypes.VIDEO_DOLBY_VISION)).isFalse();
    assertThat(MediaCodecVideoRenderer.shouldSuppressHdr10PlusMetadataForNativeDolbyVisionProfile8(
        new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265)
            .setCodecs("hvc1.2.4.L153.B0").build(),
        MimeTypes.VIDEO_DOLBY_VISION)).isFalse();
  }

  @Test
  public void hdr10PlusOutOfBandMetadataIsForwardedOnlyWhenNotSuppressed() {
    assertThat(MediaCodecVideoRenderer.shouldSendHdr10PlusOutOfBandMetadata(
        true, false)).isTrue();
    assertThat(MediaCodecVideoRenderer.shouldSendHdr10PlusOutOfBandMetadata(
        true, true)).isFalse();
    assertThat(MediaCodecVideoRenderer.shouldSendHdr10PlusOutOfBandMetadata(
        false, false)).isFalse();
  }

  private static void assertFilteredEquals(byte[] input, byte[] expected) {
    ByteBuffer buffer = ByteBuffer.wrap(input.clone());
    HevcHdr10PlusSeiFilter.stripHdr10PlusSeiFromBuffer(buffer);
    assertThat(readRange(buffer, buffer.position(), buffer.limit())).isEqualTo(expected);
  }

  private static byte[] readRange(ByteBuffer buffer, int start, int end) {
    byte[] result = new byte[end - start];
    for (int i = 0; i < result.length; i++) {
      result[i] = buffer.get(start + i);
    }
    return result;
  }

  private static byte[] seiNal(int startCodeLength, byte[][] messages) {
    return seiNal(startCodeLength, messages, false);
  }

  private static byte[] seiNal(int startCodeLength, byte[][] messages, boolean suffix) {
    ByteBuffer rbsp = ByteBuffer.allocate(1024);
    for (byte[] message : messages) {
      rbsp.put(message);
    }
    rbsp.put((byte) 0x80);
    byte[] escaped = addEmulationPrevention(rbsp.array(), rbsp.position());
    byte[] startCode = startCodeLength == 3
        ? new byte[] {0, 0, 1}
        : new byte[] {0, 0, 0, 1};
    byte[] header = suffix
        ? new byte[] {0x50, 0x01}
        : new byte[] {0x4E, 0x01};
    return join(startCode, header, escaped);
  }

  private static byte[] nal(int startCodeLength, int nalType, byte[] payload) {
    byte[] startCode = startCodeLength == 3
        ? new byte[] {0, 0, 1}
        : new byte[] {0, 0, 0, 1};
    byte firstHeaderByte = (byte) (nalType << 1);
    return join(startCode, new byte[] {firstHeaderByte, 0x01}, payload);
  }

  private static byte[] addEmulationPrevention(byte[] rbsp, int length) {
    ByteBuffer output = ByteBuffer.allocate(length * 2);
    int zeroCount = 0;
    for (int i = 0; i < length; i++) {
      int value = rbsp[i] & 0xFF;
      if (zeroCount >= 2 && value <= 3) {
        output.put((byte) 3);
        zeroCount = 0;
      }
      output.put((byte) value);
      zeroCount = value == 0 ? zeroCount + 1 : 0;
    }
    byte[] result = new byte[output.position()];
    output.flip();
    output.get(result);
    return result;
  }

  private static byte[] join(byte[]... parts) {
    int length = 0;
    for (byte[] part : parts) {
      length += part.length;
    }
    byte[] result = new byte[length];
    int position = 0;
    for (byte[] part : parts) {
      System.arraycopy(part, 0, result, position, part.length);
      position += part.length;
    }
    return result;
  }
}
