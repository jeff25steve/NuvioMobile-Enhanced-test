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
write_valid_report() {
  python3 - "$1" <<PY
import json, sys
names = ["startupNoCompilation", "startupPartialWithoutBaselineProfile", "startupWithBaselineProfile"]
metric_names = ["timeToInitialDisplayMs", "timeToFullDisplayMs", "artJitCount", "artJitSumMs", "artVerifyClassCount", "artVerifyClassSumMs"]
metrics = {name: {"minimum": 1.0, "median": 2.0, "maximum": 3.0, "coefficientOfVariation": 0.5, "runs": [1.0, 2.0, 3.0]} for name in metric_names}
data = {
    "context": {
        "build": {
            "brand": "Fixture", "device": "fixture_device",
            "model": "Fixture device", "fingerprint": "fixture/fingerprint",
            "id": "fixture-build", "type": "user",
            "version": {"codename": "REL", "sdk": 35},
        },
        "cpuCoreCount": 8, "cpuLocked": False, "cpuMaxFreqHz": 2803200000,
        "memTotalBytes": 3753299968, "sustainedPerformanceModeEnabled": False,
        "compilationMode": "CompilationMode.None",
        "payload": {"variant": "full"},
    },
    "benchmarks": [
        {
            "name": name, "params": {}, "className": "com.nuvio.StartupBenchmark",
            "totalRunTimeNs": 1000000, "warmupIterations": 0,
            "repeatIterations": 3, "thermalThrottleSleepSeconds": 0,
            "metrics": metrics,
            "sampledMetrics": {
                "frameDurationCpuMs": {
                    "P50": 5.0, "P90": 9.0, "P95": 9.5, "P99": 10.0,
                    "runs": [[4.0, 5.0, 6.0], [8.0, 9.0, 10.0], [9.0, 9.5, 10.0]],
                }
            },
            "profilerOutputs": [
                {"type": "PerfettoTrace", "label": f"{name} iteration {iteration}",
                 "filename": f"{name}_iter{iteration:03d}.perfetto-trace"}
                for iteration in range(1, 4)
            ],
        }
        for name in names
    ],
}
with open(sys.argv[1], "w", encoding="utf-8") as output: json.dump(data, output)
PY
}
printf '{"stale":true}\n' > "$FULL/stale-benchmarkData.json"
MARKER="$TMP/started"
touch "$MARKER"
sleep 1
write_valid_report "$FULL/full-benchmarkData.json"
for benchmark_name in startupNoCompilation startupPartialWithoutBaselineProfile startupWithBaselineProfile; do
  for iteration in 1 2 3; do
    printf "full-%s-trace-%s\n" "$benchmark_name" "$iteration" > "$FULL/${benchmark_name}_iter$(printf '%03d' "$iteration").perfetto-trace"
  done
done

bash "$COLLECTOR" "$SOURCE" "$DEST/full" "$MARKER" full
[[ -s "$DEST/full/fullBenchmarkReleaseAndroidTest/connected/device/full-benchmarkData.json" ]]
[[ -s "$DEST/full/fullBenchmarkReleaseAndroidTest/connected/device/startupNoCompilation_iter001.perfetto-trace" ]]
[[ ! -e "$DEST/full/fullBenchmarkReleaseAndroidTest/connected/device/stale-benchmarkData.json" ]]
[[ "$(wc -l < "$DEST/full/copied-results.txt" | tr -d " ")" -eq 10 ]]
python3 - "$DEST/full" <<'PY'
import hashlib
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
for line in (root / "copied-results.txt").read_text(encoding="utf-8").splitlines():
    relative, size_text, digest_text = line.split(chr(9))
    copied = root / relative
    expected_size = int(size_text.removesuffix(" bytes"))
    expected_digest = digest_text.removeprefix("sha256:")
    payload = copied.read_bytes()
    assert len(payload) == expected_size, f"size mismatch: {relative}"
    assert hashlib.sha256(payload).hexdigest() == expected_digest, f"SHA-256 mismatch: {relative}"
PY


