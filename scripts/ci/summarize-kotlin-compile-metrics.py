#!/usr/bin/env python3
"""Project only safe compiler cost/rebuild metrics from Kotlin's existing file reports.

Kotlin's raw reports include Gradle properties and compiler/source details.
Never upload or print them. The 2.5.0 readable report uses task headings,
time metrics in seconds and BuildAttribute readable rebuild reasons.
Unknown headings, values and tasks are omitted rather than copied.
"""
import argparse
import json
import pathlib
import re

TASKS = frozenset({
    ":composeApp:compileAndroidMain",
    ":composeApp:compileAndroidHostTest",
    ":androidApp:compileFullDebugKotlin",
    ":androidApp:compilePlaystoreDebugKotlin",
    ":androidApp:compileFullBenchmarkReleaseKotlin",
    ":androidApp:compilePlaystoreBenchmarkReleaseKotlin",
    ":androidApp:compileFullNonMinifiedReleaseKotlin",
    ":androidApp:compilePlaystoreNonMinifiedReleaseKotlin",
})
BUILD_GROUPS = {
    (":composeApp:testAndroidHostTest",): "android-host",
    (":androidApp:assembleFullDebug",): "full-debug",
    (":androidApp:assemblePlaystoreDebug",): "playstore-debug",
    (":baselineProfile:assembleFullBenchmarkRelease",): "full-benchmark-instrumentation",
    (":baselineProfile:assemblePlaystoreBenchmarkRelease",): "playstore-benchmark-instrumentation",
    (":androidApp:assembleFullBenchmarkRelease", ":baselineProfile:assembleFullBenchmarkRelease"): "full-r8",
    (":androidApp:assemblePlaystoreBenchmarkRelease", ":baselineProfile:assemblePlaystoreBenchmarkRelease"): "playstore-r8",
    (":androidApp:assembleFullNonMinifiedRelease", ":baselineProfile:assembleFullNonMinifiedRelease"): "full-capture",
    (":androidApp:assemblePlaystoreNonMinifiedRelease", ":baselineProfile:assemblePlaystoreNonMinifiedRelease"): "playstore-capture",
}
PHASES = frozenset({
    "Total Gradle task time",
    "Task action",
    "Run compilation in Gradle worker",
    "Start gradle worker",
    "Connect to Kotlin daemon",
    "Run compilation",
    "Non incremental inprocess compilation",
    "Non incremental compilation in daemon",
    "Incremental compilation in daemon",
    "Compiler time",
    "Compiler initialization time",
    "Compiler code analysis",
    "Compiler translation to IR",
    "Compiler code generation",
    "Compiler IR lowering",
    "Compiler backend",
    "Set up ABI snapshot",
    "Load current classpath snapshot",
    "Shrink current classpath snapshot",
    "Update caches",
    "Sources compilation round",
})
# Kotlin 2.5.0's NUMBER performance metrics. Count-only values let us compare
# actual compiler workload independently of runner speed without source paths.
WORKLOAD_COUNTS = frozenset({
    "Number of lines analyzed",
    "Total compiler iteration",
    "Total kotlin compiler iteration",
    "Number of classpath entries",
})
WORKLOAD_COUNT = re.compile(r"(?:[0-9]{1,9}|[0-9]{1,3}(?:,[0-9]{3}){1,2})")
REASONS = frozenset({
    "Build history file not found",
    "ABI snapshot not found",
    "Last build info not found",
    "Last build info corrupted",
    "Classpath snapshot not found",
    "Failed to get changed files",
    "Failed to compute files to recompile",
    "Failed to compile incrementally",
    "Failed to close caches",
    "Unknown inputs changes",
    "Untracked Java file is removed",
    "Java PSI file is expected",
    "Unknown Java qualifier name",
    "New dependency has been added",
    "Dependency has been removed",
    "Dependency history not found",
    "Dependency history can not be read",
    "Dependency history id not available",
    "Non incremental build in history",
    "In-process execution",
    "Incremental compilation is not enabled",
    "Incremental compilation might be incorrect (KT-62686)",
    "Compiler arguments changed",
    "Incremental compilation configuration changed",
})
KNOWN_SKIPS = frozenset({"FROM-CACHE", "UP-TO-DATE", "NO-SOURCE", "SKIPPED"})
TASK_HEADER = re.compile(r"Task '([^']+)' (finished in|was skipped:) (.*)")
DURATION = re.compile(r"([0-9]{1,7}|[0-9]{1,3}(?:,[0-9]{3}){1,2})\.([0-9]{3}) s")
REASON_COUNT = re.compile(r"(.+)\([0-9]{1,7}\)")
MAX_REPORT_BYTES = 8 * 1024 * 1024
MAX_REPORTS = 16


