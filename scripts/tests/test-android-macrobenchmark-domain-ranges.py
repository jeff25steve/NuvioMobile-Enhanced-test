#!/usr/bin/env python3
"""Regression tests for domain-invalid negative startup benchmark evidence."""
import copy
import json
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

# The collector and paired runner must operate on the exact object checked.
read_report = runpy.run_path("scripts/validate-android-macrobenchmark-json.py")["read_report"]
with tempfile.TemporaryDirectory() as directory:
    path = Path(directory) / "report.json"
    path.write_text(json.dumps(valid))
    assert read_report(path) == valid
    paired = copy.deepcopy(valid)
    paired["benchmarks"] = paired["benchmarks"][:1]
    paired["benchmarks"][0]["name"] = "coldHomeAndScroll"
    path.write_text(json.dumps(paired))
    assert read_report(path, {"coldHomeAndScroll"}) == paired
    rejected("one case used as three-arm qualification", paired)
    del paired["benchmarks"][0]["metrics"]["artJitSumMs"]
    path.write_text(json.dumps(paired))
    try:
        read_report(path, {"coldHomeAndScroll"})
    except ValueError as error:
        assert "artJitSumMs" in str(error)
    else:
        raise AssertionError("paired evidence missing an ART metric was accepted")
