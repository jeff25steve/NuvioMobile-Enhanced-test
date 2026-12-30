#!/usr/bin/env python3
"""Regression tests for domain-invalid negative startup benchmark evidence."""
import copy
import json
import math
import os
import re
import subprocess
import runpy
import tempfile
from pathlib import Path

validate = runpy.run_path("scripts/validate-android-macrobenchmark-json.py")["validate"]
names = (
    "startupNoCompilation",
    "startupPartialWithoutBaselineProfile",
    "startupWithBaselineProfile",
)
metrics = (
    "timeToInitialDisplayMs", "timeToFullDisplayMs", "artJitCount",
    "artJitSumMs", "artVerifyClassCount", "artVerifyClassSumMs",
)
metric = {"minimum": 1.0, "median": 2.0, "maximum": 3.0,
          "runs": [1.0, 2.0, 3.0], "coefficientOfVariation": 0.5}
valid = {
    "context": {"cpuCoreCount": 8, "cpuLocked": False, "cpuMaxFreqHz": 2803200000,
                 "memTotalBytes": 3753299968, "sustainedPerformanceModeEnabled": False,
                 "build": {"brand": "Fixture", "device": "fixture_device", "model": "Fixture",
                           "fingerprint": "fixture/fingerprint", "version": {"sdk": 35}}},
    "benchmarks": [
        {"name": name, "className": "com.example.StartupBenchmark",
         "totalRunTimeNs": 1000, "repeatIterations": 3,
         "metrics": {key: copy.deepcopy(metric) for key in metrics}}
        for name in names
    ],
}

def rejected(label, payload):
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "benchmarkData.json"
        path.write_text(json.dumps(payload), encoding="utf-8")
        try:
            validate(path)
        except ValueError:
            return
        raise AssertionError(f"validator accepted {label}")

with tempfile.TemporaryDirectory() as directory:
    path = Path(directory) / "valid.json"
    path.write_text(json.dumps(valid), encoding="utf-8")
    assert validate(path) == 3, "valid non-negative startup evidence must remain accepted"

