#!/usr/bin/env python3
"""Behavioral tests for the conservative Nuvio PR validation planner."""

import importlib.util
import os
import pathlib
import unittest
from unittest.mock import patch

ROOT = pathlib.Path(os.environ.get("NUVIO_REPO_ROOT", pathlib.Path(__file__).resolve().parents[2]))
PLANNER_PATH = ROOT / "scripts" / "ci" / "pr-validation-plan.py"
SPEC = importlib.util.spec_from_file_location("pr_validation_plan", PLANNER_PATH)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError(f"Cannot load planner from {PLANNER_PATH}")
planner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(planner)

REPORT_MODULE_PATH = ROOT / "scripts" / "ci" / "build-affected-test-shadow-report.py"
REPORT_SPEC = importlib.util.spec_from_file_location("affected_shadow_report", REPORT_MODULE_PATH)
if REPORT_SPEC is None or REPORT_SPEC.loader is None:
    raise RuntimeError(f"Cannot load report builder from {REPORT_MODULE_PATH}")
report_builder = importlib.util.module_from_spec(REPORT_SPEC)
REPORT_SPEC.loader.exec_module(report_builder)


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


class ValidationPlanTests(unittest.TestCase):
    def test_shared_android_sources_build_both_distributions_and_run_host_tests(self):
        plan = planner.classify_paths([
            "composeApp/src/commonMain/kotlin/com/nuvio/app/Home.kt",
            "androidApp/src/main/res/drawable/app_logo.xml",
        ])
        self.assertTrue(plan["run_full_debug"])
        self.assertTrue(plan["run_playstore_debug"])
        self.assertTrue(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])

    def test_full_distribution_only_change_does_not_build_play_store(self):
        plan = planner.classify_paths([
            "composeApp/src/fullCommonMain/kotlin/com/nuvio/app/FullPolicy.kt",
            "androidApp/src/full/AndroidManifest.xml",
        ])
        self.assertTrue(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_play_store_only_change_does_not_build_full(self):
        plan = planner.classify_paths([
            "composeApp/src/androidPlaystore/kotlin/com/nuvio/app/StorePolicy.kt",
            "androidApp/src/playstore/res/xml/network_security_config.xml",
        ])
        self.assertFalse(plan["run_full_debug"])
        self.assertTrue(plan["run_playstore_debug"])

    def test_documentation_only_change_skips_android_lanes(self):
        plan = planner.classify_paths([
            "docs/engineering/pr-review-guide.md",
            "README.md",
        ])
        for lane in planner.LANE_KEYS:
            self.assertFalse(plan[lane], lane)
        self.assertEqual(plan["mode"], "scoped")

    def test_gradle_build_logic_fails_open_to_broad_validation(self):
        plan = planner.classify_paths(["gradle/libs.versions.toml"])
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertEqual(plan["mode"], "broad")

    def test_baseline_profile_change_runs_profile_and_contract_checks_only(self):
        plan = planner.classify_paths([
            "baselineProfile/src/main/kotlin/com/nuvio/profile/NuvioBaselineProfile.kt"
        ])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertTrue(plan["run_profile_variants"])
        self.assertTrue(plan["run_benchmark_contracts"])

    def test_media3_patch_change_runs_patch_tests_but_not_mobile_apk_builds(self):
        plan = planner.classify_paths([
            "tools/media3/patches/1.11.1/0025-example.patch",
            "tools/media3/manifest/1.11.1.json",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_maven_central_mirror_init_script_runs_media3_source_validation_only(self):
        plan = planner.classify_paths([
            ".github/gradle/maven-central-mirror.init.gradle"
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        for lane in (
            "run_full_debug",
            "run_playstore_debug",
            "run_host_regression",
            "run_benchmark_contracts",
            "run_profile_variants",
        ):
            self.assertFalse(plan[lane], lane)

    def test_media3_documentation_change_does_not_rebuild_or_retest(self):
        plan = planner.classify_paths([
            "docs/engineering/media3-custom-aar-provenance.md"
        ])
        self.assertFalse(plan["run_media3_source_tests"])
        self.assertFalse(plan["run_full_debug"])

    def test_media3_patch_markdown_does_not_trigger_source_validation(self):
        plan = planner.classify_paths([
            "tools/media3/patches/1.11.1/README.md"
        ])
        for lane in planner.LANE_KEYS:
            self.assertFalse(plan[lane], lane)
        self.assertEqual(plan["mode"], "scoped")

    def test_media3_native_build_and_cpp_contract_inputs_use_media3_lane(self):
        plan = planner.classify_paths([
            "tools/media3/build-ffmpeg-6.1.sh",
            "tools/media3/prepare-native-dependencies.sh",
            "tools/media3/tests/downmix_math_test.cc",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])

    def test_unknown_implementation_path_runs_every_lane(self):
        plan = planner.classify_paths(["tools/unclassified/new-build-tool.py"])
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertEqual(plan["mode"], "fail-open")

    def test_draft_pr_suppresses_every_expensive_lane(self):
        plan = planner.classify_paths(
            ["gradle/libs.versions.toml", "composeApp/src/commonMain/App.kt"],
            draft=True,
        )
        for lane in planner.LANE_KEYS:
            self.assertFalse(plan[lane], lane)
        self.assertEqual(plan["mode"], "draft")

    def test_diff_failure_fails_open(self):
        plan = planner.classify_paths([], diff_error="git diff failed")
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertIn("git diff failed", plan["reason"])

    def test_empty_changed_file_list_fails_open(self):
        plan = planner.classify_paths([])
        for lane in planner.LANE_KEYS:
            self.assertTrue(plan[lane], lane)
        self.assertEqual(plan["mode"], "fail-open")

    def test_changed_paths_splits_nul_delimited_filenames(self):
        completed = planner.subprocess.CompletedProcess(
            args=[], returncode=0, stdout=b"first.py\0second.py\0", stderr=b""
        )
        with patch.object(planner.subprocess, "run", return_value=completed):
            paths = planner.changed_paths("base-sha", "head-sha")
        self.assertEqual(paths, ["first.py", "second.py"])

    def test_control_characters_in_paths_and_errors_are_escaped(self):
        plan = planner.classify_paths(
            ["tools/unclassified/unsafe\nrun_full_debug=false.py"],
            diff_error="git diff failed\nrun_playstore_debug=false",
        )
        self.assertEqual(plan["mode"], "fail-open")
        self.assertNotIn("\n", plan["reason"])
        self.assertNotIn("\n", plan["changed_paths"][0])
        self.assertIn("\\x0a", plan["reason"])
        self.assertIn("\\x0a", plan["changed_paths"][0])

    def test_android_host_test_changes_run_host_regression_without_apk_build(self):
        plan = planner.classify_paths([
            "composeApp/src/androidHostTest/kotlin/com/nuvio/app/PlayerTest.kt"
        ])
        self.assertTrue(plan["run_host_regression"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_benchmark_workflow_yaml_change_runs_contracts_without_profile_builds(self):
        plan = planner.classify_paths([
            ".github/workflows/android-startup-profile-benchmark.yml"
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_profile_variants"])

    def test_startup_profile_runner_implementation_change_runs_profile_variants(self):
        plan = planner.classify_paths([
            "scripts/run-android-startup-profile-benchmark.sh"
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertTrue(plan["run_profile_variants"])

    def test_macrobenchmark_contract_tests_and_validator_do_not_build_apks(self):
        plan = planner.classify_paths([
            "scripts/tests/test-android-macrobenchmark-domain-ranges.py",
            "scripts/tests/test-android-macrobenchmark-sampled-metrics.py",
            "scripts/validate-android-macrobenchmark-json.py",
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])
        self.assertFalse(plan["run_media3_source_tests"])

    def test_media3_workflow_changes_run_media3_tests_and_contracts(self):
        plan = planner.classify_paths([
            ".github/workflows/build-media3-custom-aars.yml",
            ".github/workflows/test-media3-source-patches.yml",
        ])
        self.assertTrue(plan["run_media3_source_tests"])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_host_regression_workflow_change_runs_host_and_contract_validation(self):
        plan = planner.classify_paths([
            ".github/workflows/android-host-regression.yml"
        ])
        self.assertTrue(plan["run_host_regression"])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])

    def test_pr_workflow_change_runs_contract_validation_without_android_builds(self):
        plan = planner.classify_paths([
            ".github/workflows/pr-full-debug-build.yml",
            ".github/actions/pr-validation-plan/action.yml",
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])
        self.assertFalse(plan["run_media3_source_tests"])

    def test_android_workflow_contract_scripts_do_not_trigger_app_builds(self):
        for path in (
            "scripts/tests/test-android-host-pr-invocation.sh",
            "scripts/tests/test-android-home-scroll-benchmark.sh",
        ):
            with self.subTest(path=path):
                plan = planner.classify_paths([path])
                self.assertTrue(plan["run_benchmark_contracts"])
                self.assertFalse(plan["run_full_debug"])
                self.assertFalse(plan["run_playstore_debug"])
                self.assertFalse(plan["run_host_regression"])
                self.assertFalse(plan["run_profile_variants"])
                self.assertFalse(plan["run_media3_source_tests"])

    def test_validation_planner_change_runs_contract_validation_without_android_builds(self):
        plan = planner.classify_paths([
            "scripts/ci/pr-validation-plan.py",
            "scripts/tests/test-pr-validation-plan.py",
        ])
        self.assertTrue(plan["run_benchmark_contracts"])
        self.assertFalse(plan["run_full_debug"])
        self.assertFalse(plan["run_playstore_debug"])
        self.assertFalse(plan["run_host_regression"])
        self.assertFalse(plan["run_profile_variants"])
        self.assertFalse(plan["run_media3_source_tests"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
