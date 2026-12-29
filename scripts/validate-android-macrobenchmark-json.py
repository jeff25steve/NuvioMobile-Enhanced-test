#!/usr/bin/env python3
"""Validate AndroidX Macrobenchmark JSON before it is accepted as evidence.

The checks intentionally validate stable report structure and this repository's
three startup cases, without requiring every optional AndroidX field.
"""
import argparse
import json
import math
import sys
from pathlib import Path, PureWindowsPath

EXPECTED_BENCHMARKS = {
    "startupNoCompilation",
    "startupPartialWithoutBaselineProfile",
    "startupWithBaselineProfile",
}
REQUIRED_METRICS = {
    "timeToInitialDisplayMs",
    "timeToFullDisplayMs",
    "artJitCount",
    "artJitSumMs",
    "artVerifyClassCount",
    "artVerifyClassSumMs",
}
STARTUP_CLASS = "com.nuvio.android.baselineprofile.StartupBenchmark"
STARTUP_ITERATIONS = 10
STARTUP_WARMUPS = {name: 3 if name == "startupPartialWithoutBaselineProfile" else 0 for name in EXPECTED_BENCHMARKS}
# One nanosecond (the source trace timestamp quantum) in milliseconds.
STARTUP_ORDER_TOLERANCE_MS = 0.000001
STARTUP_DURATION_METRICS = {
    "timeToInitialDisplayMs",
    "timeToFullDisplayMs",
}


def fail(message):
    raise ValueError(message)


def finite_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value)


def percentile(sorted_values, percentile_value):
    """Match AndroidX MetricResult.getPercentile's linear interpolation."""
    ideal_index = min(100, max(0, percentile_value)) / 100.0 * (len(sorted_values) - 1)
    first_index = int(ideal_index)
    second_index = first_index + 1
    first_value = sorted_values[first_index]
    second_value = sorted_values[second_index] if second_index < len(sorted_values) else first_value
    ratio = ideal_index - first_index
    return first_value * (1 - ratio) + second_value * ratio


def matches_summary(label, field, reported, expected):
    if not math.isclose(reported, expected, rel_tol=1e-9, abs_tol=1e-9):
        fail(f"{label}.{field} ({reported}) does not match the raw runs ({expected})")



def reject_duplicate_keys(pairs):
    """Reject ambiguous JSON objects instead of silently keeping the last value."""
    result = {}
    for key, value in pairs:
        if key in result:
            fail(f"duplicate JSON object key: {key}")
        result[key] = value
    return result


def validate_sampled_metrics(label, result, repeats):
    """Validate AndroidX SampledMetricResult without inventing percentile math."""
    sampled = result.get("sampledMetrics", {})
    if not isinstance(sampled, dict):
        fail(f"{label}.sampledMetrics must be an object when present")
    for metric_name, metric in sampled.items():
        metric_label = f"{label}.sampledMetrics.{metric_name}"
        if not isinstance(metric, dict):
            fail(f"{metric_label} must be an object")
        percentiles = ("P50", "P90", "P95", "P99")
        for field in percentiles:
            if not finite_number(metric.get(field)):
                fail(f"{metric_label}.{field} must be a finite number")
        if not all(metric[left] <= metric[right] for left, right in zip(percentiles, percentiles[1:])):
            fail(f"{metric_label} percentiles must be non-decreasing from P50 through P99")
        runs = metric.get("runs")
        if not isinstance(runs, list) or not runs:
            fail(f"{metric_label}.runs must be a non-empty array of per-iteration samples")
        if repeats is not None and len(runs) != repeats:
            fail(f"{metric_label}.runs has {len(runs)} iterations but repeatIterations is {repeats}")
        for iteration, samples in enumerate(runs):
            if not isinstance(samples, list) or not samples:
                fail(f"{metric_label}.runs[{iteration}] must be a non-empty sample array")
            if not all(finite_number(value) for value in samples):
                fail(f"{metric_label}.runs[{iteration}] must contain only finite numbers")


