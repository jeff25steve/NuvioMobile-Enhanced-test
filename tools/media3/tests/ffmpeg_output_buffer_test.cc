#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <vector>

#include "../patches/1.11.1/ffmpeg_output_buffer.h"

namespace {

bool expect(bool condition, const char* message) {
  if (!condition) {
    std::fprintf(stderr, "FAIL: %s\n", message);
    return false;
  }
  return true;
}

}  // namespace

int main() {
  const std::size_t maximum = 64u * 1024u * 1024u;
  std::size_t bytes = 0;
  if (!expect(nuvio_media3::checkedPcmBufferBytes(4, 8, 1024, maximum, &bytes),
              "valid PCM byte calculation was rejected") ||
      !expect(bytes == 32768, "PCM capacity is not bytes-per-sample x channels x samples") ||
      !expect(!nuvio_media3::checkedPcmBufferBytes(0, 2, 1, maximum, &bytes),
              "zero bytes-per-sample was accepted") ||
      !expect(!nuvio_media3::checkedPcmBufferBytes(4, 8, maximum, maximum, &bytes),
              "oversized PCM allocation was accepted") ||
      !expect(!nuvio_media3::checkedOutputCapacity(maximum - 4, 5, maximum, &bytes),
              "overflowing cumulative output capacity was accepted") ||
      !expect(nuvio_media3::checkedOutputCapacity(12, 8, maximum, &bytes) && bytes == 20,
              "valid cumulative output capacity was rejected")) {
    return 1;
  }

  // Reproduce the JNI growth case: output already contains a prefix, Java
  // grows/copies the direct buffer, and the next decoded frame must append.
  std::vector<std::uint8_t> original(8, 0x11);
  std::vector<std::uint8_t> grown(16, 0);
  for (std::size_t i = 0; i < original.size(); ++i) {
    grown[i] = original[i];
  }
  std::uint8_t* cursor = nuvio_media3::outputWritePointer(grown.data(), original.size());
  if (!expect(cursor == grown.data() + 8, "grown output cursor did not restore the written offset")) {
    return 1;
  }
  for (std::size_t i = 0; i < 4; ++i) {
    cursor[i] = 0x22;
  }
  for (std::size_t i = 0; i < 8; ++i) {
    if (!expect(grown[i] == 0x11, "buffer growth overwrote the previously decoded prefix")) {
      return 1;
    }
  }
  for (std::size_t i = 8; i < 12; ++i) {
    if (!expect(grown[i] == 0x22, "new decoded frame was not appended after the prefix")) {
      return 1;
    }
  }

  std::puts("PASS: FFmpeg output growth preserves prior PCM and uses checked byte offsets.");
  return 0;
}
