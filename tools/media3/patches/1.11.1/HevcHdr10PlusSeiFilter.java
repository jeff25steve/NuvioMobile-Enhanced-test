/*
 * Copyright 2026 The Android Open Source Project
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

import androidx.media3.common.util.UnstableApi;
import java.nio.ByteBuffer;

/**
 * Removes only HDR10+ ST 2094-40 messages from Annex-B HEVC SEI NAL units.
 *
 * <p>Malformed or oversized NAL units are left unchanged. Other SEI messages are preserved.
 */
@UnstableApi
final class HevcHdr10PlusSeiFilter {

  private static final int PREFIX_SEI_NAL_UNIT_TYPE = 39;
  private static final int SUFFIX_SEI_NAL_UNIT_TYPE = 40;
  private static final int SEI_PAYLOAD_TYPE_USER_DATA_REGISTERED_T35 = 4;
  private static final int HDR10_PLUS_COUNTRY_CODE = 0xB5;
  private static final int HDR10_PLUS_PROVIDER_CODE = 0x003C;
  private static final int HDR10_PLUS_ORIENTED_CODE = 0x0001;
  private static final int HDR10_PLUS_APPLICATION_IDENTIFIER = 4;
  private static final int MAX_SEI_RBSP_BYTES = 64 * 1024;

  private static final ThreadLocal<Scratch> SCRATCH =
      ThreadLocal.withInitial(Scratch::new);

  private HevcHdr10PlusSeiFilter() {}

  /**
   * Removes HDR10+ SEI messages in place. The caller must gate this to native Dolby Vision
   * Profile 8 decoding and must not pass encrypted or read-only buffers.
   */
  static void stripHdr10PlusSeiFromBuffer(ByteBuffer data) {
    int originalPosition = data.position();
    int originalLimit = data.limit();
    if (originalLimit - originalPosition < 7
        || data.isReadOnly()
        || startCodeLengthAt(data, originalPosition, originalLimit) == 0) {
      return;
    }

    Scratch scratch = SCRATCH.get();
    int writePosition = originalPosition;
    int nalStart = originalPosition;

    while (nalStart < originalLimit) {
      int startCodeLength = startCodeLengthAt(data, nalStart, originalLimit);
      if (startCodeLength == 0) {
        // Annex-B framing is no longer trustworthy. Keep the remaining bytes unchanged.
        copyForward(data, nalStart, originalLimit, writePosition);
        writePosition += originalLimit - nalStart;
        break;
      }

      int nalHeaderStart = nalStart + startCodeLength;
      int rbspStart = nalHeaderStart + 2;
      if (rbspStart > originalLimit) {
        copyForward(data, nalStart, originalLimit, writePosition);
        writePosition += originalLimit - nalStart;
        break;
      }

      int nalEnd = findNextStartCode(data, rbspStart, originalLimit);
      int nalType = nalHeaderStart + 1 < nalEnd
          ? (data.get(nalHeaderStart) & 0x7E) >> 1
          : -1;

      int filteredRbspLength = -1;
      if (nalType == PREFIX_SEI_NAL_UNIT_TYPE || nalType == SUFFIX_SEI_NAL_UNIT_TYPE) {
        filteredRbspLength = filterSeiNal(data, rbspStart, nalEnd, scratch);
      }

      if (filteredRbspLength >= 0) {
        if (filteredRbspLength == 0) {
          // The NAL contained only HDR10+ messages and its trailing bits.
        } else {
          int encodedLength = encodedRbspLength(scratch.filtered, filteredRbspLength);
          int originalNalLength = nalEnd - nalStart;
          int newNalLength = startCodeLength + 2 + encodedLength;
          if (encodedLength < 0 || newNalLength > originalNalLength) {
            // Never grow a sample buffer; fail open if compaction cannot be guaranteed.
            copyForward(data, nalStart, nalEnd, writePosition);
            writePosition += nalEnd - nalStart;
          } else {
            copyForward(data, nalStart, rbspStart, writePosition);
            writePosition += rbspStart - nalStart;
            writeEncodedRbsp(data, writePosition, scratch.filtered, filteredRbspLength);
            writePosition += encodedLength;
          }
        }
      } else {
        copyForward(data, nalStart, nalEnd, writePosition);
        writePosition += nalEnd - nalStart;
      }

      if (nalEnd == originalLimit) {
        break;
      }
      nalStart = nalEnd;
    }

    data.limit(writePosition);
    data.position(originalPosition);
  }

