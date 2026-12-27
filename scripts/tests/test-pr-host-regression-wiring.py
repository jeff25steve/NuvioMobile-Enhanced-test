#!/usr/bin/env python3
"""Contract tests ensuring the PR planner's Android host lane is actually invoked."""

import os
import re
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]


def read(relative_path: str) -> str:
    return (ROOT / relative_path).read_text(encoding="utf-8")


class PrHostRegressionWiringTests(unittest.TestCase):
    def test_exact_stacked_target_scope_and_single_owner(self):
        # The observed ready/draft stacks use both legacy and Dot naming.
        # Do not broaden to every dot/ci research or arbitrary branch.
        supported = ["main-build-testing", "fix/**", "perf/**", "quality/**",
                     "dot/fix-*", "dot/perf-*", "dot/ci-pin-android-temurin27"]
        workflows = ("pr-full-debug-build.yml", "pr-playstore-debug-build.yml",
                     "android-startup-benchmark-contract.yml", "test-media3-source-patches.yml")
        fetch_commands = []
        for name in workflows:
            workflow = read(".github/workflows/" + name)
            header = workflow.split("permissions:", 1)[0]
            match = re.search(r"(?m)^    branches: \[([^\n]+)\]$", header)
            self.assertIsNotNone(match, name)
            actual = [token.strip().strip("'\"") for token in match[1].split(",")]
            expected = (["enhanced"] if name == workflows[0] else []) + supported
            self.assertEqual(actual, expected, name)
            self.assertNotIn("    paths:", header, name)
            self.assertIn("ref: main-build-testing", workflow)
            self.assertNotIn("pull_request_target:", workflow)
            step = workflow.split("      - name: Fetch PR head for the exact event diff", 1)[1]
            step = step.split("\n      - name:", 1)[0]
            self.assertIn("BASE_SHA: ${{ github.event.pull_request.base.sha }}", step, name)
            self.assertIn("HEAD_SHA: ${{ github.event.pull_request.head.sha }}", step, name)
            command = step.split("        run: |\n", 1)[1].split("\n      #", 1)[0]
            fetch_commands.append("\n".join(line[10:] for line in command.splitlines() if line.startswith("          ")))
        self.assertTrue(all(command == fetch_commands[0] for command in fetch_commands))
        debug = read(".github/workflows/pr-full-debug-build.yml")
        host = debug.split("\n  android-host-regression:\n", 1)[1].split("\n  full-debug-build:", 1)[0]
        self.assertIn("github.event.pull_request.base.ref == 'enhanced' &&", host)
        self.assertNotIn("github.event.pull_request.base.ref != 'main-build-testing'", host)

    def test_fast_ci_contracts_cover_same_stacks_only_when_ci_paths_change(self):
        workflow = read(".github/workflows/pr-validation-contracts.yml")
        header = workflow.split("permissions:", 1)[0]
        push, pull = header.split("  pull_request:\n", 1)
        self.assertIn("branches:\n      - 'ci/**'", push)
        self.assertNotIn("dot/fix-*", push)
        block = pull.split("    paths:\n", 1)[0]
        resources = [line.strip().removeprefix("- ").strip("'\"") for line in block.splitlines()
                     if line.lstrip().startswith("- ")]
        self.assertEqual(resources, ["main-build-testing", "fix/**", "perf/**", "quality/**",
                                     "dot/fix-*", "dot/perf-*", "dot/ci-pin-android-temurin27"])
        self.assertIn("    paths:\n", pull)
        self.assertIn("'.github/workflows/**'", pull)
        self.assertIn("'scripts/tests/test-pr-host-regression-wiring.py'", pull)
        self.assertNotIn("'composeApp/**'", pull)

    def test_missing_stacked_event_base_recovered_without_moving_trusted_checkout(self):
        workflow = read(".github/workflows/pr-full-debug-build.yml")
        step = workflow.split("      - name: Fetch PR head for the exact event diff", 1)[1]
        step = step.split("\n      - name:", 1)[0]
        command = step.split("        run: |\n", 1)[1].split("\n      #", 1)[0]
        command = "\n".join(line[10:] for line in command.splitlines() if line.startswith("          "))
        with tempfile.TemporaryDirectory() as root:
            top = pathlib.Path(root)
            source, remote, trusted = top / "source", top / "remote.git", top / "trusted"
            def git(repo, *args):
                return subprocess.check_output(["git", "-C", str(repo), *args],
                                               stderr=subprocess.STDOUT, text=True).strip()
            subprocess.run(["git", "init", "-b", "main-build-testing", str(source)], check=True, capture_output=True)
            git(source, "config", "user.email", "fixture@example.invalid")
            git(source, "config", "user.name", "Fixture")
            (source / "base.txt").write_text("trusted")
            git(source,"add","."); git(source,"commit","-m","trusted")
            original = git(source,"rev-parse","HEAD")
            git(source,"checkout","-b","dot/fix-parent")
            (source/"parent.txt").write_text("parent")
            git(source,"add","."); git(source,"commit","-m","parent")
            git(source,"checkout","-b","child")
            (source/"child.kt").write_text("child")
            git(source,"add","."); git(source,"commit","-m","child")
            head=git(source,"rev-parse","HEAD")
            git(source,"checkout","dot/fix-parent")
            (source/"parent-only.kt").write_text("new base after child")
            git(source,"add","."); git(source,"commit","-m","new parent")
            base=git(source,"rev-parse","HEAD")
            subprocess.run(["git","clone","--bare",str(source),str(remote)], check=True,capture_output=True)
            git(remote,"config","uploadpack.allowReachableSHA1InWant","true")
            git(remote,"config","uploadpack.allowFilter","true")
            git(remote,"config","pack.allowPackReuse","false")
            git(remote,"update-ref","refs/pull/42/head",head)
            subprocess.run(["git","clone","--filter=blob:none","--single-branch","-b","main-build-testing",remote.as_uri(),str(trusted)],
                           check=True,capture_output=True)
            def exists(sha):
                return subprocess.run(["git","-C",str(trusted),"cat-file","-e",sha+"^{commit}"],
                                      env=dict(os.environ,GIT_NO_LAZY_FETCH="1"),
                                      capture_output=True).returncode == 0
            self.assertFalse(exists(base))
            self.assertFalse(exists(head))
            env = dict(os.environ, PR_NUMBER="42", BASE_SHA=base, HEAD_SHA=head)
            result = subprocess.run(["bash","-c",command],cwd=trusted,env=env,capture_output=True,text=True)
            self.assertEqual(result.returncode,0,result.stdout+result.stderr)
            self.assertTrue(exists(base),result.stdout+result.stderr)
            self.assertTrue(exists(head))
            self.assertEqual(git(trusted,"rev-parse","HEAD"),original)
            self.assertEqual(git(trusted,"diff","--name-only",f"{base}...{head}"),"child.kt")
            # Unavailable exact event object retains the planner's existing
            # fail-open behavior rather than substituting a mutable ref.
            missing="f"*40
            failed = subprocess.run(["bash","-c",command],cwd=trusted,env=dict(env,BASE_SHA=missing),
                                    capture_output=True,text=True)
            self.assertEqual(failed.returncode,0,failed.stdout+failed.stderr)
            self.assertFalse(exists(missing))
            planner=ROOT/"scripts/ci/pr-validation-plan.py"
            plan=subprocess.run([sys.executable,str(planner),"--base-sha",missing,"--head-sha",head],
                                cwd=trusted,capture_output=True,text=True,check=True)
            self.assertEqual(json.loads(plan.stdout)["mode"],"fail-open")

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
        self.assertRegex(contract, r"(?m)^    branches: \[main-build-testing(?:,|\])")
        self.assertNotIn("    paths:", contract.split("jobs:", 1)[0])
        owner = contract.split("\n  host-regression:\n", 1)[1]
        for marker in ("needs.plan.result == 'success'", "github.event.pull_request.draft == false",
                       "needs.plan.outputs.run_host_regression == 'true'",
                       "uses: ./.github/workflows/android-host-regression.yml", "secrets: inherit"):
            self.assertIn(marker, owner)
        job = debug.split("\n  android-host-regression:\n", 1)[1].split("\n  full-debug-build:", 1)[0]
        self.assertRegex(debug, r"(?m)^    branches: \[enhanced, main-build-testing(?:,|\])")
        self.assertIn("github.event_name == 'workflow_dispatch' ||", job)
        self.assertIn("github.event.pull_request.base.ref == 'enhanced' &&", job)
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
        self.assertRegex(contract, r"(?m)^    branches: \[main-build-testing(?:,|\])")
        self.assertNotIn("    paths:", contract.split("jobs:", 1)[0])
        self.assertIn("needs.plan.outputs.run_host_regression == 'true'", contract)
        push = read(".github/workflows/android-startup-profile-benchmark.yml")
        self.assertIn(host_path, push.split("permissions:", 1)[0])
        self.assertIn("needs: [preflight, host-tests]", push)
        self.assertIn("publish_patched_media3_ui: true", push)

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
