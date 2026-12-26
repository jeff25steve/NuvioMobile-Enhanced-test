#!/usr/bin/env python3
"""Contract tests ensuring the PR planner's Android host lane is actually invoked."""

import pathlib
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

    def test_called_workflow_is_reusable_and_receives_required_secrets(self):
        host = read(".github/workflows/android-host-regression.yml")
        self.assertIn("on:\n  workflow_call:", host)
        self.assertIn("${{ secrets.GRADLE_ENCRYPTION_KEY }}", host)
        self.assertIn("${{ secrets.NUVIO_LOCAL_PROPERTIES_BASE64 }}", host)

    def test_pr_validation_contract_workflow_runs_this_contract(self):
        workflow = read(".github/workflows/pr-validation-contracts.yml")
        self.assertIn("python3 scripts/tests/test-pr-host-regression-wiring.py", workflow)
        self.assertEqual(workflow.count("scripts/tests/test-pr-host-regression-wiring.py"), 3)


if __name__ == "__main__":
    unittest.main()
