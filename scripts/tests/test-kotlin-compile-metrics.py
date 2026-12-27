#!/usr/bin/env python3
"""Kotlin 2.5 file-report projection: only allowlisted numbers and reasons."""
import importlib.util
import pathlib
import tempfile
import unittest
from unittest.mock import patch

ROOT = pathlib.Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "compile_metrics", ROOT / "scripts/ci/summarize-kotlin-compile-metrics.py"
)
metrics = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(metrics)


class CompileMetricsTests(unittest.TestCase):
    def test_selects_phase_costs_and_rebuild_reasons_per_task(self):
        report = """Gradle start parameters:
  tasks = [:androidApp:assembleFullDebug]
  project properties args = [DO_NOT_EXPORT_SECRET]
Time metrics:
  Compiler time: 999.000 s
Task ':composeApp:compileAndroidMain' finished in 217.380 s
  Task info:
    Kotlin language version: 2.5
  Compilation log for task ':composeApp:compileAndroidMain':
    Source changes: Unknown
    /private/path/DO_NOT_EXPORT_SECRET.kt
Time metrics:
  Connect to Kotlin daemon: 1.800 s
  Run compilation: 210.123 s
    Non incremental compilation in daemon: 209.999 s
      Compiler initialization time: 0.500 s
      Compiler code analysis: 121.150 s
      Compiler code generation: 88.000 s
  Unknown metric: DO_NOT_EXPORT_SECRET
Build attributes:
  REBUILD_REASON: Unknown inputs changes
GC metrics:
  PS Scavenge:
    GC count: 10
    GC time: 3.125 s

Task ':composeApp:compileAndroidHostTest' finished in 32.060 s
Time metrics:
  Incremental compilation in daemon: 28.100 s
Build attributes:
  REBUILD_REASON:
    Last build info not found(1)
    Compiler arguments changed(2)
    DO_NOT_EXPORT_SECRET(1)

Task ':private:DO_NOT_EXPORT_SECRET' finished in 100.000 s
Time metrics:
  Compiler time: 100.000 s
"""
        data = metrics.parse_report(report)
        self.assertEqual(len(data), 2)
        main, host = data
        self.assertEqual(main["task"], ":composeApp:compileAndroidMain")
        self.assertEqual(main["build_group"], "full-debug")
        self.assertEqual(host["build_group"], "full-debug")
        self.assertEqual(main["elapsed_ms"], 217380)
        self.assertEqual(main["phase_ms"]["Connect to Kotlin daemon"], 1800)
        self.assertEqual(main["phase_ms"]["Compiler code analysis"], 121150)
        self.assertNotIn("Compiler time", main["phase_ms"])
        self.assertEqual(main["rebuild_reasons"], ["Unknown inputs changes"])
        self.assertEqual(main["gc_time_ms"], 3125)
        self.assertEqual(host["phase_ms"]["Incremental compilation in daemon"], 28100)
        self.assertEqual(host["rebuild_reasons"], ["Compiler arguments changed", "Last build info not found"])
        self.assertNotIn("DO_NOT_EXPORT_SECRET", str(data))

    def test_skipped_and_unrecognised_values_do_not_impersonate_timings(self):
        data = metrics.parse_report("""Task ':composeApp:compileAndroidMain' was skipped: FROM-CACHE
Task ':composeApp:compileAndroidHostTest' was skipped: /secret/DONT_COPY
Time metrics:
  Compiler time: 100.000 s
Build attributes:
  REBUILD_REASON: a private value
""")
        self.assertEqual(len(data), 2)
        self.assertEqual(data[0]["status"], "FROM-CACHE")
        self.assertEqual(data[1]["status"], "SKIPPED")
        self.assertNotIn("elapsed_ms", data[0])
        self.assertEqual(data[1]["phase_ms"], {})
        self.assertNotIn("gc_time_ms", data[1])
        self.assertNotIn("DONT_COPY", str(data))

    def test_only_bounded_numeric_workload_metrics_per_finished_known_task(self):
        report = """Gradle start parameters:
  tasks = [:androidApp:assembleFullBenchmarkRelease, :baselineProfile:assembleFullBenchmarkRelease]
  Number of lines analyzed: 999999
Size metrics:
  Number of lines analyzed: 888888
Task ':composeApp:compileAndroidMain' finished in 301.216 s
Time metrics:
  Number of lines analyzed: 777777
Size metrics:
  Number of lines analyzed: 418,532
  Total compiler iteration: 1
    Total kotlin compiler iteration: 1
  Number of classpath entries: 262
  Arbitrary counter: 123456
  Total size of the cache directory: 10 MB
  SECRET_PROPERTY: 1234
GC metrics:
  Number of lines analyzed: 666666
Task ':composeApp:compileAndroidHostTest' finished in 32.060 s
Size metrics:
  Number of lines analyzed: 10000
  Total compiler iteration: 2
  Total kotlin compiler iteration: 0
  Number of classpath entries: 999999999
Task ':private:SECRET_TASK' finished in 100.000 s
Size metrics:
  Number of lines analyzed: 999999999
Task ':androidApp:compileFullBenchmarkReleaseKotlin' was skipped: FROM-CACHE
Size metrics:
  Number of lines analyzed: 999999999
"""
        data = metrics.parse_report(report)
        self.assertEqual(len(data), 3)
        self.assertEqual(data[0].get("workload_counts"), {
            "Number of lines analyzed": 418532,
            "Total compiler iteration": 1,
            "Total kotlin compiler iteration": 1,
            "Number of classpath entries": 262,
        })
        self.assertEqual(data[1].get("workload_counts"), {
            "Number of lines analyzed": 10000,
            "Total compiler iteration": 2,
            "Total kotlin compiler iteration": 0,
            "Number of classpath entries": 999999999,
        })
        self.assertNotIn("workload_counts", data[2])
        self.assertNotIn("SECRET", str(data))
        self.assertNotIn("Arbitrary counter", str(data))
        self.assertNotIn("Total size of the cache directory", str(data))

    def test_workload_metrics_reject_non_numeric_malformed_and_oversized_values(self):
        for value in ("-1", "+1", "1.5", "1e2", "1 MB", "12,34", "1000,000",
                      "1,000,000,000", "1000000000", "99999999999999999",
                      "123 /private/SECRET", "１２３", "SECRET"):
            with self.subTest(value=value):
                data = metrics.parse_report(
                    "Task ':composeApp:compileAndroidMain' finished in 1.234 s\n"
                    "Size metrics:\n"
                    f"  Number of lines analyzed: {value}\n"
                    "  Total compiler iteration: 1\n"
                    "  Number of classpath entries: 12,345\n"
                )
                self.assertEqual(data[0].get("workload_counts"), {
                    "Total compiler iteration": 1,
                    "Number of classpath entries": 12345,
                })
                self.assertNotIn("SECRET", str(data))

    def test_report_collection_has_no_raw_names_or_symlinks(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = pathlib.Path(tmp)
            (directory / "secret-filename.txt").write_text(
                "Task ':composeApp:compileAndroidMain' finished in 1.234 s\n"
            )
            (directory / "unrecognised.txt").write_text("private params only")
            (directory / "link.txt").symlink_to(directory / "secret-filename.txt")
            (directory / "raw.json").write_text("private")
            data = metrics.collect_reports(directory)
            self.assertEqual(len(data), 1)
            self.assertEqual(data[0][0]["elapsed_ms"], 1234)
            self.assertNotIn("secret-filename", str(data))
            self.assertEqual(metrics.collect_reports(directory / "missing"), [])
            with patch.object(metrics, "MAX_REPORT_BYTES", 1):
                self.assertEqual(metrics.collect_reports(directory), [])
            # Eligible reports beyond the fixed work budget are not read.
            (directory / "a.txt").write_text(
                "Task ':composeApp:compileAndroidMain' finished in 0.500 s\n"
            )
            with patch.object(metrics, "MAX_REPORTS", 1):
                self.assertEqual(metrics.collect_reports(directory)[0][0]["elapsed_ms"], 500)


if __name__ == "__main__":
    unittest.main()
