#include <cmath>
#include <cstdio>

#include "../patches/1.11.1/downmix_math.h"

namespace {

bool near(double actual, double expected) {
  return std::fabs(actual - expected) < 0.00001;
}

}  // namespace

int main() {
  const double minus3Db = 0.7071067811865476;
  if (!near(nuvio_media3::applyCenterMixDbOffset(minus3Db, 0), minus3Db)) {
    std::fprintf(stderr, "0 dB offset changed the metadata center level\n");
    return 1;
  }
  if (!near(nuvio_media3::applyCenterMixDbOffset(minus3Db, -3), 0.5)) {
    std::fprintf(stderr, "-3 dB center offset did not halve the linear amplitude\n");
    return 1;
  }
  if (!near(nuvio_media3::applyCenterMixDbOffset(minus3Db, 3), 1.0)) {
    std::fprintf(stderr, "+3 dB center offset did not restore unity amplitude\n");
    return 1;
  }
  if (nuvio_media3::applyCenterMixDbOffset(0.0, 12) != 0.0) {
    std::fprintf(stderr, "A disabled center channel was unexpectedly enabled\n");
    return 1;
  }
  if (!near(nuvio_media3::applyCenterMixDbOffset(minus3Db, 100),
            nuvio_media3::applyCenterMixDbOffset(minus3Db, 32))) {
    std::fprintf(stderr, "Positive center offset was not bounded\n");
    return 1;
  }
  if (!near(nuvio_media3::applyCenterMixDbOffset(minus3Db, -100),
            nuvio_media3::applyCenterMixDbOffset(minus3Db, -32))) {
    std::fprintf(stderr, "Negative center offset was not bounded\n");
    return 1;
  }
  if (!near(nuvio_media3::applyCenterMixDbOffset(NAN, 0), minus3Db)) {
    std::fprintf(stderr, "Non-finite stream metadata did not use the safe default\n");
    return 1;
  }
  std::puts("PASS: FFmpeg center-mix linear scale and dB offset math.");
  return 0;
}