def validate_optional_context(context):
    """Validate AndroidX context fields when present, preserving older outputs."""
    for field in ("cpuCoreCount", "cpuMaxFreqHz", "memTotalBytes"):
        value = context.get(field)
        if value is not None and (
            not isinstance(value, int) or isinstance(value, bool) or value <= 0
        ):
            fail(f"context.{field} must be a positive integer when present")
    for field in ("cpuLocked", "sustainedPerformanceModeEnabled"):
        value = context.get(field)
        if value is not None and not isinstance(value, bool):
            fail(f"context.{field} must be a boolean when present")

    compilation_mode = context.get("compilationMode")
    if compilation_mode is not None and (
        not isinstance(compilation_mode, str) or not compilation_mode.strip()
    ):
        fail("context.compilationMode must be a non-empty string when present")
    payload = context.get("payload")
    if payload is not None and (
        not isinstance(payload, dict)
        or not all(isinstance(key, str) and isinstance(value, str) for key, value in payload.items())
    ):
        fail("context.payload must be an object containing string keys and values when present")



def validate_profiler_outputs(label, result):
    """Check trace references are unique, named, and confined to relative paths."""
    outputs = result.get("profilerOutputs")
    if outputs is None:
        return
    if not isinstance(outputs, list):
        fail(f"{label}.profilerOutputs must be an array when present")
    labels = set()
    for index, output in enumerate(outputs):
        item_label = f"{label}.profilerOutputs[{index}]"
        if not isinstance(output, dict):
            fail(f"{item_label} must be an object")
        for field in ("type", "label", "filename"):
            if not isinstance(output.get(field), str) or not output[field].strip():
                fail(f"{item_label}.{field} must be a non-empty string")
        if output["label"] in labels:
            fail(f"{label}.profilerOutputs contains duplicate label: {output['label']}")
        # Keep this enum aligned with AndroidX BenchmarkData.ProfilerOutput.Type.
        # Unknown types cannot be reliably interpreted by downstream trace tooling.
        if output["type"] not in {"MethodTrace", "PerfettoTrace", "StackSamplingTrace"}:
            fail(f"{item_label}.type is not a supported AndroidX profiler output type")
        labels.add(output["label"])
        filename = output["filename"]
        path = Path(filename)
        windows_path = PureWindowsPath(filename)
        # Trace references are consumed by CI artifact tooling on multiple
        # operating systems. Validate both path grammars on every runner:
        # Windows drive-relative paths (for example C:trace) are not absolute,
        # but still escape the intended artifact-relative namespace.
        if (
            path.is_absolute()
            or windows_path.is_absolute()
            or bool(windows_path.drive)
            or ".." in path.parts
            or ".." in windows_path.parts
            or "\\" in filename
            or filename != filename.strip()
            or filename.endswith(("/", "\\"))
            or path == Path(".")
        ):
            fail(f"{item_label}.filename must be a safe relative file path")

def validate_startup_comparison(by_name):
    """Require the actual three Nuvio startup scenarios, not generic test reports."""
    if set(by_name) != EXPECTED_BENCHMARKS:
        fail("startup comparison must contain exactly the three named StartupBenchmark cases")
    anomalies = []
    for name in sorted(EXPECTED_BENCHMARKS):
        result = by_name[name]
        if result["className"] != STARTUP_CLASS:
            fail(f"{name}: expected exact StartupBenchmark class")
        if result.get("repeatIterations") != STARTUP_ITERATIONS:
            fail(f"{name}: expected {STARTUP_ITERATIONS} measured iterations")
        warmups = result.get("warmupIterations")
        if type(warmups) is not int or warmups != STARTUP_WARMUPS[name]:
            fail(f"{name}: expected {STARTUP_WARMUPS[name]} compilation warmups")
        perfetto = [item["label"] for item in (result.get("profilerOutputs") or [])
                    if item["type"] == "PerfettoTrace"]
        if set(perfetto) != {f"Trace Iteration {i}" for i in range(STARTUP_ITERATIONS)}:
            fail(f"{name}: expected an exact Perfetto trace label for every measured iteration")
        metrics = result["metrics"]
        ttid = metrics["timeToInitialDisplayMs"]["runs"]
        ttfd = metrics["timeToFullDisplayMs"]["runs"]
        # AndroidX selects initial and fully-drawn render frames independently.
        # An inverse pair is inconclusive evidence, not corrected measurement.
        for iteration, (initial, full) in enumerate(zip(ttid, ttfd)):
            if initial - full > STARTUP_ORDER_TOLERANCE_MS:
                anomalies.append(f"{name} iteration {iteration}: TTFD {full} ms is before TTID {initial} ms")
    return anomalies


