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

    def test_supported_pr_host_gate_has_one_owner(self):
        debug = read(".github/workflows/pr-full-debug-build.yml")
        contract = read(".github/workflows/android-startup-benchmark-contract.yml")
        # Only delegate a PR when the receiving workflow handles every lifecycle
        # event and the same trusted planner still selects a fresh host run.
        events = "types: [opened, synchronize, reopened, ready_for_review, converted_to_draft]"
        for workflow in (debug, contract):
            self.assertIn(events, workflow)
            self.assertIn("ref: main-build-testing", workflow)
            self.assertIn("python3 scripts/ci/pr-validation-plan.py", workflow)
        self.assertIn("branches: [main-build-testing, 'fix/**', 'perf/**', 'quality/**']", contract)
        self.assertNotIn("    paths:", contract.split("jobs:", 1)[0])
        owner = contract.split("\n  host-regression:\n", 1)[1]
        for marker in ("needs.plan.result == 'success'", "github.event.pull_request.draft == false",
                       "needs.plan.outputs.run_host_regression == 'true'",
                       "uses: ./.github/workflows/android-host-regression.yml", "secrets: inherit"):
            self.assertIn(marker, owner)
        job = debug.split("\n  android-host-regression:\n", 1)[1].split("\n  full-debug-build:", 1)[0]
        self.assertIn("branches: [enhanced, main-build-testing, 'fix/**', 'perf/**', 'quality/**']", debug)
        self.assertIn("github.event_name == 'workflow_dispatch' ||", job)
        self.assertIn("github.event.pull_request.base.ref == 'enhanced' &&", job)
        self.assertNotIn("github.event.pull_request.base.ref != 'main-build-testing'", job)
        self.assertIn("needs.plan.outputs.run_host_regression == 'true'", job)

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
