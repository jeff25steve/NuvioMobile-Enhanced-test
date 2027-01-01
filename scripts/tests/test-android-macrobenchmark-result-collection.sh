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
MARKER="$TMP/started"
touch -t 200001010000 "$MARKER"
printf '{"stale":true}\n' > "$FULL/stale-benchmarkData.json"
touch -r "$MARKER" "$FULL/stale-benchmarkData.json"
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


# Test actual collector helpers under deterministic inventory-to-copy races.
# The same tests distinguish the old streaming candidate from the hardened path.
python3 - "$COLLECTOR" "$SOURCE" "$DEST" "$MARKER" <<'PY_COLLECTOR_RACES'
import io
import os
from pathlib import Path
import signal
import stat
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

collector, source, destination, marker = map(Path, sys.argv[1:])
validator = collector.parent / "validate-android-macrobenchmark-json.py"
# Extract the exact embedded Python, without running its CLI entry point.
script = collector.read_text(encoding="utf-8").split("<<'PY'\n", 1)[1].rsplit("\nPY", 1)[0]
if '\nif __name__ == "__main__":' in script:
    script = script.split('\nif __name__ == "__main__":', 1)[0]
else:
    script = script.split("\ntry:\n    collect(*sys.argv[1:])", 1)[0]
ns = {"__name__": "collector_test"}
exec(compile(script, str(collector), "exec"), ns)


class CollectionRaces(unittest.TestCase):
    def fixture(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name) / "source"
        path = root / "device" / "test.perfetto-trace"
        path.parent.mkdir(parents=True)
        path.write_bytes(b"fixture")
        staging = Path(temporary.name) / "staging"
        staging.mkdir()
        return root, path, path.lstat(), staging

    def test_ancestor_symlink_substitution_cannot_admit_the_old_inode(self):
        root, path, expected, staging = self.fixture()
        moved = root.parent / "outside"
        path.parent.rename(moved)
        path.parent.symlink_to(moved, target_is_directory=True)
        with self.assertRaises((OSError, ValueError)):
            ns["copy_result"](path, expected, root, staging, io.StringIO())

    def test_fifo_substitution_rejects_without_waiting(self):
        # A separate process makes the old blocking behavior a bounded RED.
        root, path, expected, staging = self.fixture()
        code = script + """
from pathlib import Path
import io
import os
import sys
root, path, staging = map(Path, sys.argv[1:])
expected = path.lstat()
path.unlink()
os.mkfifo(path)
try:
    copy_result(path, expected, root, staging, io.StringIO())
except (OSError, ValueError):
    raise SystemExit(0)
raise SystemExit(1)
"""
        result = subprocess.run([sys.executable, "-c", code, str(root), str(path), str(staging)],
                                timeout=3, capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)

    def test_growing_result_reads_at_most_inventory_plus_one_byte(self):
        root, path, expected, staging = self.fixture()
        consumed = []
        grew = False
        real_read, real_open = os.read, Path.open

        def observe(data):
            nonlocal grew
            consumed.append(len(data))
            if not grew:
                grew = True
                with real_open(path, "ab") as writer:
                    writer.write(b"x" * (2 * 1024 * 1024))
            return data

        def instrumented_read(fd, size):
            return observe(real_read(fd, size))

        class ReadObserver:
            def __init__(self, stream):
                self.stream = stream
            def __enter__(self):
                self.stream.__enter__()
                return self
            def __exit__(self, *args):
                return self.stream.__exit__(*args)
            def fileno(self):
                return self.stream.fileno()
            def read(self, size):
                return observe(self.stream.read(size))

        def instrumented_open(p, *args, **kwargs):
            result = real_open(p, *args, **kwargs)
            if p == path and args and args[0] == "rb":
                return ReadObserver(result)
            return result

        with patch.object(os, "read", instrumented_read), patch.object(Path, "open", instrumented_open):
            with self.assertRaises((OSError, ValueError)):
                ns["copy_result"](path, expected, root, staging, io.StringIO())
        self.assertTrue(grew)
        self.assertLessEqual(sum(consumed), expected.st_size + 1)

    def test_publish_never_replaces_empty_concurrent_destination(self):
        root, path, expected, staging = self.fixture()
        (staging / "valid").write_bytes(b"data")
        dest = root.parent / "already-created"
        dest.mkdir()
        existing = dest.stat()
        publish = ns.get("publish_no_replace", lambda old, new: old.rename(new))
        with self.assertRaises((OSError, ValueError)):
            publish(staging, dest)
        self.assertTrue(os.path.samestat(existing, dest.stat()))
        self.assertEqual([], list(dest.iterdir()))
        self.assertTrue(staging.is_dir())

    def test_private_modes_do_not_expose_raw_traces_or_manifest(self):
        published = destination / "full"
        self.assertEqual(0, stat.S_IMODE(published.stat().st_mode) & 0o077)
        for file in published.rglob("*"):
            if file.is_file():
                self.assertEqual(0, stat.S_IMODE(file.stat().st_mode) & 0o077, str(file))

    def test_nonsticky_writable_ancestor_cannot_publish_into_private_child(self):
        with tempfile.TemporaryDirectory() as temporary:
            shared = Path(temporary) / "shared"
            shared.mkdir()
            shared.chmod(0o777)
            private = shared / "private"
            private.mkdir(mode=0o700)
            dest = private / "results"
            with self.assertRaises((OSError, ValueError)):
                ns["collect"](validator, source, dest, marker, "full")
            self.assertFalse(dest.exists())
            self.assertEqual([], list(private.glob("results.staging.*")))
            # Reject before creating a missing child under the unsafe ancestor.
            absent = shared / "not-created"
            with self.assertRaises((OSError, ValueError)):
                ns["collect"](validator, source, absent / "results", marker, "full")
            self.assertFalse(absent.exists())

    def test_trusted_sticky_ancestor_allows_new_private_output_chain(self):
        with tempfile.TemporaryDirectory() as temporary:
            sticky = Path(temporary) / "sticky"
            sticky.mkdir()
            sticky.chmod(0o1777)
            dest = sticky / "owned" / "nested" / "results"
            ns["collect"](validator, source, dest, marker, "full")
            self.assertTrue((dest / "copied-results.txt").is_file())
            for directory in (dest.parent, dest.parent.parent, dest):
                self.assertEqual(os.geteuid(), directory.stat().st_uid)
                self.assertEqual(0, stat.S_IMODE(directory.stat().st_mode) & 0o077)

    def test_nonsticky_writable_source_ancestor_cannot_admit_capture(self):
        with tempfile.TemporaryDirectory() as temporary:
            temporary = Path(temporary)
            shared = temporary / "shared"
            shared.mkdir()
            shared.chmod(0o777)
            private = shared / "private"
            private.mkdir(mode=0o700)
            # Exact same valid synthetic report and traces; only provenance
            # directory ownership chain differs.
            copied_source = private / "source"
            import shutil
            shutil.copytree(source, copied_source)
            dest = temporary / "results"
            with self.assertRaises((OSError, ValueError)):
                ns["collect"](validator, copied_source, dest, marker, "full")
            self.assertFalse(dest.exists())

    def test_cancellation_signals_unwind_current_partial_staging(self):
        for sig in (signal.SIGTERM, signal.SIGHUP):
            with self.subTest(signal=sig):
                output = destination / f"interrupted-{int(sig)}"
                # Send a real termination signal at a deterministic first
                # source read, after the actual collect() staging is created.
                child = script + """
import os
from pathlib import Path
import signal
import sys
validator, source, output, marker = sys.argv[1:5]
sig = int(sys.argv[5])
if "install_signal_handlers" in globals():
    install_signal_handlers()
actual_read, actual_open = os.read, Path.open

def interrupt_read(fd, size):
    os.kill(os.getpid(), sig)
    return actual_read(fd, size)

class InterruptStream:
    def __init__(self, stream):
        self.stream = stream
    def __enter__(self):
        self.stream.__enter__()
        return self
    def __exit__(self, *args):
        return self.stream.__exit__(*args)
    def fileno(self):
        return self.stream.fileno()
    def read(self, size):
        os.kill(os.getpid(), sig)
        return self.stream.read(size)

def interrupt_open(path, *args, **kwargs):
    stream = actual_open(path, *args, **kwargs)
    return InterruptStream(stream) if args and args[0] == "rb" else stream

os.read = interrupt_read
Path.open = interrupt_open
collect(validator, source, output, marker, "full")
"""
                result = subprocess.run([sys.executable, "-c", child, str(validator), str(source),
                                         str(output), str(marker), str(int(sig))],
                                        timeout=5, capture_output=True, text=True)
                self.assertIn(result.returncode, (128 + int(sig), -int(sig)), result.stderr)
                self.assertFalse(output.exists())
                self.assertEqual([], list(output.parent.glob(output.name + ".staging.*")))