# A parseable but incomplete report must also be rejected (not just invalid JSON).
INCOMPLETE_REPORT="$TMP/incomplete-benchmarkData.json"
cp "$FULL/full-benchmarkData.json" "$INCOMPLETE_REPORT"
python3 - "$INCOMPLETE_REPORT" <<PY
import json, sys
path = sys.argv[1]
data = json.load(open(path, encoding="utf-8"))
data["benchmarks"].pop()
with open(path, "w", encoding="utf-8") as output: json.dump(data, output)
PY
if python3 "$ROOT_DIR/scripts/validate-android-macrobenchmark-json.py" "$INCOMPLETE_REPORT" >/dev/null 2>&1; then
  echo "FAIL: a report missing one startup case was accepted." >&2
  exit 1
fi

ITERATION_REPORT="$TMP/iteration-mismatch-benchmarkData.json"
cp "$FULL/full-benchmarkData.json" "$ITERATION_REPORT"
python3 - "$ITERATION_REPORT" <<PY
import json, sys
path = sys.argv[1]
data = json.load(open(path, encoding="utf-8"))
data["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]["runs"].pop()
with open(path, "w", encoding="utf-8") as output: json.dump(data, output)
PY
if python3 "$ROOT_DIR/scripts/validate-android-macrobenchmark-json.py" "$ITERATION_REPORT" >/dev/null 2>&1; then
  echo "FAIL: a metric with fewer runs than repeatIterations was accepted." >&2
  exit 1
fi

SUMMARY_MISMATCH_REPORT="$TMP/summary-mismatch-benchmarkData.json"
cp "$FULL/full-benchmarkData.json" "$SUMMARY_MISMATCH_REPORT"
python3 - "$SUMMARY_MISMATCH_REPORT" <<PY
import json, sys
path = sys.argv[1]
data = json.load(open(path, encoding="utf-8"))
metric = data["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]
metric["minimum"] = metric["minimum"] + 0.5
with open(path, "w", encoding="utf-8") as output: json.dump(data, output)
PY
if python3 "$ROOT_DIR/scripts/validate-android-macrobenchmark-json.py" "$SUMMARY_MISMATCH_REPORT" >/dev/null 2>&1; then
  echo "FAIL: a report with a minimum that disagrees with its raw runs was accepted." >&2
  exit 1
fi

for summary_field in median maximum; do
  SUMMARY_FIELD_REPORT="$TMP/$summary_field-mismatch-benchmarkData.json"
  cp "$FULL/full-benchmarkData.json" "$SUMMARY_FIELD_REPORT"
  python3 - "$SUMMARY_FIELD_REPORT" "$summary_field" <<'PY'
import json, sys
path, field = sys.argv[1:]
data = json.load(open(path, encoding="utf-8"))
metric = data["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]
metric[field] += 0.5
with open(path, "w", encoding="utf-8") as output:
    json.dump(data, output)
PY
  if python3 "$ROOT_DIR/scripts/validate-android-macrobenchmark-json.py" "$SUMMARY_FIELD_REPORT" >/dev/null 2>&1; then
    echo "FAIL: a report with a $summary_field that disagrees with its raw runs was accepted." >&2
    exit 1
  fi
done

CV_REPORT="$TMP/coefficient-of-variation-mismatch-benchmarkData.json"
cp "$FULL/full-benchmarkData.json" "$CV_REPORT"
python3 - "$CV_REPORT" <<'PY'
import json, sys
path = sys.argv[1]
data = json.load(open(path, encoding="utf-8"))
metric = data["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]
metric["coefficientOfVariation"] += 0.1
with open(path, "w", encoding="utf-8") as output:
    json.dump(data, output)
PY
if python3 "$ROOT_DIR/scripts/validate-android-macrobenchmark-json.py" "$CV_REPORT" >/dev/null 2>&1; then
  echo "FAIL: a report with a coefficient of variation that disagrees with its raw runs was accepted." >&2
  exit 1
fi

# Full-flavor output must not satisfy a Play Store collection.
if bash "$COLLECTOR" "$SOURCE" "$DEST/playstore-missing" "$MARKER" playstore >/dev/null 2>&1; then
  echo "FAIL: Full-flavor results were accepted as Play Store results." >&2
  exit 1
fi

# Once the correct variant output exists, Play Store collection succeeds and
# contains only Play Store paths.
write_valid_report "$PLAYSTORE/playstore-benchmarkData.json"
for benchmark_name in startupNoCompilation startupPartialWithoutBaselineProfile startupWithBaselineProfile; do
  for iteration in 1 2 3; do
    printf "playstore-%s-trace-%s\n" "$benchmark_name" "$iteration" > "$PLAYSTORE/${benchmark_name}_iter$(printf '%03d' "$iteration").perfetto-trace"
  done
done
bash "$COLLECTOR" "$SOURCE" "$DEST/playstore" "$MARKER" playstore
[[ -s "$DEST/playstore/playstoreBenchmarkReleaseAndroidTest/connected/device/playstore-benchmarkData.json" ]]
[[ ! -e "$DEST/playstore/fullBenchmarkReleaseAndroidTest/connected/device/full-benchmarkData.json" ]]
! grep -q '^fullBenchmarkReleaseAndroidTest/' "$DEST/playstore/copied-results.txt"

# A valid-looking JSON report must be rejected when even one referenced
# per-iteration trace is absent from the fresh device output.
MISSING_TRACE_SOURCE="$TMP/missing-trace-source"
MISSING_TRACE_DEST="$TMP/missing-trace-destination"
mkdir -p "$MISSING_TRACE_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device"
MISSING_TRACE_MARKER="$TMP/missing-trace-started"
touch "$MISSING_TRACE_MARKER"
sleep 1
cp "$FULL/full-benchmarkData.json" "$MISSING_TRACE_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device/full-benchmarkData.json"
cp "$FULL"/*_iter*.perfetto-trace "$MISSING_TRACE_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device/"
rm "$MISSING_TRACE_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device/startupPartialWithoutBaselineProfile_iter002.perfetto-trace"
if bash "$COLLECTOR" "$MISSING_TRACE_SOURCE" "$MISSING_TRACE_DEST" "$MISSING_TRACE_MARKER" full >/dev/null 2>&1; then
  echo "FAIL: a report referencing a missing per-iteration trace was accepted." >&2
  exit 1
fi
[[ ! -e "$MISSING_TRACE_DEST" ]] || { echo "FAIL: missing-trace rejection published a partial result set." >&2; exit 1; }



# A non-empty but malformed report must never be accepted as benchmark evidence.
BAD_SOURCE="$TMP/malformed-source"
BAD_DEST="$TMP/malformed-destination"
mkdir -p "$BAD_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device"
printf '{not-json}\n' > "$BAD_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device/broken-benchmarkData.json"
printf "trace\n" > "$BAD_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device/iter001.perfetto-trace"
BAD_MARKER="$TMP/malformed-started"
touch "$BAD_MARKER"
sleep 1
if bash "$COLLECTOR" "$BAD_SOURCE" "$BAD_DEST" "$BAD_MARKER" full >/dev/null 2>&1; then
  echo "FAIL: malformed benchmarkData.json was accepted." >&2
  exit 1
fi
[[ ! -e "$BAD_DEST" ]] || { echo "FAIL: rejected collection left a published destination." >&2; exit 1; }
if compgen -G "$BAD_DEST.staging.*" >/dev/null; then
  echo "FAIL: rejected collection left a staging directory." >&2; exit 1
fi
if bash "$COLLECTOR" "$SOURCE" "$DEST/full" "$MARKER" full >/dev/null 2>&1; then
  echo "FAIL: collector overwrote an existing result set." >&2; exit 1
fi
echo "PASS: variant isolation, stale-file exclusion, malformed-report rejection, atomic publication and overwrite protection are enforced."

# JSON parsers commonly keep the last occurrence of a duplicate object key.
# Such a report is ambiguous even when its final decoded value looks valid.
DUPLICATE_KEY_REPORT="$TMP/duplicate-json-key-benchmarkData.json"
cp "$FULL/full-benchmarkData.json" "$DUPLICATE_KEY_REPORT"
python3 - "$DUPLICATE_KEY_REPORT" <<'PY'
import pathlib, sys
path = pathlib.Path(sys.argv[1])
payload = path.read_text(encoding="utf-8")
needle = '"model": "Fixture device"'
assert payload.count(needle) == 1, "fixture model key must occur exactly once"
path.write_text(payload.replace(needle, needle + ', "model": "Conflicting device"', 1), encoding="utf-8")
PY
if python3 "$ROOT_DIR/scripts/validate-android-macrobenchmark-json.py" "$DUPLICATE_KEY_REPORT" >/dev/null 2>&1; then
  echo "FAIL: a report with duplicate JSON object keys was accepted." >&2
  exit 1
fi

# Reject JSON numeric edge cases that Python's permissive decoder can otherwise
# accept (NaN/Infinity) and booleans, which are subclasses of int in Python.
for edge_case in nonfinite boolean_metric repeat_boolean duplicate_benchmark nonstandard_metadata; do
  EDGE_REPORT="$TMP/$edge_case-benchmarkData.json"
  cp "$FULL/full-benchmarkData.json" "$EDGE_REPORT"
  python3 - "$EDGE_REPORT" "$edge_case" <<'PY'
import json, math, sys
path, case = sys.argv[1:]
with open(path, encoding="utf-8") as source:
    data = json.load(source)
first = data["benchmarks"][0]
metric = first["metrics"]["timeToInitialDisplayMs"]
if case == "nonfinite":
    metric["runs"][1] = math.nan
elif case == "boolean_metric":
    metric["runs"][1] = True
elif case == "repeat_boolean":
    first["repeatIterations"] = True
elif case == "duplicate_benchmark":
    data["benchmarks"].append(dict(first))
elif case == "nonstandard_metadata":
    data["context"]["build"]["temperatureTelemetry"] = math.nan
with open(path, "w", encoding="utf-8") as output:
    json.dump(data, output)
PY
  if python3 "$ROOT_DIR/scripts/validate-android-macrobenchmark-json.py" "$EDGE_REPORT" >/dev/null 2>&1; then
    echo "FAIL: validator accepted $edge_case benchmark evidence." >&2
    exit 1
  fi
done


# Strict comparison collection keeps inconclusive raw reports/traces intact.
# The ordinary generic collector remains available to other report scenarios.
STRICT_SOURCE="$TMP/strict-source"
STRICT_VARIANT="$STRICT_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device"
STRICT_DEST="$TMP/strict-results"
STRICT_MARKER="$TMP/strict-started"
mkdir -p "$STRICT_VARIANT"
touch "$STRICT_MARKER"
sleep 1
write_valid_report "$STRICT_VARIANT/comparison-benchmarkData.json"
python3 - "$STRICT_VARIANT" <<'PY'
import json, math, pathlib, sys
root = pathlib.Path(sys.argv[1])
path = root / "comparison-benchmarkData.json"
report = json.loads(path.read_text(encoding="utf-8"))
def metric(values):
    mean = sum(values) / len(values)
    cv = math.sqrt(sum((value - mean) ** 2 for value in values) / (len(values) - 1)) / mean
    ordered = sorted(values)
    return dict(minimum=ordered[0], median=(ordered[4] + ordered[5]) / 2,
                maximum=ordered[-1], coefficientOfVariation=cv, runs=values)
for index, case in enumerate(report["benchmarks"]):
    case.update(className="com.nuvio.android.baselineprofile.StartupBenchmark",
                repeatIterations=10, warmupIterations=3 if index == 1 else 0)
    case.pop("sampledMetrics", None)
    case["metrics"] = {name: metric(list(range(10, 20))) for name in case["metrics"]}
    case["profilerOutputs"] = []
    for iteration in range(10):
        filename = f'{case["name"]}_{iteration}.perfetto-trace'
        (root / filename).write_text("fixture trace", encoding="utf-8")
        case["profilerOutputs"].append(dict(type="PerfettoTrace",
                                           label=f"Trace Iteration {iteration}", filename=filename))
report["benchmarks"][0]["metrics"]["timeToFullDisplayMs"] = metric([9, *range(11, 20)])
path.write_text(json.dumps(report), encoding="utf-8")
PY
bash "$COLLECTOR" "$STRICT_SOURCE" "$STRICT_DEST" "$STRICT_MARKER" full --startup-comparison
grep -Fq 'Comparison integrity: INCONCLUSIVE' "$STRICT_DEST/startup-comparison-integrity.txt"
cmp "$STRICT_VARIANT/comparison-benchmarkData.json" "$STRICT_DEST/fullBenchmarkReleaseAndroidTest/connected/device/comparison-benchmarkData.json"
[[ "$(wc -l < "$STRICT_DEST/copied-results.txt" | tr -d " ")" -eq 31 ]]
[[ "$(find "$STRICT_DEST" -name '*.perfetto-trace' | wc -l | tr -d " ")" -eq 30 ]]
printf 'PASS: strict comparison preserves inconclusive raw JSON and all thirty traces with explicit evidence status.\n'