def validate(path, *, startup_comparison=False):
    try:
        data = json.loads(
            Path(path).read_text(encoding="utf-8"),
            parse_constant=lambda value: fail(f"non-standard JSON numeric constant: {value}"),
            object_pairs_hook=reject_duplicate_keys,
        )
    except (OSError, UnicodeError, json.JSONDecodeError) as error:
        fail(f"cannot read valid UTF-8 JSON: {error}")

    if not isinstance(data, dict):
        fail("top-level report must be an object")

    context = data.get("context")
    if not isinstance(context, dict):
        fail("context must be an object")
    build = context.get("build")
    if not isinstance(build, dict):
        fail("context.build must be an object")
    for field in ("brand", "device", "model", "fingerprint"):
        if not isinstance(build.get(field), str) or not build[field].strip():
            fail(f"context.build.{field} must be a non-empty string")
    version = build.get("version")
    if not isinstance(version, dict) or not isinstance(version.get("sdk"), int) or isinstance(version.get("sdk"), bool):
        fail("context.build.version.sdk must be an integer")
    if version["sdk"] <= 0:
        fail("context.build.version.sdk must be a positive Android API level")

    validate_optional_context(context)

    benchmarks = data.get("benchmarks")
    if not isinstance(benchmarks, list) or not benchmarks:
        fail("benchmarks must be a non-empty array")

    by_name = {}
    for index, result in enumerate(benchmarks):
        label = f"benchmarks[{index}]"
        if not isinstance(result, dict):
            fail(f"{label} must be an object")
        name = result.get("name")
        if not isinstance(name, str) or not name.strip():
            fail(f"{label}.name must be a non-empty string")
        if name in by_name:
            fail(f"duplicate benchmark result: {name}")
        by_name[name] = result
        if not isinstance(result.get("className"), str) or not result["className"].strip():
            fail(f"{label}.className must be a non-empty string")
        if not finite_number(result.get("totalRunTimeNs")) or result["totalRunTimeNs"] <= 0:
            fail(f"{label}.totalRunTimeNs must be a positive finite number")
        repeats = result.get("repeatIterations")
        if repeats is not None and (not isinstance(repeats, int) or isinstance(repeats, bool) or repeats <= 0):
            fail(f"{label}.repeatIterations must be a positive integer when present")

        params = result.get("params")
        if params is not None and (
            not isinstance(params, dict)
            or not all(isinstance(key, str) and isinstance(value, str) for key, value in params.items())
        ):
            fail(f"{label}.params must be an object containing string keys and values when present")

        validate_sampled_metrics(label, result, repeats)
        validate_profiler_outputs(label, result)

        metrics = result.get("metrics")
        if not isinstance(metrics, dict) or not metrics:
            fail(f"{label}.metrics must be a non-empty object")
        for metric_name, metric in metrics.items():
            metric_label = f"{label}.metrics.{metric_name}"
            if not isinstance(metric, dict):
                fail(f"{metric_label} must be an object")
            for field in ("minimum", "median", "maximum"):
                if not finite_number(metric.get(field)):
                    fail(f"{metric_label}.{field} must be a finite number")
            if not (metric["minimum"] <= metric["median"] <= metric["maximum"]):
                fail(f"{metric_label} must satisfy minimum <= median <= maximum")
            runs = metric.get("runs")
            if not isinstance(runs, list) or not runs or not all(finite_number(value) for value in runs):
                fail(f"{metric_label}.runs must be a non-empty array of finite numbers")
            if repeats is not None and len(runs) != repeats:
                fail(f"{metric_label}.runs has {len(runs)} values but repeatIterations is {repeats}")

            # Startup durations must be positive; ART counts and elapsed work
            # measurements cannot be negative. Other metrics retain their own
            # domain semantics (for example, frame-overrun deltas may be negative).
            if metric_name in STARTUP_DURATION_METRICS and any(value <= 0 for value in runs):
                fail(f"{metric_label}.runs must contain positive startup durations")
            if metric_name in REQUIRED_METRICS - STARTUP_DURATION_METRICS and any(value < 0 for value in runs):
                fail(f"{metric_label}.runs must contain non-negative measurements")

            # AndroidX serializes min/max/median from the same per-iteration
            # measurements in MetricResult. Validate that evidence relationship,
            # not merely the ordering of the three summary values.
            sorted_runs = sorted(runs)
            matches_summary(metric_label, "minimum", metric["minimum"], sorted_runs[0])
            matches_summary(metric_label, "median", metric["median"], percentile(sorted_runs, 50))
            matches_summary(metric_label, "maximum", metric["maximum"], sorted_runs[-1])

            coefficient = metric.get("coefficientOfVariation")
            if not finite_number(coefficient):
                fail(f"{metric_label}.coefficientOfVariation must be a finite number")
            mean = sum(runs) / len(runs)
            if len(runs) == 1:
                standard_deviation = 0.0
            else:
                squared_deviations = sum((value - mean) ** 2 for value in runs)
                standard_deviation = math.sqrt(squared_deviations / (len(runs) - 1))
            expected_coefficient = 0.0 if mean == 0 else standard_deviation / mean
            matches_summary(
                metric_label,
                "coefficientOfVariation",
                coefficient,
                expected_coefficient,
            )

    missing_benchmarks = EXPECTED_BENCHMARKS - by_name.keys()
    unexpected_missing = sorted(missing_benchmarks)
    if unexpected_missing:
        fail("missing required startup benchmark cases: " + ", ".join(unexpected_missing))
    for name in EXPECTED_BENCHMARKS:
        metrics = by_name[name]["metrics"]
        missing_metrics = REQUIRED_METRICS - metrics.keys()
        if missing_metrics:
            fail(f"{name} missing required metrics: " + ", ".join(sorted(missing_metrics)))

    if startup_comparison:
        if version["sdk"] < 33:
            fail("startup comparison requires Android API 33 or newer")
        return len(by_name), validate_startup_comparison(by_name)
    return len(by_name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--startup-comparison", action="store_true", help="require the exact Nuvio startup comparison scenarios")
    parser.add_argument("report")
    args = parser.parse_args()
    try:
        if args.startup_comparison:
            count, anomalies = validate(args.report, startup_comparison=True)
            if anomalies:
                print("Comparison integrity: INCONCLUSIVE (inverse startup frame attribution; inspect raw traces)")
                for anomaly in anomalies:
                    print(anomaly)
                print("Do not use these timings to claim a startup improvement.")
            else:
                print("Comparison integrity: timing order consistent (not proof of a performance improvement)")
        else:
            count = validate(args.report)
    except ValueError as error:
        print(f"Invalid Macrobenchmark report: {error}", file=sys.stderr)
        sys.exit(1)
    qualifier = "structurally valid" if args.startup_comparison else "valid"
    print(f"PASS: {qualifier} AndroidX Macrobenchmark report with {count} startup cases")