negative_metric = copy.deepcopy(valid)
negative = negative_metric["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]
negative.update(minimum=-3.0, median=-2.0, maximum=-1.0, runs=[-3.0, -2.0, -1.0])
rejected("negative startup duration values with internally consistent summaries", negative_metric)

zero_startup_duration = copy.deepcopy(valid)
zero_metric = zero_startup_duration["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]
zero_metric.update(minimum=0.0, median=0.0, maximum=0.0, runs=[0.0, 0.0, 0.0])
rejected("zero startup duration values with internally consistent summaries", zero_startup_duration)

negative_count = copy.deepcopy(valid)
negative = negative_count["benchmarks"][1]["metrics"]["artJitCount"]
negative.update(minimum=-3.0, median=-2.0, maximum=-1.0, runs=[-3.0, -2.0, -1.0])
rejected("negative ART event counts with internally consistent summaries", negative_count)

invalid_sdk = copy.deepcopy(valid)
invalid_sdk["context"]["build"]["version"]["sdk"] = 0
rejected("zero Android API level", invalid_sdk)

print("PASS: valid startup evidence remains accepted; negative startup durations, negative ART counts and invalid API levels are rejected.")

missing_device = copy.deepcopy(valid)
del missing_device["context"]["build"]["device"]
rejected("missing Android device identifier", missing_device)

invalid_cpu_cores = copy.deepcopy(valid)
invalid_cpu_cores["context"]["cpuCoreCount"] = 0
rejected("zero CPU core count", invalid_cpu_cores)

invalid_cpu_lock = copy.deepcopy(valid)
invalid_cpu_lock["context"]["cpuLocked"] = "true"
rejected("non-boolean CPU lock metadata", invalid_cpu_lock)

optional_hardware_metadata = copy.deepcopy(valid)
for key in ("cpuCoreCount", "cpuLocked", "cpuMaxFreqHz", "memTotalBytes", "sustainedPerformanceModeEnabled"):
    optional_hardware_metadata["context"].pop(key)
with tempfile.TemporaryDirectory() as directory:
    path = Path(directory) / "older-androidx-output.json"
    path.write_text(json.dumps(optional_hardware_metadata), encoding="utf-8")
    assert validate(path) == 3, "older AndroidX output without optional hardware metadata must remain accepted"

print("PASS: device identity and present hardware metadata are validated without requiring optional fields from older AndroidX output.")

# The generic validator remains compatible with older fixtures, but actual Nuvio
# startup comparison evidence requires the exact test identity and iteration shape.
def metric_samples(samples):
    ordered = sorted(samples)
    mean = sum(samples) / len(samples)
    cv = math.sqrt(sum((value - mean) ** 2 for value in samples) / (len(samples) - 1)) / mean
    return dict(minimum=ordered[0], median=(ordered[4] + ordered[5]) / 2,
                maximum=ordered[-1], coefficientOfVariation=cv, runs=samples)

comparison = copy.deepcopy(valid)
for index, case in enumerate(comparison["benchmarks"]):
    case.update(className="com.nuvio.android.baselineprofile.StartupBenchmark",
                repeatIterations=10, warmupIterations=3 if index == 1 else 0,
                metrics={key: metric_samples(list(range(10, 20))) for key in metrics},
                profilerOutputs=[
                    dict(type="PerfettoTrace", label=f"Trace Iteration {iteration}",
                         filename=f'{case["name"]}-{iteration}.perfetto-trace')
                    for iteration in range(10)
                ])

def strict(payload):
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "comparison.json"
        path.write_text(json.dumps(payload), encoding="utf-8")
        return validate(path, startup_comparison=True)

def altered(update):
    result = copy.deepcopy(comparison)
    update(result)
    return result

def full_times(result, values):
    result["benchmarks"][0]["metrics"]["timeToFullDisplayMs"] = metric_samples(values)

inverse = altered(lambda data: full_times(data, [9, *range(11, 20)]))
near_precision = altered(lambda data: full_times(data, [9.9999995, *range(11, 20)]))
assert strict(comparison) == (3, [])  # equality is a valid same-frame measurement
assert strict(near_precision) == (3, [])
count, anomalies = strict(inverse)
assert count == 3 and len(anomalies) == 1
assert "startupNoCompilation iteration 0" in anomalies[0]
for invalid in (
    altered(lambda data: data["benchmarks"][0].update(className="Other")),
    altered(lambda data: data["context"]["build"]["version"].update(sdk=32)),
    altered(lambda data: data["benchmarks"].pop()),
    altered(lambda data: data["benchmarks"].append(dict(data["benchmarks"][0], name="extra"))),
    altered(lambda data: data["benchmarks"][0].update(repeatIterations=9)),
    altered(lambda data: data["benchmarks"][1].update(warmupIterations=0)),
    altered(lambda data: data["benchmarks"][0]["metrics"].pop("timeToFullDisplayMs")),
    altered(lambda data: data["benchmarks"][0]["metrics"]["timeToFullDisplayMs"]["runs"].__setitem__(0, None)),
    altered(lambda data: data["benchmarks"][0]["profilerOutputs"][0].update(label="Other trace")),
):
    try:
        strict(invalid)
    except ValueError:
        pass
    else:
        raise AssertionError("strict comparison accepted a wrong or incomplete scenario")

# Exercise the actual phone runner AWK summary, no synthetic copy of its logic.
phone_source = Path("scripts/nuvio-phone-benchmark.sh").read_text(encoding="utf-8")
phone_summary = phone_source.split("write_macrobenchmark_summary() {", 1)[1].split(
    "append_macrobenchmark_execution_order() {", 1)[0]
awk_program = phone_summary.split("  awk '", 1)[1].rsplit("' \"$result_file\"", 1)[0]

def summarize(payload):
    return subprocess.run(["awk", awk_program], input=json.dumps(payload),
                          capture_output=True, text=True, check=False)

clean_summary = summarize(comparison)
assert clean_summary.returncode == 0, clean_summary.stdout + clean_summary.stderr
assert "timing order consistent" in clean_summary.stdout
interval_pattern = r"Incremental Baseline Profile effect.*95% percentile interval \[(-?\d+\.\d+), (-?\d+\.\d+)\]"
intervals = re.findall(interval_pattern, clean_summary.stdout)
# Identical ordered variable samples have zero paired uncertainty but nonzero
# independent-arm sampling uncertainty: the JUnit arms are not paired.
assert len(intervals) == 2 and all(float(low) < 0 < float(high) for low, high in intervals)
assert summarize(comparison).stdout == clean_summary.stdout, "fixed seed must remain deterministic"
inverse_summary = summarize(inverse)
assert inverse_summary.returncode == 0, inverse_summary.stdout + inverse_summary.stderr
assert "INCONCLUSIVE" in inverse_summary.stdout
assert "Bootstrap comparison intervals omitted" in inverse_summary.stdout
assert "Iteration 0:" in inverse_summary.stdout  # raw samples and trace refs still present
assert not re.findall(interval_pattern, inverse_summary.stdout)
near_summary = summarize(near_precision)
assert near_summary.returncode == 0 and "timing order consistent" in near_summary.stdout
decoy = altered(lambda data: data["benchmarks"][0].update(
    className="Other", params={"className": "com.nuvio.android.baselineprofile.StartupBenchmark"}))
assert summarize(decoy).returncode != 0, "nested class-name decoy must not identify a scenario"
reordered = altered(lambda data: data["benchmarks"].__setitem__(
    0, dict(reversed(list(data["benchmarks"][0].items())))))
assert summarize(reordered).returncode == 0, "direct scenario identity is independent of member order"
print("PASS: strict startup identity, timing-order diagnostics and deterministic independent-arm bootstrap evidence.")

# Actual AWK pre-summary gate must reject finite-looking exponent syntax that
# converts to infinity. The old gate accepted all-infinite timings and CV=0.
stats_source = phone_source.split("validate_macrobenchmark_statistics() {", 1)[1].split("\n}\n", 1)[0]
stats_program = stats_source.split("  awk '", 1)[1].rsplit("' \"$1\"", 1)[0]
def check_stats(raw):
    return subprocess.run(["awk", stats_program], input=raw,
                          capture_output=True, text=True, check=False)
assert check_stats(json.dumps(comparison)).returncode == 0
overflow = altered(lambda data: data["benchmarks"][0]["metrics"].update(
    timeToInitialDisplayMs=dict(minimum="OVERFLOW", median="OVERFLOW",
                                maximum="OVERFLOW", coefficientOfVariation=0,
                                runs=["OVERFLOW"] * 10)))
overflow_raw = json.dumps(overflow).replace('"OVERFLOW"', "1e999")
assert check_stats(overflow_raw).returncode != 0, "overflowing numeric token was accepted"
overflow_summary = subprocess.run(["awk", awk_program], input=overflow_raw,
                                  capture_output=True, text=True, check=False)
assert overflow_summary.returncode != 0
print("PASS: phone statistics and summary reject nonfinite exponent conversion.")

# Strict desktop collection applies only to the clean startup timing class;
# the separate profile generation and memory/frame journeys are untouched.
desktop = Path("scripts/run-android-startup-profile-benchmark.sh").read_text(encoding="utf-8")
class_filter = "-Pandroid.testInstrumentationRunnerArguments.class=com.nuvio.android.baselineprofile.StartupBenchmark"
assert desktop.count(class_filter) == 2
for flavor_task in ("connectedFullBenchmarkReleaseAndroidTest", "connectedPlaystoreBenchmarkReleaseAndroidTest"):
    block = desktop.split(flavor_task, 1)[1].split("collect_macrobenchmark_results ", 1)[0]
    assert class_filter in block
assert "startup-comparison-integrity.txt" in desktop and "STARTUP COMPARISON INCONCLUSIVE" in desktop


# StartupBenchmark uses ArtMetric and TTFD on API 33+. Reject unsupported
# devices before root probes, builds or installs, not after collecting evidence.
with tempfile.TemporaryDirectory() as directory:
    fixture = Path(directory)
    (fixture / "scripts").mkdir()
    (fixture / "bin").mkdir()
    (fixture / "scripts/run-android-startup-profile-benchmark.sh").write_text(desktop)
    (fixture / "local.properties").write_text("NUVIO_SUPABASE_URL=https://example.invalid\nNUVIO_SUPABASE_ANON_KEY=synthetic-test-only\n")
    gradlew = fixture / "gradlew"
    gradlew.write_text("#!/bin/sh\nprintf invoked > gradle-invoked\nexit 1\n")
    gradlew.chmod(0o755)
    adb = fixture / "bin/adb"
    adb.write_text("""#!/bin/sh
case "$*" in
  devices) printf 'List of devices attached\nfixture\tdevice\n' ;;
  '-s fixture shell getprop ro.build.version.sdk') printf '%s\n' "$FAKE_API" ;;
  '-s fixture shell getprop ro.product.manufacturer') echo fixture ;;
  '-s fixture shell getprop ro.product.model') echo fixture ;;
  '-s fixture shell getprop ro.product.cpu.abi') echo arm64-v8a ;;
  '-s fixture shell getprop ro.kernel.qemu') echo 0 ;;
  '-s fixture shell getprop ro.hardware') echo fixture ;;
  '-s fixture shell id'|'-s fixture shell su root id')
    printf probed > root-probed
    echo "$FAKE_ROOT"
    ;;
  *) printf 'Unexpected synthetic adb command: %s\n' "$*" >&2; exit 99 ;;
esac
""")
    adb.chmod(0o755)
    def desktop_preflight(api, root):
        for name in ("gradle-invoked", "root-probed"):
            (fixture / name).unlink(missing_ok=True)
        return subprocess.run(
            ["bash", "scripts/run-android-startup-profile-benchmark.sh"],
            cwd=fixture, capture_output=True, text=True, check=False,
            env={**os.environ, "PATH": str(fixture / "bin") + ":" + os.environ["PATH"],
                 "FAKE_API": str(api), "FAKE_ROOT": root,
                 "NUVIO_STARTUP_BENCHMARK_OUTPUT": str(fixture / "results")},
        )
    old_device = desktop_preflight(32, "uid=0(root)")
    assert old_device.returncode != 0 and "Startup comparison requires Android API 33 or newer" in old_device.stderr
    assert not (fixture / "root-probed").exists() and not (fixture / "gradle-invoked").exists()
    supported_unrooted = desktop_preflight(33, "uid=2000(shell)")
    assert supported_unrooted.returncode != 0 and "rooted API 33 device" in supported_unrooted.stderr
    assert (fixture / "root-probed").exists() and not (fixture / "gradle-invoked").exists()
    supported_rooted = desktop_preflight(33, "uid=0(root)")
    assert supported_rooted.returncode != 0 and (fixture / "gradle-invoked").exists()
    supported_modern = desktop_preflight(34, "uid=2000(shell)")
    assert supported_modern.returncode != 0 and (fixture / "gradle-invoked").exists()
    assert not (fixture / "root-probed").exists()
print("PASS: desktop startup comparison rejects API <33 before root probes or Gradle; API 33 root and API 34 gates preserved.")
