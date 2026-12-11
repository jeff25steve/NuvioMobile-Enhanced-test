#!/usr/bin/env bash
set -Eeuo pipefail
ROOT_DIR="${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"
COLLECTOR="$ROOT_DIR/scripts/collect-android-macrobenchmark-results.sh"
[[ -s "$COLLECTOR" ]] || { echo "Missing result collector." >&2; exit 1; }
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
SOURCE="$TMP/source"
DEST="$TMP/destination"
FULL="$SOURCE/fullBenchmarkReleaseAndroidTest/connected/device"
PLAYSTORE="$SOURCE/playstoreBenchmarkReleaseAndroidTest/connected/device"
mkdir -p "$FULL" "$PLAYSTORE"
printf '{"stale":true}\n' > "$FULL/stale-benchmarkData.json"
MARKER="$TMP/started"
touch "$MARKER"
sleep 1
printf '{"fresh":"full"}\n' > "$FULL/full-benchmarkData.json"
printf "full-trace\n" > "$FULL/iter001.perfetto-trace"
printf "full-trace-two\n" > "$FULL/iter002.perfetto-trace"

bash "$COLLECTOR" "$SOURCE" "$DEST/full" "$MARKER" full
[[ -s "$DEST/full/fullBenchmarkReleaseAndroidTest/connected/device/full-benchmarkData.json" ]]
[[ -s "$DEST/full/fullBenchmarkReleaseAndroidTest/connected/device/iter001.perfetto-trace" ]]
[[ ! -e "$DEST/full/fullBenchmarkReleaseAndroidTest/connected/device/stale-benchmarkData.json" ]]
[[ "$(wc -l < "$DEST/full/copied-results.txt" | tr -d " ")" -eq 3 ]]

# Full-flavor output must not satisfy a Play Store collection.
if bash "$COLLECTOR" "$SOURCE" "$DEST/playstore-missing" "$MARKER" playstore >/dev/null 2>&1; then
  echo "FAIL: Full-flavor results were accepted as Play Store results." >&2
  exit 1
fi

# Once the correct variant output exists, Play Store collection succeeds and
# contains only Play Store paths.
printf '{"fresh":"playstore"}\n' > "$PLAYSTORE/playstore-benchmarkData.json"
printf "playstore-trace\n" > "$PLAYSTORE/iter001.perfetto-trace"
bash "$COLLECTOR" "$SOURCE" "$DEST/playstore" "$MARKER" playstore
[[ -s "$DEST/playstore/playstoreBenchmarkReleaseAndroidTest/connected/device/playstore-benchmarkData.json" ]]
[[ ! -e "$DEST/playstore/fullBenchmarkReleaseAndroidTest/connected/device/full-benchmarkData.json" ]]
! grep -q '^fullBenchmarkReleaseAndroidTest/' "$DEST/playstore/copied-results.txt"

echo "PASS: fresh results are isolated by exact AndroidX variant; stale files are excluded and missing flavor output fails closed."
