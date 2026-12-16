/* SPDX-License-Identifier: GPL-3.0-only */
#pragma once

namespace nuvio_media3 {

// The Media3 AudioSink is configured from the first decoded output buffer.
// Keep that PCM channel count and rate for the lifetime of the decoder, while
// allowing the resampler input to follow later AVFrame format changes.
struct PcmOutputFormat {
  int channel_count;
  int sample_rate;
};

inline bool resolvePcmOutputFormat(int inputChannelCount, int inputSampleRate,
                                   int requestedOutputChannelCount,
                                   bool hasFixedOutputFormat,
                                   const PcmOutputFormat& fixedOutputFormat,
                                   PcmOutputFormat* outputFormat) {
  if (outputFormat == nullptr || inputChannelCount <= 0 || inputSampleRate <= 0 ||
      requestedOutputChannelCount < 0) {
    return false;
  }

  if (hasFixedOutputFormat) {
    if (fixedOutputFormat.channel_count <= 0 || fixedOutputFormat.sample_rate <= 0) {
      return false;
    }
    *outputFormat = fixedOutputFormat;
    return true;
  }

  outputFormat->channel_count =
      requestedOutputChannelCount > 0 && inputChannelCount > requestedOutputChannelCount
          ? requestedOutputChannelCount
          : inputChannelCount;
  outputFormat->sample_rate = inputSampleRate;
  return outputFormat->channel_count > 0;
}

}  // namespace nuvio_media3
