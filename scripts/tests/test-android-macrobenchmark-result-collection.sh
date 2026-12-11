#!/usr/bin/env bash
set -Eeuo pipefail
ROOT_DIR="${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"
COLLECTOR="$ROOT_DIR/scripts/collect-android-macrobenchmark-results.sh"
[[ -s "$COLLECTOR" ]] || { echo "Missing result collector." >&2; exit 1; }
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
SOURCE="$TMP/source"
DEST="$TMP/destination"
mkdir -p "$SOURCE/fullBenchmarkReleaseAndroidTest/connected/device"
DEVICE_DIR="$SOURCE/fullBenchmarkReleaseAndroidTest/connected/device"
printf '{"stale":true}\n' > "$DEVICE_DIR/stale-benchmarkData.json"
MARKER="$TMP/started"
touch "$MARKER"
sleep 1
printf '{"fresh":true}\n' > "$DEVICE_DIR/full-benchmarkData.json"
printf "trace-one\n" > "$DEVICE_DIR/iter001.perfetto-trace"
printf "trace-two\n" > "$DEVICE_DIR/iter002.perfetto-trace"
bash "$COLLECTOR" "$SOURCE" "$DEST" "$MARKER" full
[[ -s "$DEST/fullBenchmarkReleaseAndroidTest/connected/device/full-benchmarkData.json" ]]
[[ -s "$DEST/fullBenchmarkReleaseAndroidTest/connected/device/iter001.perfetto-trace" ]]
[[ ! -e "$DEST/fullBenchmarkReleaseAndroidTest/connected/device/stale-benchmarkData.json" ]]
[[ "$(wc -l < "$DEST/copied-results.txt" | tr -d " ")" -eq 3 ]]
if bash "$COLLECTOR" "$SOURCE" "$TMP/empty" "$MARKER" playstore >/dev/null 2>&1; then echo "FAIL: incomplete Play Store results were accepted." >&2; exit 1; fi
echo "PASS: fresh JSON and traces are preserved per flavor; stale outputs are excluded and incomplete runs fail closed."