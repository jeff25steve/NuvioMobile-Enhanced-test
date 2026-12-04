/* SPDX-License-Identifier: GPL-3.0-only */
#pragma once

#include <algorithm>
#include <cmath>

namespace nuvio_media3 {

// AVDownmixInfo carries linear scale factors. The user setting is a dB offset;
// convert to dB for the offset calculation, then return a linear scale factor
// because libswresample's rematrix implementation consumes linear coefficients.
inline double applyCenterMixDbOffset(double baseLinearScale, int userOffsetDb) {
  const double defaultLinearScale = 0.7071067811865476;
  if (!std::isfinite(baseLinearScale)) {
    baseLinearScale = defaultLinearScale;
  }
  if (baseLinearScale <= 0.0) {
    return baseLinearScale;
  }

  const double baseDb = 20.0 * std::log10(baseLinearScale);
  const double boundedOffsetDb =
      std::max(-32.0, std::min(32.0, static_cast<double>(userOffsetDb)));
  const double adjustedLinearScale =
      std::pow(10.0, (baseDb + boundedOffsetDb) / 20.0);
  return std::max(0.0, std::min(32.0, adjustedLinearScale));
}

}  // namespace nuvio_media3
