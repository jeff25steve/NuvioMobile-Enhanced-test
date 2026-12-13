#!/usr/bin/env python3
"""Tests for reproducible, identity-bound kt-affected shadow reports."""

import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "scripts" / "ci" / "build-affected-test-shadow-report.py"
SPEC = importlib.util.spec_from_file_location("affected_shadow_report", MODULE_PATH)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError(f"Cannot load report builder from {MODULE_PATH}")
report_builder = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(report_builder)


class ShadowReportTests(unittest.TestCase):
    def setUp(self):
        self.plan = {
            "changedFiles": ["composeApp/src/commonMain/Search.kt"],
            "groups": [{"task": ":composeApp:testAndroidHostTest", "classes": ["SearchTest"]}],
        }
        self.metadata = {
            "pull_request": 330,
            "base_sha": "a" * 40,
            "head_sha": "b" * 40,
            "workflow_sha": "c" * 40,
            "run_id": "49175418894",
            "run_attempt": "2",
            "tool_version": "v0.7.0",
            "tool_commit": "d" * 40,
            "gradle_args": ":composeApp:testAndroidHostTest --tests SearchTest",
        }

    def test_report_binds_plan_to_exact_pr_and_tool_identity(self):
        report = report_builder.build_report(self.plan, self.metadata)
        self.assertEqual(report["schema_version"], 1)
        self.assertEqual(report["selection_mode"], "shadow-only")
        self.assertEqual(report["source"]["pull_request"], 330)
        self.assertEqual(report["source"]["base_sha"], "a" * 40)
        self.assertEqual(report["source"]["head_sha"], "b" * 40)
        self.assertEqual(report["source"]["workflow_sha"], "c" * 40)
        self.assertEqual(report["source"]["run_id"], "49175418894")
        self.assertEqual(report["source"]["run_attempt"], 2)
        self.assertEqual(report["selector"]["version"], "v0.7.0")
        self.assertEqual(report["selector"]["commit"], "d" * 40)
        self.assertEqual(report["proposal"], self.plan)
        self.assertEqual(report["gradle_args"], self.metadata["gradle_args"])

    def test_report_does_not_mutate_selector_plan(self):
        original = {"changedFiles": [], "groups": []}
        report_builder.build_report(original, self.metadata)
        self.assertEqual(original, {"changedFiles": [], "groups": []})

    def test_missing_or_malformed_revision_identity_is_rejected(self):
        for key in ("base_sha", "head_sha", "workflow_sha", "tool_commit"):
            with self.subTest(key=key):
                metadata = dict(self.metadata)
                metadata[key] = "not-a-sha"
                with self.assertRaises(ValueError):
                    report_builder.build_report(self.plan, metadata)

    def test_missing_run_identity_is_rejected(self):
        metadata = dict(self.metadata)
        metadata["run_attempt"] = ""
        with self.assertRaises(ValueError):
            report_builder.build_report(self.plan, metadata)

    def test_selector_output_must_be_a_json_object_with_expected_collections(self):
        for invalid in ([], {"groups": []}, {"changedFiles": [], "groups": "wrong"}):
            with self.subTest(invalid=invalid):
                with self.assertRaises(ValueError):
                    report_builder.build_report(invalid, self.metadata)


if __name__ == "__main__":
    unittest.main(verbosity=2)
