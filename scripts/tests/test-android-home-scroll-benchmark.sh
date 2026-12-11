#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
SOURCE="$ROOT_DIR/baselineProfile/src/main/java/com/nuvio/android/baselineprofile/HomeScrollBenchmark.java"
WORKFLOW="$ROOT_DIR/.github/workflows/pr-full-debug-build.yml"

[ -s "$SOURCE" ] || {
  echo "FAIL: Home scroll frame benchmark source is missing." >&2
  exit 1
}

for expected in \
  'public final class HomeScrollBenchmark' \
  'new FrameTimingMetric()' \
  'new CompilationMode.Partial(BaselineProfileMode.Require)' \
  'private static final int ITERATIONS = 10;' \
  'scope -> {' \
  'StartupReadiness.awaitHomeAndFullyDrawn(' \
  '"nuvio_benchmark_home_scroll"' \
  'Direction.DOWN' \
  'Direction.UP'; do
  grep -Fq "$expected" "$SOURCE" || {
    echo "FAIL: Home scroll frame benchmark is missing '$expected'." >&2
    exit 1
  }
done

measure_call="$(sed -n '/benchmarkRule.measureRepeated(/,/^        );/p' "$SOURCE")"
metrics_line="$(printf '%s\n' "$measure_call" | grep -nF 'singletonList(new FrameTimingMetric())' | cut -d: -f1)"
compilation_line="$(printf '%s\n' "$measure_call" | grep -nF 'new CompilationMode.Partial(BaselineProfileMode.Require)' | cut -d: -f1)"
startup_mode_line="$(printf '%s\n' "$measure_call" | grep -nF 'null,' | cut -d: -f1)"
iterations_line="$(printf '%s\n' "$measure_call" | grep -nF 'ITERATIONS,' | cut -d: -f1)"
[ -n "$metrics_line" ] && [ -n "$compilation_line" ] && [ -n "$startup_mode_line" ] && [ -n "$iterations_line" ] &&
  [ "$metrics_line" -lt "$compilation_line" ] &&
  [ "$compilation_line" -lt "$startup_mode_line" ] &&
  [ "$startup_mode_line" -lt "$iterations_line" ] || {
  echo "FAIL: measureRepeated must use the Java overload order metrics, compilationMode, null startupMode, iterations, setupBlock, measureBlock." >&2
  exit 1
}

if grep -Fq 'StartupTimingMetric' "$SOURCE"; then
  echo "FAIL: Home scroll frame benchmark must not mix startup timing into its frame measurement." >&2
  exit 1
fi

grep -Fq 'androidx-benchmark-macro = "1.6.0-alpha03"' "$ROOT_DIR/gradle/libs.versions.toml" || {
  echo "FAIL: Home scroll benchmark API version must match the pinned Macrobenchmark dependency." >&2
  exit 1
}

# The standalone com.android.test module must match the isolated benchmarkRelease app variant.
grep -Fq ':baselineProfile:assembleFullBenchmarkRelease ' "$WORKFLOW" || {
  echo "FAIL: PR CI must assemble the fullDebug standalone Macrobenchmark instrumentation APK." >&2
  exit 1
}
# Profile generation uses non-minified release app/test APK pairs; compile every
# flavor in PR CI so source/configuration drift cannot hide until device collection.
for task in \
  ':androidApp:assembleFullNonMinifiedRelease' \
  ':baselineProfile:assembleFullNonMinifiedRelease' \
  ':androidApp:assemblePlaystoreNonMinifiedRelease' \
  ':baselineProfile:assemblePlaystoreNonMinifiedRelease'; do
  grep -Fq "$task" "$WORKFLOW" || {
    echo "FAIL: PR CI must compile the profile-capture task '$task'." >&2
    exit 1
  }
done

grep -Fq ':baselineProfile:assemblePlaystoreBenchmarkRelease ' "$WORKFLOW" || {
  echo "FAIL: PR CI must also assemble the Play Store Macrobenchmark instrumentation APK." >&2
  exit 1
}

for expected in \
  'Verify both Macrobenchmark instrumentation APK variants' \
  'baselineProfile/build/outputs/apk/full/benchmarkRelease/baselineProfile-full-benchmarkRelease.apk' \
  'baselineProfile/build/outputs/apk/playstore/benchmarkRelease/baselineProfile-playstore-benchmarkRelease.apk' \
  'find baselineProfile/build/outputs/apk -type f -name \'*.apk\' -path \'*/benchmarkRelease/*.apk\'' \\
  'path: |' \\
  'baselineProfile/build/outputs/apk/full/benchmarkRelease/baselineProfile-full-benchmarkRelease.apk' \\
  'baselineProfile/build/outputs/apk/playstore/benchmarkRelease/baselineProfile-playstore-benchmarkRelease.apk' \\
  'expected exactly two distribution-specific instrumentation APKs' \\
  'Upload Macrobenchmark instrumentation APKs' \
  'name: macrobenchmark-instrumentation-apks' \
  "actual_count=\"\$(find baselineProfile/build/outputs/apk -type f -name '*.apk' -path '*/benchmarkRelease/*.apk' | wc -l)\"" \\
  "*/benchmarkRelease/*.apk" \\
  'if-no-files-found: error' \
  'retention-days: 7'; do
  grep -Fq "$expected" "$WORKFLOW" || {
    echo "FAIL: PR CI must retain compiled Macrobenchmark instrumentation APKs ('$expected')." >&2
    exit 1
  }
done

if grep -Fq ':baselineProfile:assembleFullDebugAndroidTest' "$WORKFLOW"; then
  echo "FAIL: standalone baselineProfile module does not expose assembleFullDebugAndroidTest." >&2
  exit 1
fi

printf 'PASS: Home scroll benchmark isolates a repeatable Baseline-Profile-enabled FrameTimingMetric journey and PR CI invokes the standalone instrumentation assemble task.\n'
