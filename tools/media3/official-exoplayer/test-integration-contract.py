"""Guard the complete official-source ExoPlayer consumer graph and transport."""
import os
import pathlib
import re
import subprocess
import tempfile
import unittest
import yaml
import importlib.util

ROOT = pathlib.Path(__file__).resolve().parents[3]
WORKFLOWS = ROOT / ".github/workflows"
MODULE = "androidx/media3/media3-exoplayer/1.11.1"
ACTION = "./.github/actions/prepare-official-exoplayer"
PREPARE = "tools/media3/prepare-patched-exoplayer-for-app-build.sh"
NOTICE = "tools/media3/official-exoplayer/verify-apk-notices.sh"


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")


def workflow_run_scripts(text):
    """Count commands in actual shell steps, never trigger filters or comments."""
    def flatten(steps):
        for step in steps:
            if "parallel" in step:
                yield from flatten(step["parallel"])
            elif isinstance(step.get("run"), str):
                yield step["run"]
    workflow = yaml.safe_load(text)
    for job in workflow["jobs"].values():
        yield from flatten(job.get("steps", []))


class IntegrationContract(unittest.TestCase):
    def test_exact_repository_scope(self):
        settings = read("settings.gradle.kts")
        self.assertIn("exclusiveContent {", settings)
        self.assertIn('settingsDir.resolve("tools/media3/repository")', settings)
        modules = re.findall(r'includeModule\("([^"]+)", "([^"]+)"\)', settings)
        self.assertCountEqual(
            [("androidx.media3", "media3-ui"), ("androidx.media3", "media3-exoplayer")],
            modules,
        )
        self.assertIn('androidx-media3 = "1.11.1"', read("gradle/libs.versions.toml"))
        self.assertIn("implementation(libs.androidx.media3.exoplayer)", read("composeApp/build.gradle.kts"))

    def test_all_consumers_and_local_paths(self):
        first_build = {
            "android-host-regression.yml": ":composeApp:testAndroidHostTest",
            "pr-full-debug-build.yml": ":androidApp:assembleFullDebug",
            "pr-playstore-debug-build.yml": ":androidApp:assemblePlaystoreDebug",
            "android-startup-profile-benchmark-ci.yml": ":composeApp:testAndroidHostTest",
            "android-startup-profile-benchmark.yml": "uses: ./.github/actions/android-java27",
            "build-media3-custom-aars.yml": ":androidApp:assembleFullDebug",
            "mobile-release.yml": ":androidApp:assembleFullRelease",
        }
        notice_counts = {
            "pr-playstore-debug-build.yml": 1,
            "android-startup-profile-benchmark-ci.yml": 1,
            "android-startup-profile-benchmark.yml": 1,
            "build-media3-custom-aars.yml": 1,
            "mobile-release.yml": 1,
        }
        for name, consumer in first_build.items():
            text = (WORKFLOWS / name).read_text()
            if name == "pr-full-debug-build.yml":
                # The split profile job has its own checkout/repository and
                # must prepare the same official artifact before compiling.
                jobs = yaml.safe_load(text)["jobs"]
                expected = {
                    "full-debug-build": (consumer, 4),
                    "split-profile-build": (":baselineProfile:assembleFullBenchmarkRelease", 2),
                }
                self.assertEqual(2, text.count(ACTION), name)
                for job_id, job in jobs.items():
                    steps = job.get("steps", [])
                    prepare = [i for i, step in enumerate(steps) if step.get("uses") == ACTION]
                    if job_id not in expected:
                        self.assertEqual([], prepare, job_id)
                        continue
                    first_consumer, expected_notices = expected[job_id]
                    builds = [i for i, step in enumerate(steps)
                              if first_consumer in step.get("run", "")]
                    self.assertEqual(1, len(prepare), job_id)
                    self.assertTrue(builds, job_id)
                    self.assertLess(prepare[0], min(builds), job_id)
                    self.assertEqual(expected_notices,
                                     sum(step.get("run", "").count(NOTICE) for step in steps),
                                     job_id)
                self.assertTrue(expected.keys() <= jobs.keys(), name)
                self.assertEqual(sum(count for _, count in expected.values()),
                                 sum(run.count(NOTICE) for run in workflow_run_scripts(text)), name)
            else:
                self.assertEqual(1, text.count(ACTION), name)
                self.assertLess(text.index(ACTION), text.index(consumer), name)
                if name in notice_counts:
                    self.assertEqual(notice_counts[name], sum(run.count(NOTICE) for run in workflow_run_scripts(text)), name)
        for path in ("README.md", "docs/engineering/android-build-workflow-runbook-2026-11-26.md"):
            self.assertIn(PREPARE, read(path))
        for path in ("scripts/run-mobile.sh", "scripts/run-android-startup-profile-benchmark.sh"):
            text = read(path)
            self.assertIn(PREPARE, text)
            self.assertIn("--verify-only", text)
            self.assertIn(NOTICE, text)
        self.assertNotIn(PREPARE, read("scripts/nuvio-phone-benchmark.sh"))

    def test_transport_producer_and_fallback_order(self):
        host = (WORKFLOWS / "android-host-regression.yml").read_text()
        self.assertIn("publish_cache: ${{ inputs.publish_patched_media3_ui && 'true' || 'false' }}", host)
        start = host.index("      - name: Verify official ExoPlayer publication for benchmark transport")
        end = host.index("      - name: Create Android host diagnostic checksums", start)
        producer = host[start:end]
        for marker in ("github.ref == 'refs/heads/main-build-testing'",
                       "inputs.publish_patched_media3_ui",
                       "success()", "nuvio-official-exoplayer-1.11.1", "--verify-only"):
            self.assertIn(marker, producer)
        self.assertIn("retention-days: 1", producer)
        matrix = (WORKFLOWS / "android-startup-profile-benchmark.yml").read_text()
        self.assertIn("name: nuvio-official-exoplayer-1.11.1", matrix)
        self.assertIn("steps.official-exoplayer-transport.outputs.prepared != 'true'", matrix)
        self.assertIn("setup_source_toolchain: 'true'", matrix)
        positions = [matrix.index(marker) for marker in (
            "id: download-official-exoplayer",
            "--admit-transport", ACTION,
            "--verify-only",
            "uses: ./.github/actions/android-java27",
        )]
        self.assertEqual(sorted(positions), positions)

    def test_transport_admission_runs_for_success_or_partial_but_not_missing(self):
        workflow = yaml.safe_load((WORKFLOWS / "android-startup-profile-benchmark.yml").read_text())
        step = next(s for s in workflow["jobs"]["build"]["steps"] if s.get("id") == "official-exoplayer-transport")
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            prepare = root / PREPARE
            prepare.parent.mkdir(parents=True)
            prepare.write_text('#!/bin/bash\nset -eu\n[[ "$1" == --admit-transport ]]\n'
                               'printf "%s\\n" "$2" > "$RUNNER_TEMP/admit-called"\n'
                               '[[ "$ADMIT_VALID" == true ]]\n')
            for mode, outcome, expected, admitted in (
                ("missing", "failure", 0, False),
                ("empty", "failure", 0, False),
                ("partial", "failure", 1, True),
                ("success-empty", "success", 1, True),
                ("symlink", "failure", 1, True),
                ("success-valid", "success", 0, True),
            ):
                case = root / mode
                case.mkdir()
                transport = case / "official-exoplayer-transport"
                if mode in ("empty", "partial", "success-empty", "success-valid"):
                    (transport / MODULE).mkdir(parents=True)
                if mode in ("partial", "success-valid"):
                    (transport / MODULE / "partial.aar").write_bytes(b"fixture")
                if mode == "symlink":
                    transport.symlink_to(case / "absent", target_is_directory=True)
                output = case / "output"
                output.touch()
                env = dict(os.environ, RUNNER_TEMP=str(case), GITHUB_OUTPUT=str(output),
                           DOWNLOAD_OUTCOME=outcome, ADMIT_VALID="true" if mode == "success-valid" else "false")
                proc = subprocess.run(["bash", "-c", step["run"]], cwd=root, env=env)
                self.assertEqual(expected, proc.returncode, mode)
                self.assertEqual(admitted, (case / "admit-called").exists(), mode)
                self.assertEqual(mode == "success-valid", "prepared=true" in output.read_text(), mode)

    def test_release_and_legacy_source_preparation_never_inherit_app_secrets(self):
        release = yaml.safe_load((WORKFLOWS / "mobile-release.yml").read_text())
        android = release["jobs"]["android"]
        self.assertNotIn("RELEASE_PROPERTIES_BASE64", android.get("env", {}))
        self.assertNotIn("RELEASE_KEYSTORE_BASE64", android.get("env", {}))
        self.assertEqual(False, next(s for s in android["steps"] if s.get("uses") == "actions/checkout@v7")["with"]["persist-credentials"])
        for job in ("prepare", "android", "ios"):
            value = release["jobs"][job]
            self.assertFalse({"RELEASE_PROPERTIES_BASE64", "RELEASE_KEYSTORE_BASE64"} & set(value.get("env", {})))
        secret_steps = [s for s in android["steps"] if
                        {"RELEASE_PROPERTIES_BASE64", "RELEASE_KEYSTORE_BASE64"} & set(s.get("env", {}))]
        self.assertEqual(["Configure release properties"], [s["name"] for s in secret_steps])
        legacy = yaml.safe_load((WORKFLOWS / "android-startup-profile-benchmark-ci.yml").read_text())["jobs"]["build"]
        self.assertNotIn("LOCAL_PROPERTIES_BASE64", legacy.get("env", {}))
        self.assertEqual(["Prepare runtime properties"], [s["name"] for s in legacy["steps"]
                         if "LOCAL_PROPERTIES_BASE64" in s.get("env", {})])
        for job in (android, legacy):
            steps = job["steps"]
            prepare_index = next(i for i, s in enumerate(steps) if s.get("uses") == ACTION)
            configure_index = next(i for i, s in enumerate(steps) if s.get("name") in ("Configure release properties", "Prepare runtime properties"))
            self.assertLess(prepare_index, configure_index)

    def test_every_official_input_has_independent_qualification_and_precise_routes(self):
        path = ROOT / "scripts/ci/pr-validation-plan.py"
        spec = importlib.util.spec_from_file_location("planner", path)
        planner = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(planner)
        qual = (WORKFLOWS / "qualify-official-exoplayer-runtime.yml").read_text()
        for source in planner.OFFICIAL_EXOPLAYER_INPUTS | planner.OFFICIAL_EXOPLAYER_SHARED_INPUTS:
            if source.startswith(".github/actions/prepare-official-exoplayer/"):
                self.assertIn("'.github/actions/prepare-official-exoplayer/**'", qual)
            else:
                self.assertIn("'" + source + "'", qual)
        for name in ("android-startup-profile-benchmark.yml", "android-startup-profile-benchmark-ci.yml"):
            text = (WORKFLOWS / name).read_text()
            for source in (
                "tools/media3/official-exoplayer/LICENSE",
                "tools/media3/official-exoplayer/NOTICE.md",
                "tools/media3/official-exoplayer/verify-apk-notices.sh",
                "tools/media3/official-exoplayer/0031-exoplayer-progressive-retry-position.patch",
                "tools/media3/official-exoplayer/0032-exoplayer-modification-notices.patch",
                *planner.OFFICIAL_EXOPLAYER_SHARED_INPUTS,
            ):
                self.assertIn("'" + source + "'", text)

    def test_production_qualification_uses_no_research_artifact_or_override(self):
        source = (WORKFLOWS / "qualify-official-exoplayer-runtime.yml").read_text()
        for required in ("git rev-parse HEAD^1", "git rev-parse HEAD^2", "--qualify-source",
                         "--admit-transport", "verifyOfficialExoplayerRuntime",
                         "assembleFullBenchmarkRelease", "assemblePlaystoreBenchmarkRelease",
                         "debug benchmarkRelease nonMinifiedRelease release",
                         "apksigner verify", "verify-apk-16k.sh", NOTICE, "baseline.prof"):
            self.assertIn(required, source)
        for forbidden in ("secrets.", "nuvioResearchOfficialExoplayerRepo", "actions/download-artifact",
                          "workflow_dispatch:", "contents: write"):
            self.assertNotIn(forbidden, source)
        self.assertIn("paths:", source)
        self.assertIn("'settings.gradle.kts'", source)
        for name in ("android-startup-profile-benchmark.yml", "android-startup-profile-benchmark-ci.yml"):
            self.assertIn("'tools/media3/official-exoplayer/publication.sha256'", (WORKFLOWS / name).read_text())


if __name__ == "__main__":
    unittest.main()