def millis(value):
    match = DURATION.fullmatch(value)
    if match is None:
        return None
    return int(match[1].replace(",", "")) * 1000 + int(match[2])


def parse_report(text):
    rows = []
    build_group = "unknown"
    row = None
    section = None
    reasons = set()

    def finish():
        if row is not None:
            row["rebuild_reasons"] = sorted(reasons)
            rows.append(row)

    for line in text.splitlines():
        # A fresh top-level task always ends the previous one, even if it is
        # not among the known Android compilation tasks.
        # Only the exact compile invocation names are exported; never the
        # report's arbitrary Gradle parameter strings.
        if line.startswith("  tasks = [") and line.endswith("]") and not rows and row is None:
            requested = tuple(line[len("  tasks = ["):-1].split(", "))
            build_group = BUILD_GROUPS.get(requested, "unknown")
        if line.startswith("Task '"):
            finish()
            row = None
            section = None
            reasons = set()
            header = TASK_HEADER.fullmatch(line)
            if header is None or header[1] not in TASKS:
                continue
            row = {"task": header[1], "build_group": build_group, "phase_ms": {}}
            if header[2] == "was skipped:":
                row["status"] = header[3] if header[3] in KNOWN_SKIPS else "SKIPPED"
            else:
                duration = millis(header[3])
                if duration is None:
                    row = None
                    continue
                row["status"] = "FINISHED"
                row["elapsed_ms"] = duration
            continue
        if row is None or row["status"] != "FINISHED":
            continue
        if line and not line.startswith(" "):
            section = line if line in {"Time metrics:", "Size metrics:", "Build attributes:", "GC metrics:"} else None
            continue
        label, _, value = line.strip().partition(": ")
        if section == "Time metrics:" and label in PHASES:
            duration = millis(value)
            if duration is not None:
                row["phase_ms"][label] = duration
        elif section == "Size metrics:" and label in WORKLOAD_COUNTS:
            if WORKLOAD_COUNT.fullmatch(value):
                row.setdefault("workload_counts", {})[label] = int(value.replace(",", ""))
        elif section == "Build attributes:":
            counted = REASON_COUNT.fullmatch(line.strip())
            reason = value if label == "REBUILD_REASON" else counted[1] if counted else None
            if reason in REASONS:
                reasons.add(reason)
        elif section == "GC metrics:" and label == "GC time":
            duration = millis(value)
            if duration is not None:
                row["gc_time_ms"] = row.get("gc_time_ms", 0) + duration
    finish()
    return rows


def collect_reports(directory):
    reports = []
    if not directory.is_dir() or directory.is_symlink():
        return reports
    for path in sorted(directory.glob("*.txt"))[:MAX_REPORTS]:
        try:
            if path.is_symlink() or not path.is_file() or path.stat().st_size > MAX_REPORT_BYTES:
                continue
            rows = parse_report(path.read_text(encoding="utf-8", errors="replace"))
        except OSError:
            continue
        if rows:
            reports.append(rows)
    return reports


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=pathlib.Path)
    args = parser.parse_args()
    reports = collect_reports(args.directory)
    # No raw file names, arbitrary strings, paths, input values, compiler
    # arguments or log lines are included, even on empty or partial reports.
    print(json.dumps({"kotlin_compile_reports": reports}, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