unittest.main(argv=[sys.argv[0]])
PY_COLLECTOR_RACES


# Neither a new path nor a link to a sibling device proves a distinct capture.
reject_collection() {
  local where="$DEST/$1"
  if bash "$COLLECTOR" "$SOURCE" "$where" "$MARKER" full >"$TMP/collector.log" 2>&1; then
    echo "FAIL: collector accepted $1." >&2
    exit 1
  fi
  [[ ! -e "$where" ]] && ! compgen -G "$where.staging.*" >/dev/null || {
    echo "FAIL: $1 left partial results." >&2
    exit 1
  }
}
first="$FULL/startupNoCompilation_iter001.perfetto-trace"
second="$FULL/startupNoCompilation_iter002.perfetto-trace"
mv "$first" "$TMP/original"
ln "$second" "$first"
reject_collection hardlinked-iterations
rm "$first"
cp "$second" "$first"
reject_collection duplicate-iteration-bytes
rm "$first"
mkdir "$FULL/../other-device"
mv "$TMP/original" "$FULL/../other-device/other.perfetto-trace"
ln -s ../other-device/other.perfetto-trace "$first"
reject_collection linked-other-device
rm "$first"
mv "$FULL/../other-device/other.perfetto-trace" "$first"
cp "$first" "$FULL/../other-device/other.perfetto-trace"
reject_collection mixed-devices
rm "$FULL/../other-device/other.perfetto-trace"
printf "not from AndroidX" > "$FULL/unrelated.trace"
reject_collection undeclared-trace
rm "$FULL/unrelated.trace"
touch -r "$MARKER" "$first"
reject_collection stale-iteration
touch -r "$second" "$first"
cp "$FULL/full-benchmarkData.json" "$FULL/second-benchmarkData.json"
reject_collection ambiguous-report
rm "$FULL/second-benchmarkData.json"
ln -s "$TMP/nonexistent" "$DEST/dangling"
reject_collection dangling
[[ -L "$DEST/dangling" ]]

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
touch -r "$MARKER" "$MISSING_TRACE_MARKER"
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
BAD_MARKER="$TMP/malformed-started"
touch -r "$MARKER" "$BAD_MARKER"
printf '{not-json}\n' > "$BAD_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device/broken-benchmarkData.json"
printf "trace\n" > "$BAD_SOURCE/fullBenchmarkReleaseAndroidTest/connected/device/iter001.perfetto-trace"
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
