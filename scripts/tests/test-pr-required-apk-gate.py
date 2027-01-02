#!/usr/bin/env python3
"""Exercise the actual inline required APK verdict shell, without Gradle."""
import os
from pathlib import Path
import subprocess
import tempfile
import textwrap
import unittest

ROOT = Path(os.environ.get("NUVIO_REPO_ROOT", Path(__file__).resolve().parents[2]))
WORKFLOW = ROOT / ".github/workflows/pr-full-debug-build.yml"

class RequiredApkGateTest(unittest.TestCase):
    def setUp(self):
        self.text = WORKFLOW.read_text()
        self.assertIn("\n  required-apk-verdict:\n", self.text)
        self.gate = self.text.split("\n  required-apk-verdict:\n", 1)[1]
        self.shell = textwrap.dedent(self.gate.split("        run: |\n", 1)[1])
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.summary = Path(self.temp.name) / "summary"
        self.env = dict(os.environ, GITHUB_STEP_SUMMARY=str(self.summary),
                        EVENT_NAME="pull_request", PR_DRAFT="false",
                        PLAN_RESULT="success", PLAN_MODE="scoped",
                        APK_RESULT="skipped", SPLIT_PROFILES="false", PROFILE_RESULT="skipped",
                        DEBUG_IDENTITY="", PROFILE_IDENTITY="", FULL_UPLOAD_ID="", STORE_UPLOAD_ID="", PROFILE_UPLOAD_ID="",
                        GITHUB_SHA="a"*40, GITHUB_RUN_ID="100", GITHUB_RUN_ATTEMPT="2",
                        GITHUB_REF="refs/pull/42/merge", PR_NUMBER="42", PR_HEAD_SHA="b"*40, PR_BASE_SHA="c"*40,
                        RUN_FULL="false", RUN_PLAYSTORE="false",
                        RUN_PROFILE="false", RUN_HOST="true", RUN_CONTRACTS="true",
                        RUN_MEDIA3="false")

    def invoke(self, **overrides):
        self.summary.unlink(missing_ok=True)
        return subprocess.run(["bash", "-c", self.shell], env=dict(self.env, **overrides),
                              capture_output=True, text=True, timeout=5)

    def test_literal_unique_required_name_and_no_extra_authority(self):
        self.assertEqual(self.text.count("name: Build fullDebug APK\n"), 1)
        self.assertIn("name: Build fullDebug APK\n", self.gate)
        self.assertIn("needs: [plan, full-debug-build, split-profile-build]", self.gate)
        self.assertIn("if: always() && github.event_name == 'pull_request' && github.event.pull_request.draft == false", self.gate)
        self.assertIn("permissions: {}", self.gate)
        self.assertNotIn("uses:", self.gate)
        self.assertNotIn("secrets.", self.gate)
        self.assertNotIn("continue-on-error", self.gate)
        self.assertNotIn("'Build fullDebug APK'", self.text)
        for marker in (
            "PLAN_RESULT: ${{ needs.plan.result }}", "PLAN_MODE: ${{ needs.plan.outputs.mode }}",
            "APK_RESULT: ${{ needs.full-debug-build.result }}",
            "RUN_FULL: ${{ needs.plan.outputs.run_full_debug }}",
            "RUN_PLAYSTORE: ${{ needs.plan.outputs.run_playstore_debug }}",
            "RUN_PROFILE: ${{ needs.plan.outputs.run_profile_variants }}",
        ):
            self.assertIn(marker, self.gate)

    def split_receipts(self):
        identity = ":".join(self.env[name] for name in (
            "GITHUB_SHA","GITHUB_RUN_ID","GITHUB_RUN_ATTEMPT","PR_NUMBER","PR_HEAD_SHA","PR_BASE_SHA","GITHUB_REF"))
        return dict(SPLIT_PROFILES="true",PROFILE_RESULT="success",DEBUG_IDENTITY=identity,
                    PROFILE_IDENTITY=identity,FULL_UPLOAD_ID="11",STORE_UPLOAD_ID="12",PROFILE_UPLOAD_ID="13")

    def test_scoped_host_or_contract_skip_is_honest(self):
        result = self.invoke()
        self.assertEqual(result.returncode, 0, result.stderr)
        summary = self.summary.read_text()
        self.assertIn("no APK built or qualified", summary)
        self.assertNotIn("APK validation passed", summary)

    def test_selected_package_requires_real_heavy_success(self):
        for lane in ("RUN_FULL", "RUN_PLAYSTORE", "RUN_PROFILE"):
            result = self.invoke(APK_RESULT="success", **{lane: "true"})
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("Selected APK validation passed", self.summary.read_text())
            for status in ("skipped", "failure", "cancelled", ""):
                result = self.invoke(APK_RESULT=status, **{lane: "true"})
                self.assertNotEqual(result.returncode, 0, (lane, status))
                self.assertFalse(self.summary.exists())

    def test_plan_failures_unknown_modes_and_malformed_booleans_fail_closed(self):
        for status in ("failure", "cancelled", "skipped", ""):
            self.assertNotEqual(self.invoke(PLAN_RESULT=status).returncode, 0)
        for mode in ("native-cache-prime", "draft", "unknown", ""):
            self.assertNotEqual(self.invoke(PLAN_MODE=mode).returncode, 0)
        for lane in ("RUN_FULL", "RUN_PLAYSTORE", "RUN_PROFILE", "RUN_HOST", "RUN_CONTRACTS", "RUN_MEDIA3"):
            for value in ("", "TRUE", "0", "bogus"):
                self.assertNotEqual(self.invoke(**{lane: value}).returncode, 0)
        for status in ("success", "failure", "cancelled", ""):
            self.assertNotEqual(self.invoke(APK_RESULT=status).returncode, 0)

    def test_broad_and_app_build_modes_are_complete(self):
        full = dict(RUN_FULL="true", RUN_PLAYSTORE="true", RUN_PROFILE="true",
                    RUN_HOST="true", RUN_CONTRACTS="true", RUN_MEDIA3="true", APK_RESULT="success",
                    **self.split_receipts())
        for mode in ("broad", "fail-open", "app-build"):
            values = dict(full, PLAN_MODE=mode, RUN_MEDIA3="false" if mode == "app-build" else "true")
            self.assertEqual(self.invoke(**values).returncode, 0)
            for lane in ("RUN_FULL", "RUN_PLAYSTORE", "RUN_PROFILE", "RUN_HOST", "RUN_CONTRACTS"):
                self.assertNotEqual(self.invoke(**dict(values, **{lane: "false"})).returncode, 0)
            self.assertNotEqual(self.invoke(**dict(values, RUN_MEDIA3="true" if mode == "app-build" else "false")).returncode, 0)

    def test_split_profile_verdict_requires_selected_group_success_exact_pr_and_upload_ids(self):
        split = dict(RUN_FULL="true", RUN_PLAYSTORE="true", RUN_PROFILE="true", APK_RESULT="success",
                     **self.split_receipts())
        self.assertEqual(self.invoke(**split).returncode, 0)
        for key in ("PROFILE_RESULT","APK_RESULT"):
            for status in ("failure","cancelled","skipped",""):
                self.assertNotEqual(self.invoke(**dict(split, **{key:status})).returncode,0)
        for key,value in (("SPLIT_PROFILES","false"),("DEBUG_IDENTITY","stale"),("PROFILE_IDENTITY","stale"),
                          ("GITHUB_REF","refs/pull/41/merge"),("PR_NUMBER",""),("PR_BASE_SHA","d"*40),
                          ("PR_HEAD_SHA","e"*40),("GITHUB_RUN_ATTEMPT","3"),
                          ("FULL_UPLOAD_ID",""),("STORE_UPLOAD_ID","11"),("PROFILE_UPLOAD_ID","12")):
            self.assertNotEqual(self.invoke(**dict(split, **{key:value})).returncode,0,(key,value))
        self.assertEqual(self.invoke(**dict(split,RUN_PLAYSTORE="false",STORE_UPLOAD_ID="")).returncode,0)
        self.assertEqual(self.invoke(**dict(split,RUN_FULL="false",FULL_UPLOAD_ID="")).returncode,0)
        self.assertNotEqual(self.invoke(RUN_FULL="true",APK_RESULT="success",PROFILE_RESULT="success").returncode,0)

    def test_manual_and_draft_never_qualify(self):
        for changes in (dict(EVENT_NAME="workflow_dispatch"), dict(PR_DRAFT="true"), dict(EVENT_NAME="push")):
            self.assertNotEqual(self.invoke(**changes).returncode, 0)

if __name__ == "__main__":
    unittest.main()
