#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <vector>

#include "../patches/1.11.1/ffmpeg_output_buffer.h"
#include "../patches/1.11.1/ffmpeg_output_format.h"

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

  nuvio_media3::PcmOutputFormat outputFormat = {0, 0};
  const nuvio_media3::PcmOutputFormat emptyFormat = {0, 0};
  if (!expect(nuvio_media3::resolvePcmOutputFormat(
                  8, 48000, 2, false, emptyFormat, &outputFormat),
              "initial downmixed PCM output format was rejected") ||
      !expect(outputFormat.channel_count == 2 && outputFormat.sample_rate == 48000,
              "initial downmixed PCM output format is incorrect")) {
    return 1;
  }

  nuvio_media3::PcmOutputFormat afterInputChange = {0, 0};
  if (!expect(nuvio_media3::resolvePcmOutputFormat(
                  6, 96000, 2, true, outputFormat, &afterInputChange),
              "changed input format was rejected after output format selection") ||
      !expect(afterInputChange.channel_count == 2 && afterInputChange.sample_rate == 48000,
              "downmixed PCM output format changed with the input AVFrame")) {
    return 1;
  }

  nuvio_media3::PcmOutputFormat passthroughFormat = {0, 0};
  if (!expect(nuvio_media3::resolvePcmOutputFormat(
                  2, 44100, 0, false, emptyFormat, &passthroughFormat),
              "initial source-format PCM output was rejected") ||
      !expect(passthroughFormat.channel_count == 2 && passthroughFormat.sample_rate == 44100,
              "initial source-format PCM output is incorrect")) {
    return 1;
  }

  nuvio_media3::PcmOutputFormat afterLayoutChange = {0, 0};
  if (!expect(nuvio_media3::resolvePcmOutputFormat(
                  8, 48000, 0, true, passthroughFormat, &afterLayoutChange),
              "midstream layout change was rejected") ||
      !expect(afterLayoutChange.channel_count == 2 && afterLayoutChange.sample_rate == 44100,
              "midstream layout change altered the Media3 PCM output contract")) {
    return 1;
  }

  nuvio_media3::PcmOutputFormat freshDecoderFormat = {0, 0};
  if (!expect(nuvio_media3::resolvePcmOutputFormat(
                  8, 96000, 0, false, emptyFormat, &freshDecoderFormat),
              "new decoder instance could not select a new output format") ||
      !expect(freshDecoderFormat.channel_count == 8 && freshDecoderFormat.sample_rate == 96000,
              "new decoder instance did not resolve its own output format")) {
    return 1;
  }

  // A metadata-only/initially unknown stream format must remain unresolved.
  // Once the first decoded AVFrame supplies its real layout and rate, the
  // same per-decoder policy must select a valid PCM sink format.
  nuvio_media3::PcmOutputFormat discoveredTrueHdFormat = {0, 0};
  if (!expect(!nuvio_media3::resolvePcmOutputFormat(
                  0, 0, 0, false, emptyFormat, &discoveredTrueHdFormat),
              "initially unknown TrueHD format must not configure the sink") ||
      !expect(nuvio_media3::resolvePcmOutputFormat(
                  8, 48000, 0, false, emptyFormat, &discoveredTrueHdFormat),
              "first decoded TrueHD frame must establish its PCM output format") ||
      !expect(discoveredTrueHdFormat.channel_count == 8 &&
                  discoveredTrueHdFormat.sample_rate == 48000,
              "first decoded TrueHD frame did not establish its actual layout and rate")) {
    return 1;
  }

  if (!expect(!nuvio_media3::resolvePcmOutputFormat(
                  0, 48000, 0, false, emptyFormat, &freshDecoderFormat),
              "unknown channel count was accepted as an output format") ||
      !expect(!nuvio_media3::resolvePcmOutputFormat(
                  2, 0, 0, false, emptyFormat, &freshDecoderFormat),
              "unknown sample rate was accepted as an output format") ||
      !expect(!nuvio_media3::resolvePcmOutputFormat(
                  2, 48000, -1, false, emptyFormat, &freshDecoderFormat),
              "negative requested channel count was accepted")) {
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
