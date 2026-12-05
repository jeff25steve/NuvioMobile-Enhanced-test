/* SPDX-License-Identifier: GPL-3.0-only */
#pragma once

#include <cstddef>
#include <cstdint>

namespace nuvio_media3 {

// Calculate packed PCM capacity without overflowing std::size_t. FFmpeg's
// swr_get_out_samples() and swr_convert() use samples per channel.
inline bool checkedPcmBufferBytes(std::size_t bytesPerSample, std::size_t channelCount,
                                  std::size_t sampleCount, std::size_t maximumBytes,
                                  std::size_t* resultBytes) {
  if (resultBytes == nullptr || bytesPerSample == 0 || channelCount == 0) {
    return false;
  }
  if (channelCount > maximumBytes / bytesPerSample) {
    return false;
  }
  const std::size_t bytesPerSampleFrame = bytesPerSample * channelCount;
  if (sampleCount > maximumBytes / bytesPerSampleFrame) {
    return false;
  }
  *resultBytes = bytesPerSampleFrame * sampleCount;
  return true;
}

// Check cumulative output capacity before adding or narrowing to JNI's int.
inline bool checkedOutputCapacity(std::size_t writtenBytes, std::size_t additionalBytes,
                                  std::size_t maximumBytes, std::size_t* requiredBytes) {
  if (requiredBytes == nullptr || writtenBytes > maximumBytes ||
      additionalBytes > maximumBytes - writtenBytes) {
    return false;
  }
  *requiredBytes = writtenBytes + additionalBytes;
  return true;
}

// The base may change after Java grows its direct ByteBuffer. The byte offset
// must not: it identifies the first unwritten byte in either allocation.
inline std::uint8_t* outputWritePointer(std::uint8_t* base, std::size_t writtenBytes) {
  return base == nullptr ? nullptr : base + writtenBytes;
}

}  // namespace nuvio_media3
