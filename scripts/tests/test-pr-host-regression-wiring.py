#!/usr/bin/env python3
"""Contract tests ensuring the PR planner's Android host lane is actually invoked."""

import os
import pathlib
import subprocess
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]


def read(relative_path: str) -> str:
    return (ROOT / relative_path).read_text(encoding="utf-8")


class PrHostRegressionWiringTests(unittest.TestCase):
    def test_planned_host_regression_calls_the_reusable_workflow(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        self.assertIn(
            "run_host_regression: ${{ steps.validation-plan.outputs.run_host_regression }}",
            workflow,
        )
        self.assertIn("  android-host-regression:\n", workflow)
        job = workflow.split("  android-host-regression:\n", 1)[1].split(
            "\n  full-debug-build:", 1
        )[0]
        self.assertIn("needs: plan", job)
        self.assertIn("needs.plan.result == 'success'", job)
        self.assertIn("needs.plan.outputs.run_host_regression == 'true'", job)
        self.assertIn("github.event_name == 'workflow_dispatch'", job)
        self.assertIn("uses: ./.github/workflows/android-host-regression.yml", job)
        self.assertIn("secrets: inherit", job)

    def test_integration_pr_host_gate_has_one_owner(self):
        debug = read(".github/workflows/pr-full-debug-build.yml")
        contract = read(".github/workflows/android-startup-benchmark-contract.yml")
        # Only delegate a PR when the receiving workflow handles every lifecycle
        # event and the same trusted planner still selects a fresh host run.
        events = "types: [opened, synchronize, reopened, ready_for_review, converted_to_draft]"
        for workflow in (debug, contract):
            self.assertIn(events, workflow)
            self.assertIn("ref: main-build-testing", workflow)
            self.assertIn("python3 scripts/ci/pr-validation-plan.py", workflow)
        self.assertIn("branches: [main-build-testing]", contract)
        self.assertNotIn("    paths:", contract.split("jobs:", 1)[0])
        owner = contract.split("\n  host-regression:\n", 1)[1]
        for marker in ("needs.plan.result == 'success'", "github.event.pull_request.draft == false",
                       "needs.plan.outputs.run_host_regression == 'true'",
                       "uses: ./.github/workflows/android-host-regression.yml", "secrets: inherit"):
            self.assertIn(marker, owner)
        job = debug.split("\n  android-host-regression:\n", 1)[1].split("\n  full-debug-build:", 1)[0]
        self.assertIn("branches: [enhanced, main-build-testing]", debug)
        self.assertIn("github.event_name == 'workflow_dispatch' ||", job)
        self.assertIn("github.event.pull_request.base.ref != 'main-build-testing' &&", job)
        self.assertIn("needs.plan.outputs.run_host_regression == 'true'", job)

    def test_host_workflow_edit_does_not_start_unrelated_native_qualification(self):
        native = read(".github/workflows/build-media3-custom-aars.yml")
        triggers = native.split("\npermissions:", 1)[0]
        host_path = "'.github/workflows/android-host-regression.yml'"
        # The host workflow does not modify Media3/FFmpeg inputs. Its fresh
        # validation remains owned by the unfiltered PR contract and push gate.
        self.assertNotIn(host_path, triggers)
        for marker in (
            "'.github/workflows/build-media3-custom-aars.yml'",
            "'settings.gradle.kts'",
            "'tools/media3/ffmpeg-patches/9.1/**'",
            "'tools/media3/patches/**'",
            "'tools/media3/repository/**'",
        ):
            self.assertEqual(triggers.count(marker), 2)
        self.assertIn("uses: ./.github/workflows/android-host-regression.yml", native)
        self.assertIn("Run Android host regression suite on the FFmpeg candidate", native)

        contract = read(".github/workflows/android-startup-benchmark-contract.yml")
        self.assertIn("branches: [main-build-testing]", contract)
        self.assertNotIn("    paths:", contract.split("jobs:", 1)[0])
        self.assertIn("needs.plan.outputs.run_host_regression == 'true'", contract)
        push = read(".github/workflows/android-startup-profile-benchmark.yml")
        self.assertIn(host_path, push.split("permissions:", 1)[0])
        self.assertIn("needs: [preflight, host-tests, patched-media3-ui]", push)

    def test_called_workflow_is_reusable_and_receives_only_cache_encryption_secret(self):
        host = read(".github/workflows/android-host-regression.yml")
        self.assertIn("on:\n  workflow_call:", host)
        self.assertIn("${{ secrets.GRADLE_ENCRYPTION_KEY }}", host)
        self.assertNotIn("NUVIO_LOCAL_PROPERTIES_BASE64", host)
        self.assertNotIn("api.nuvio.tv/.well-known/nuvio", host)
        self.assertIn("run: python3 scripts/ci/prepare-host-runtime-properties.py", host)
        self.assertIn("-Pnuvio.android.distribution=playstore", host)
        self.assertIn("-Pnuvio.ios.distribution=appstore", host)
        self.assertIn(":composeApp:testAndroidHostTest", host)
        self.assertIn("scripts/tests/check-host-test-baseline.py", host)

    def test_beta_common_incremental_mode_is_confined_to_fixed_store_host(self):
        # #610/#612 proved Full still fails; never enable this mode globally
        # or on the mixed-distribution APK runner while the beta is in use.
        catalog = read("gradle/libs.versions.toml")
        self.assertIn('kotlin = "2.5.20-Beta1"', catalog, "Compiler version changed; requalify the scoped policy")
        properties = read("gradle.properties")
        self.assertIn("kotlin.jvm.enableIncrementalCompilationOfCommonSources=false", properties)
        self.assertNotIn("kotlin.jvm.enableIncrementalCompilationOfCommonSources=true", properties)
        host = read(".github/workflows/android-host-regression.yml")
        self.assertEqual(host.count("-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources=true"), 1)
        self.assertIn("-Pnuvio.android.distribution=playstore", host)
        for path in (".github/workflows/pr-full-debug-build.yml", ".github/workflows/pr-playstore-debug-build.yml",
                     ".github/workflows/android-startup-profile-benchmark.yml", ".github/workflows/android-startup-profile-benchmark-ci.yml"):
            self.assertNotIn("-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources=true", read(path))

    def test_host_fixture_is_deterministic_and_never_overwrites_or_reads_runtime_values(self):
        helper = ROOT / "scripts/ci/prepare-host-runtime-properties.py"
        with tempfile.TemporaryDirectory() as first, tempfile.TemporaryDirectory() as second:
            def invoke(directory, **extra):
                return subprocess.run([sys.executable, str(helper)], cwd=directory,
                                      env={"PATH": os.defpath, **extra},
                                      capture_output=True, text=True)
            file = pathlib.Path(first) / "local.properties"
            other = pathlib.Path(second) / "local.properties"
            self.assertEqual(invoke(first).returncode, 0)
            fixture = file.read_bytes()
            self.assertEqual(invoke(second).returncode, 0)
            self.assertEqual(other.read_bytes(), fixture)
            self.assertIn(b"NUVIO_ANDROID_DISTRIBUTION=playstore\n", fixture)
            self.assertIn(b"NUVIO_IOS_DISTRIBUTION=appstore\n", fixture)
            self.assertIn(b"NUVIO_SUPABASE_URL=https://host-validation.example.invalid\n", fixture)
            self.assertIn(b"TMDB_API_KEY=synthetic-host-bundled-key\n", fixture)
            self.assertIn(b"SENTRY_DSN=\n", fixture)
            self.assertNotEqual(invoke(first).returncode, 0)
            self.assertEqual(file.read_bytes(), fixture)
            other.unlink()
            result = invoke(second, SENTRY_DSN="synthetic-unexpected")
            self.assertNotEqual(result.returncode, 0)
            self.assertNotIn("synthetic-unexpected", result.stdout + result.stderr)
            self.assertFalse(other.exists())
            other.symlink_to(pathlib.Path(second) / "missing-target")
            self.assertNotEqual(invoke(second).returncode, 0)
            self.assertTrue(other.is_symlink())

    def test_pr_validation_contract_workflow_runs_this_contract(self):
        workflow = read(".github/workflows/pr-validation-contracts.yml")
        self.assertIn("python3 scripts/tests/test-pr-host-regression-wiring.py", workflow)
        self.assertEqual(workflow.count("scripts/tests/test-pr-host-regression-wiring.py"), 3)


if __name__ == "__main__":
    unittest.main()
