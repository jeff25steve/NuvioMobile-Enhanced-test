#!/usr/bin/env python3
"""Validate AndroidX Macrobenchmark JSON before it is accepted as evidence.

The checks intentionally validate stable report structure and this repository's
three startup cases, without requiring every optional AndroidX field.
"""
import json
import math
import sys
from pathlib import Path

EXPECTED_BENCHMARKS = {
    "startupNoCompilation",
    "startupPartialWithoutBaselineProfile",
    "startupWithBaselineProfile",
}
STARTUP_DURATION_METRICS = {
    "timeToInitialDisplayMs",
    "timeToFullDisplayMs",
}
REQUIRED_METRICS = {
    "timeToInitialDisplayMs",
    "timeToFullDisplayMs",
    "artJitCount",
    "artJitSumMs",
    "artVerifyClassCount",
    "artVerifyClassSumMs",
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


def validate(path):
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

    # AndroidX includes hardware context in benchmarkData.json. Validate these
    # fields when emitted, but keep them optional for older library/device output.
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

            # Required startup duration and ART work metrics are counts or elapsed
            # time; unlike FrameTimingMetric.frameOverrunMs, negative values have
            # no valid interpretation for these fields.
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

    return len(by_name)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: validate-android-macrobenchmark-json.py REPORT.json", file=sys.stderr)
        sys.exit(2)
    try:
        count = validate(sys.argv[1])
    except ValueError as error:
        print(f"Invalid Macrobenchmark report: {error}", file=sys.stderr)
        sys.exit(1)
    print(f"PASS: valid AndroidX Macrobenchmark report with {count} startup cases")
