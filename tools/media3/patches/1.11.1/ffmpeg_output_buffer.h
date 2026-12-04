/* SPDX-License-Identifier: GPL-3.0-only */
#pragma once

#include <cstddef>
#include <cstdint>

namespace nuvio_media3 {

// Calculate packed PCM capacity without overflowing size_t. FFmpeg's
// swr_get_out_samples() and swr_convert() use samples per channel.
inline bool checkedPcmBufferBytes(size_t bytesPerSample, size_t channelCount,
                                  size_t sampleCount, size_t maximumBytes,
                                  size_t* resultBytes) {
  if (resultBytes == nullptr || bytesPerSample == 0 || channelCount == 0) {
    return false;
  }
  if (channelCount > maximumBytes / bytesPerSample) {
    return false;
  }
  const size_t bytesPerSampleFrame = bytesPerSample * channelCount;
  if (sampleCount > maximumBytes / bytesPerSampleFrame) {
    return false;
  }
  *resultBytes = bytesPerSampleFrame * sampleCount;
  return true;
}

// Check cumulative output capacity before adding or narrowing to JNI's int.
inline bool checkedOutputCapacity(size_t writtenBytes, size_t additionalBytes,
                                  size_t maximumBytes, size_t* requiredBytes) {
  if (requiredBytes == nullptr || writtenBytes > maximumBytes ||
      additionalBytes > maximumBytes - writtenBytes) {
    return false;
  }
  *requiredBytes = writtenBytes + additionalBytes;
  return true;
}

// The base may change after Java grows its direct ByteBuffer. The byte offset
// must not: it identifies the first unwritten byte in either allocation.
inline uint8_t* outputWritePointer(uint8_t* base, size_t writtenBytes) {
  return base == nullptr ? nullptr : base + writtenBytes;
}

}  // namespace nuvio_media3
