#!/usr/bin/env python3
"""Regression tests for AndroidX sampled Macrobenchmark output and context metadata."""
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
single = {"minimum": 1.0, "median": 2.0, "maximum": 3.0,
          "runs": [1.0, 2.0, 3.0], "coefficientOfVariation": 0.5}
sampled = {"P50": 5.0, "P90": 9.0, "P95": 9.5, "P99": 10.0,
           "runs": [[4.0, 5.0, 6.0], [8.0, 9.0, 10.0], [9.0, 9.5, 10.0]]}
required = (
    "timeToInitialDisplayMs", "timeToFullDisplayMs", "artJitCount",
    "artJitSumMs", "artVerifyClassCount", "artVerifyClassSumMs",
)
valid = {
    "context": {
        "build": {"brand": "Fixture", "device": "fixture_device",
                  "model": "Fixture", "fingerprint": "fixture/fingerprint",
                  "version": {"sdk": 35}},
        "compilationMode": "CompilationMode.None",
        "payload": {"variant": "full", "source": "ci"},
    },
    "benchmarks": [
        {"name": name, "className": "com.example.StartupBenchmark",
         "totalRunTimeNs": 1000, "repeatIterations": 3,
         "params": {"scenario": "cold"},
         "metrics": {key: copy.deepcopy(single) for key in required},
         "sampledMetrics": {"frameDurationCpuMs": copy.deepcopy(sampled)}}
        for name in names
    ],
}

def accepted(label, payload):
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "benchmarkData.json"
        path.write_text(json.dumps(payload), encoding="utf-8")
        assert validate(path) == 3, f"{label} should be accepted"

def rejected(label, payload):
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "benchmarkData.json"
        path.write_text(json.dumps(payload), encoding="utf-8")
        try:
            validate(path)
        except ValueError:
            return
        raise AssertionError(f"validator accepted {label}")

accepted("AndroidX sampled metrics with three iteration arrays", valid)

trace_valid = copy.deepcopy(valid)
trace_valid["benchmarks"][0]["profilerOutputs"] = [
    {"type": "PerfettoTrace", "label": "startup trace", "filename": "traces/startup.perfetto-trace"}
]
accepted("safe relative profiler trace reference", trace_valid)

for unsupported_type in ("", "perfetto", "UnknownTrace", "SourceStamp"):
    unsupported_trace_type = copy.deepcopy(trace_valid)
    unsupported_trace_type["benchmarks"][0]["profilerOutputs"][0]["type"] = unsupported_type
    rejected(f"unsupported AndroidX profiler output type {unsupported_type!r}", unsupported_trace_type)

for supported_type in ("MethodTrace", "PerfettoTrace", "StackSamplingTrace"):
    supported_trace_type = copy.deepcopy(trace_valid)
    supported_trace_type["benchmarks"][0]["profilerOutputs"][0]["type"] = supported_type
    accepted(f"AndroidX profiler output type {supported_type}", supported_trace_type)

duplicate_trace_label = copy.deepcopy(trace_valid)
duplicate_trace_label["benchmarks"][0]["profilerOutputs"].append(
    {"type": "MethodTrace", "label": "startup trace", "filename": "traces/other.trace"}
)
rejected("duplicate profiler output labels", duplicate_trace_label)

unsafe_trace_path = copy.deepcopy(trace_valid)
unsafe_trace_path["benchmarks"][0]["profilerOutputs"][0]["filename"] = "../outside.trace"
rejected("profiler trace path traversal", unsafe_trace_path)

windows_trace_path = copy.deepcopy(trace_valid)
windows_trace_path["benchmarks"][0]["profilerOutputs"][0]["filename"] = r"traces\..\outside.trace"
rejected("Windows-style profiler trace path traversal on a POSIX runner", windows_trace_path)

for unsafe_filename in (
    "C:outside.trace",
    r"C:\\outside.trace",
    r"\\\\server\\share\\outside.trace",
    ".",
    "traces/",
    r"traces\\",
    " traces/startup.perfetto-trace",
):
    unsafe_path = copy.deepcopy(trace_valid)
    unsafe_path["benchmarks"][0]["profilerOutputs"][0]["filename"] = unsafe_filename
    rejected(f"non-portable profiler filename {unsafe_filename!r}", unsafe_path)

bad_order = copy.deepcopy(valid)
bad_order["benchmarks"][0]["sampledMetrics"]["frameDurationCpuMs"]["P95"] = 8.5
rejected("sampled percentile ordering that decreases from P90 to P95", bad_order)

bad_iteration_count = copy.deepcopy(valid)
bad_iteration_count["benchmarks"][1]["sampledMetrics"]["frameDurationCpuMs"]["runs"].pop()
rejected("sampled metric with fewer iteration arrays than repeatIterations", bad_iteration_count)

bad_sample = copy.deepcopy(valid)
bad_sample["benchmarks"][2]["sampledMetrics"]["frameDurationCpuMs"]["runs"][1] = [8.0, float("nan")]
rejected("non-finite sample value", bad_sample)

empty_iteration = copy.deepcopy(valid)
empty_iteration["benchmarks"][0]["sampledMetrics"]["frameDurationCpuMs"]["runs"][0] = []
rejected("empty sampled iteration", empty_iteration)

bad_payload = copy.deepcopy(valid)
bad_payload["context"]["payload"]["variant"] = 35
rejected("non-string AndroidX context payload value", bad_payload)

bad_mode = copy.deepcopy(valid)
bad_mode["context"]["compilationMode"] = ""
rejected("empty compilation mode", bad_mode)

bad_params = copy.deepcopy(valid)
bad_params["benchmarks"][0]["params"]["scenario"] = False
rejected("non-string benchmark parameter", bad_params)

legacy = copy.deepcopy(valid)
legacy["context"].pop("compilationMode")
legacy["context"].pop("payload")
for result in legacy["benchmarks"]:
    result.pop("sampledMetrics")
    result.pop("params")
accepted("older AndroidX report without optional sampled/context fields", legacy)

print("PASS: sampled metric percentiles, iteration arrays, finite samples, context metadata and legacy compatibility.")