  /**
   * Returns -1 for no change/invalid data, 0 to remove the complete SEI NAL, or the filtered RBSP
   * length when a rebuilt NAL should be emitted.
   */
  private static int filterSeiNal(
      ByteBuffer data, int rbspStart, int nalEnd, Scratch scratch) {
    int rbspLength = 0;
    int zeroCount = 0;
    for (int i = rbspStart; i < nalEnd; i++) {
      int value = data.get(i) & 0xFF;
      if (zeroCount >= 2 && value == 0x03) {
        // Emulation-prevention byte. Keep the preceding zero run for the next RBSP byte.
        continue;
      }
      if (rbspLength >= MAX_SEI_RBSP_BYTES || !scratch.ensureCapacity(rbspLength + 1)) {
        return -1;
      }
      scratch.rbsp[rbspLength++] = (byte) value;
      zeroCount = value == 0 ? zeroCount + 1 : 0;
    }

    if (rbspLength == 0) {
      return -1;
    }

    int position = 0;
    int filteredLength = 0;
    boolean foundHdr10Plus = false;
    boolean foundTrailingBits = false;
    while (position < rbspLength) {
      if (isTrailingBits(scratch.rbsp, position, rbspLength)) {
        int trailingLength = rbspLength - position;
        System.arraycopy(
            scratch.rbsp, position, scratch.filtered, filteredLength, trailingLength);
        filteredLength += trailingLength;
        foundTrailingBits = true;
        break;
      }

      int messageStart = position;
      IntResult payloadType = readExtendedValue(scratch.rbsp, position, rbspLength);
      if (!payloadType.valid) {
        return -1;
      }
      position = payloadType.nextPosition;
      IntResult payloadSize = readExtendedValue(scratch.rbsp, position, rbspLength);
      if (!payloadSize.valid) {
        return -1;
      }
      position = payloadSize.nextPosition;
      if (payloadSize.value > rbspLength - position) {
        return -1;
      }
      int payloadStart = position;
      int messageEnd = payloadStart + payloadSize.value;

      if (isHdr10PlusMessage(
          scratch.rbsp, payloadType.value, payloadStart, payloadSize.value)) {
        foundHdr10Plus = true;
      } else {
        int messageLength = messageEnd - messageStart;
        System.arraycopy(
            scratch.rbsp, messageStart, scratch.filtered, filteredLength, messageLength);
        filteredLength += messageLength;
      }
      position = messageEnd;
    }

    if (!foundHdr10Plus || !foundTrailingBits) {
      return -1;
    }

    // Only trailing bits remain: the entire SEI NAL can be dropped.
    return filteredLength <= 1 ? 0 : filteredLength;
  }

  private static boolean isHdr10PlusMessage(
      byte[] rbsp, int payloadType, int payloadStart, int payloadSize) {
    if (payloadType != SEI_PAYLOAD_TYPE_USER_DATA_REGISTERED_T35 || payloadSize < 7) {
      return false;
    }
    return (rbsp[payloadStart] & 0xFF) == HDR10_PLUS_COUNTRY_CODE
        && (((rbsp[payloadStart + 1] & 0xFF) << 8)
                | (rbsp[payloadStart + 2] & 0xFF))
            == HDR10_PLUS_PROVIDER_CODE
        && (((rbsp[payloadStart + 3] & 0xFF) << 8)
                | (rbsp[payloadStart + 4] & 0xFF))
            == HDR10_PLUS_ORIENTED_CODE
        && (rbsp[payloadStart + 5] & 0xFF) == HDR10_PLUS_APPLICATION_IDENTIFIER
        && (rbsp[payloadStart + 6] & 0xFF) <= 1;
  }

  private static IntResult readExtendedValue(byte[] data, int position, int limit) {
    int value = 0;
    while (position < limit) {
      int next = data[position++] & 0xFF;
      if (value > MAX_SEI_RBSP_BYTES - next) {
        return IntResult.INVALID;
      }
      value += next;
      if (next != 0xFF) {
        return new IntResult(value, position, true);
      }
    }
    return IntResult.INVALID;
  }

  private static boolean isTrailingBits(byte[] data, int position, int limit) {
    if ((data[position] & 0xFF) != 0x80) {
      return false;
    }
    for (int i = position + 1; i < limit; i++) {
      if (data[i] != 0) {
        return false;
      }
    }
    return true;
  }

  private static int encodedRbspLength(byte[] rbsp, int length) {
    int encodedLength = 0;
    int zeroCount = 0;
    for (int i = 0; i < length; i++) {
      int value = rbsp[i] & 0xFF;
      if (zeroCount >= 2 && value <= 3) {
        encodedLength++;
        zeroCount = 0;
      }
      encodedLength++;
      zeroCount = value == 0 ? zeroCount + 1 : 0;
    }
    return encodedLength;
  }

  private static void writeEncodedRbsp(
      ByteBuffer destination, int position, byte[] rbsp, int length) {
    int zeroCount = 0;
    for (int i = 0; i < length; i++) {
      int value = rbsp[i] & 0xFF;
      if (zeroCount >= 2 && value <= 3) {
        destination.put(position++, (byte) 0x03);
        zeroCount = 0;
      }
      destination.put(position++, (byte) value);
      zeroCount = value == 0 ? zeroCount + 1 : 0;
    }
  }

  private static int startCodeLengthAt(ByteBuffer data, int position, int limit) {
    if (position + 3 < limit
        && data.get(position) == 0
        && data.get(position + 1) == 0
        && data.get(position + 2) == 0
        && data.get(position + 3) == 1) {
      return 4;
    }
    if (position + 2 < limit
        && data.get(position) == 0
        && data.get(position + 1) == 0
        && data.get(position + 2) == 1) {
      return 3;
    }
    return 0;
  }

  private static int findNextStartCode(ByteBuffer data, int position, int limit) {
    for (int i = position; i + 2 < limit; i++) {
      if (startCodeLengthAt(data, i, limit) != 0) {
        return i;
      }
    }
    return limit;
  }

  private static void copyForward(ByteBuffer data, int from, int to, int destination) {
    for (int i = from; i < to; i++) {
      data.put(destination++, data.get(i));
    }
  }

  private static final class Scratch {
    byte[] rbsp = new byte[1024];
    byte[] filtered = new byte[1024];

    boolean ensureCapacity(int required) {
      if (required > MAX_SEI_RBSP_BYTES) {
        return false;
      }
      if (required > rbsp.length) {
        int capacity = Math.min(MAX_SEI_RBSP_BYTES, Math.max(required, rbsp.length * 2));
        rbsp = new byte[capacity];
        filtered = new byte[capacity];
      }
      return true;
    }
  }

  private static final class IntResult {
    static final IntResult INVALID = new IntResult(0, 0, false);
    final int value;
    final int nextPosition;
    final boolean valid;

    IntResult(int value, int nextPosition, boolean valid) {
      this.value = value;
      this.nextPosition = nextPosition;
      this.valid = valid;
    }
  }
}
