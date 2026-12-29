#!/usr/bin/env python3
"""Route exact test-only integration pushes without publishing a new APK."""
import argparse
import datetime
import json
import os
import pathlib
import re
import subprocess
import tempfile
import unittest
import urllib.error
import urllib.parse
import urllib.request

TEST_ONLY_PATHS = frozenset({
    b"scripts/tests/test-nuvio-phone-benchmark.sh",
    b"scripts/tests/test-android-startup-readiness.sh",
    b"scripts/tests/test-android-startup-metric-contract.sh",
    b"scripts/tests/test-android-startup-device-preflight.sh",
    b"scripts/tests/test-android-baseline-profile.sh",
    b"scripts/tests/test-android-benchmark-run-directory.sh",
})


# The reusable fresh host job executes the default Android host source set
# and consumes the failure-baseline data. Keep Full-only tests, arbitrary
# resources, scripts, build logic, additions and deletions outside this route.
HOST_BASELINE_PATH = b"scripts/tests/known-host-test-failures.txt"
HOST_KOTLIN_PATH = re.compile(rb"composeApp/src/androidHostTest/kotlin/(?:[A-Za-z0-9_]+/)*[A-Za-z0-9_]+\.kt")

RAW_MODIFICATION = re.compile(rb":(100644|100755) (100644|100755) ([0-9a-f]{40}) ([0-9a-f]{40}) M")
SHA = re.compile(r"[0-9a-f]{40}")
MAX_DIFF_BYTES = 1024 * 1024
MAX_API_BYTES = 4 * 1024 * 1024
BUNDLE_JOB = "Assemble phone-ready benchmark bundle"
HOST_JOB = "Run Android host regression suite / Android host regression suite"
MEDIA3_PRODUCER_JOB = "Prepare patched Media3 UI 1.11.1 for APK matrix"
REQUIRED_BUNDLE_JOBS = frozenset({
    "Validate scripts and create shared signing key",
    HOST_JOB,
    MEDIA3_PRODUCER_JOB,
    "Build full profile-capture APK pair",
    "Build Play Store profile-capture APK pair",
    "Build full R8 benchmark APK pair",
    "Build Play Store R8 benchmark APK pair",
    BUNDLE_JOB,
})


def classify_raw_diff(raw):
    """True only for a nonempty exact set of normal test-file content edits."""
    if not raw or len(raw) > MAX_DIFF_BYTES or not raw.endswith(b"\0"):
        return False
    fields = raw[:-1].split(b"\0")
    if len(fields) % 2:
        return False
    seen = set()
    for header, path in zip(fields[::2], fields[1::2]):
        match = RAW_MODIFICATION.fullmatch(header)
        if match is None or match[1] != match[2] or match[3] == match[4] or path in seen:
            return False
        host_only = (match[1] == b"100644" and
                     (path == HOST_BASELINE_PATH or HOST_KOTLIN_PATH.fullmatch(path) is not None))
        if path not in TEST_ONLY_PATHS and not host_only:
            return False
        seen.add(path)
    return bool(seen)


def git(repo, *args, timeout=30):
    try:
        process = subprocess.run(
            ["git", *args], cwd=repo, stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL, check=False, timeout=timeout,
        )
        return process.stdout if process.returncode == 0 else None
    except (OSError, subprocess.TimeoutExpired):
        return None


def valid_run_identity(run, before):
    return (isinstance(run, dict) and type(run.get("id")) is int and run["id"] > 0
            and run.get("head_sha") == before and run.get("head_branch") == "main-build-testing"
            and run.get("event") == "push" and run.get("status") == "completed"
            and run.get("conclusion") == "success")


STORE_BUNDLE_JOBS = frozenset({"Build Play Store profile-capture APK pair",
                               "Build Play Store R8 benchmark APK pair"})


def valid_bundle_run(run, jobs, artifacts, before):
    if not valid_run_identity(run, before) or not isinstance(jobs, list) or not isinstance(artifacts, list):
        return False
    # Backward-compatible predecessor proof: old builds had a separate native
    # producer; newer builds publish the exact public AAR from the fresh host gate.
    separate_media3 = any(isinstance(job, dict) and job.get("name") == MEDIA3_PRODUCER_JOB for job in jobs)
    required_jobs = REQUIRED_BUNDLE_JOBS if separate_media3 else REQUIRED_BUNDLE_JOBS - {MEDIA3_PRODUCER_JOB}
    # Full-scoped routine push artifacts are distinct from legacy four-leg
    # bundles and from any manually dispatched Store/both bundle.
    full_name = f"nuvio-android-startup-profile-full-{before}"
    legacy_name = f"nuvio-android-startup-profile-{before}"
    recognized_names = {legacy_name, full_name,
                        f"nuvio-android-startup-profile-playstore-{before}",
                        f"nuvio-android-startup-profile-both-{before}"}
    names = [artifact.get("name") for artifact in artifacts if isinstance(artifact, dict)
             and isinstance(artifact.get("name"), str) and artifact.get("name") in recognized_names]
    if len(names) != 1 or names[0] not in {legacy_name, full_name}:
        return False
    expected_name = legacy_name
    if names[0] == full_name:
        if separate_media3:
            return False  # New Full bundles always use the current host producer.
        expected_name = full_name
        required_jobs = required_jobs - STORE_BUNDLE_JOBS
    for name in required_jobs:
        matched = [j for j in jobs if isinstance(j, dict) and j.get("name") == name]
        if len(matched) != 1:
            return False
        j = matched[0]
        if j.get("status") != "completed" or j.get("conclusion") != "success" or j.get("head_sha") != before:
            return False
        if expected_name == full_name and name == "Validate scripts and create shared signing key":
            steps = j.get("steps")
            if not isinstance(steps, list):
                return False
            matched = [step for step in steps if isinstance(step, dict) and
                       step.get("name") == "Select benchmark distribution scope"]
            if len(matched) != 1 or matched[0].get("conclusion") != "success":
                return False
        if not separate_media3 and (name == HOST_JOB or name.startswith("Build ")):
            if name == HOST_JOB:
                required_steps = ("Enforce no new Android host regression failures",
                                  "Verify patched Media3 UI AAR for benchmark publication",
                                  "Upload patched Media3 UI AAR")
            else:
                required_steps = ("Verify patched Media3 UI AAR before Gradle resolution",)
            steps = j.get("steps")
            if not isinstance(steps, list):
                return False
            for step_name in required_steps:
                matches = [step for step in steps if isinstance(step, dict) and step.get("name") == step_name]
                if len(matches) != 1 or matches[0].get("conclusion") != "success":
                    return False
        if name == BUNDLE_JOB:
            steps = j.get("steps")
            if not isinstance(steps, list) or not any(
                isinstance(step, dict) and step.get("name") == "Upload phone-ready benchmark APK bundle"
                and step.get("conclusion") == "success" for step in steps
            ):
                return False
    # Require a usable predecessor artifact, not merely an old successful
    # workflow whose bundle has expired. Leave margin for the fresh host gate.
    min_expiry = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(hours=1)
    for artifact in artifacts:
        if (not isinstance(artifact, dict) or artifact.get("name") != expected_name
                or artifact.get("expired") is not False
                or type(artifact.get("size_in_bytes")) is not int
                or artifact["size_in_bytes"] <= 0):
            continue
        if expected_name == full_name:
            repository = run.get("repository")
            head_repository = run.get("head_repository")
            linked = artifact.get("workflow_run")
            digest = artifact.get("digest")
            if (not isinstance(repository, dict) or not isinstance(head_repository, dict)
                    or type(repository.get("id")) is not int or repository["id"] <= 0
                    or head_repository.get("id") != repository["id"]
                    or not isinstance(linked, dict) or linked.get("id") != run["id"]
                    or linked.get("repository_id") != repository["id"]
                    or linked.get("head_repository_id") != repository["id"]
                    or linked.get("head_branch") != "main-build-testing" or linked.get("head_sha") != before
                    or not isinstance(digest, str) or re.fullmatch(r"sha256:[0-9a-f]{64}", digest) is None):
                continue
        try:
            expiry = datetime.datetime.fromisoformat(artifact["expires_at"])
        except (KeyError, TypeError, ValueError):
            continue
        if expiry.tzinfo is not None and expiry > min_expiry:
            return True
    return False


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def github_get(path, token):
    # Fixed official GitHub host, read-only job token, no arbitrary redirects.
    req = urllib.request.Request("https://api.github.com" + path, headers={
        "Accept": "application/vnd.github+json",
        "Authorization": "Bearer " + token,
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "nuvio-benchmark-push-plan",
    })
    try:
        with urllib.request.build_opener(NoRedirect()).open(req, timeout=15) as response:
            data = response.read(MAX_API_BYTES + 1)
        if len(data) > MAX_API_BYTES:
            return None
        return json.loads(data)
    except (OSError, ValueError, urllib.error.URLError):
        return None


def previous_verified_bundle(repo_slug, before, token, get_json=github_get):
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo_slug) or not token or not SHA.fullmatch(before):
        return None
    prefix = f"/repos/{repo_slug}/actions"
    query = urllib.parse.urlencode({"head_sha": before, "event": "push", "status": "success", "per_page": 10})
    response = get_json(f"{prefix}/workflows/android-startup-profile-benchmark.yml/runs?{query}", token)
    runs = response.get("workflow_runs", []) if isinstance(response, dict) else []
    if not isinstance(runs, list):
        return None
    for run in runs[:3]:
        if not valid_run_identity(run, before):
            continue
        run_id = run["id"]
        jobs = get_json(f"{prefix}/runs/{run_id}/jobs?per_page=100", token)
        artifacts = get_json(f"{prefix}/runs/{run_id}/artifacts?per_page=100", token)
        if (isinstance(jobs, dict) and isinstance(artifacts, dict)
                and valid_bundle_run(run, jobs.get("jobs"), artifacts.get("artifacts"), before)):
            return run_id
    return None


def plan_push(repo, before, head, event, ref, fetch_missing=True, forced=False, prior_bundle=None):
    """Return whether APK generation is required; any uncertainty is broad."""
    if event != "push" or ref != "refs/heads/main-build-testing" or forced:
        return True
    if not SHA.fullmatch(before) or not SHA.fullmatch(head) or before == "0" * 40:
        return True
    observed = git(repo, "rev-parse", "HEAD")
    if observed is None or observed.strip() != head.encode("ascii"):
        return True
    if git(repo, "cat-file", "-e", before + "^{commit}") is None:
        if not fetch_missing:
            return True
        # The push event supplies the exact old tip. Fetch only it if checkout
        # did not include it; no path/diff heuristic can substitute a missing base.
        if git(repo, "fetch", "--filter=blob:none", "--depth=1", "--no-tags",
               "origin", before, timeout=90) is None:
            return True
        if git(repo, "cat-file", "-e", before + "^{commit}") is None:
            return True
    raw = git(repo, "diff", "--raw", "-z", "--no-renames", "--no-abbrev", before, head, "--")
    # A test-only push can cancel a preceding APK build. Never skip that
    # unfinished validation: exact source paths alone are insufficient.
    if not classify_raw_diff(raw) or prior_bundle is None:
        return True
    return not bool(prior_bundle(before))


def raw_record(path, status=b"M", old_mode=b"100644", new_mode=b"100644"):
    return b":" + old_mode + b" " + new_mode + b" " + b"a" * 40 + b" " + b"b" * 40 + b" " + status + b"\0" + path + b"\0"


class Tests(unittest.TestCase):
    def test_exact_modified_preflight_fixtures_only(self):
        paths = sorted(TEST_ONLY_PATHS)
        self.assertTrue(classify_raw_diff(raw_record(paths[0]) + raw_record(paths[1])))

    def test_existing_default_host_test_and_baseline_content_edits_are_test_only(self):
        host = raw_record(b"composeApp/src/androidHostTest/kotlin/com/nuvio/app/HomeTest.kt")
        baseline = raw_record(b"scripts/tests/known-host-test-failures.txt")
        self.assertTrue(classify_raw_diff(host))
        self.assertTrue(classify_raw_diff(baseline))
        self.assertTrue(classify_raw_diff(host + baseline + raw_record(sorted(TEST_ONLY_PATHS)[0])))

    def test_host_scope_exclusions_fail_open(self):
        host = b"composeApp/src/androidHostTest/kotlin/com/nuvio/app/HomeTest.kt"
        for raw in (
            raw_record(host, b"A"), raw_record(host, b"D"), raw_record(host, b"R100"),
            raw_record(host, old_mode=b"120000", new_mode=b"120000"),
            raw_record(host, old_mode=b"100755", new_mode=b"100755"),
            raw_record(b"composeApp/src/androidFullHostTest/kotlin/HomeTest.kt"),
            raw_record(b"composeApp/src/androidHostTest/resources/file.json"),
            raw_record(b"composeApp/src/androidHostTest/kotlin/../androidMain/App.kt"),
            raw_record(b"composeApp/src/androidHostTest/kotlin/HomeTest.kts"),
            raw_record(host) + raw_record(b"composeApp/build.gradle.kts"),
            raw_record(host) + raw_record(b"composeApp/src/androidMain/kotlin/App.kt"),
        ):
            with self.subTest(raw=raw):
                self.assertFalse(classify_raw_diff(raw))

    def test_unknown_mixed_empty_rename_mode_and_malformed_diffs_fail_open(self):
        known = raw_record(sorted(TEST_ONLY_PATHS)[0])
        for raw in (
            b"", known + raw_record(b"composeApp/src/commonMain/kotlin/App.kt"),
            raw_record(b"scripts/tests/unknown.sh"), raw_record(b"scripts/nuvio-phone-benchmark.sh"),
            raw_record(b"scripts/tests/test-android-benchmark-bundle-assembly.sh"),
            raw_record(sorted(TEST_ONLY_PATHS)[0], b"A"),
            raw_record(sorted(TEST_ONLY_PATHS)[0], b"D"),
            raw_record(sorted(TEST_ONLY_PATHS)[0], b"R100"),
            raw_record(sorted(TEST_ONLY_PATHS)[0], new_mode=b"100755"),
            known[:-1], known + known, b"garbage\x00",
        ):
            with self.subTest(raw=raw):
                self.assertFalse(classify_raw_diff(raw))

    def test_prior_bundle_must_have_exact_successful_required_jobs_and_live_artifact(self):
        before = "a" * 40
        run = {"id": 123, "head_sha": before, "head_branch": "main-build-testing",
               "event": "push", "status": "completed", "conclusion": "success"}
        jobs = [{"name": name, "head_sha": before, "status": "completed", "conclusion": "success"}
                for name in REQUIRED_BUNDLE_JOBS]
        jobs[[j["name"] for j in jobs].index(BUNDLE_JOB)]["steps"] = [
            {"name": "Upload phone-ready benchmark APK bundle", "conclusion": "success"}]
        expiry = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(days=1)
        artifacts = [{"name": f"nuvio-android-startup-profile-{before}", "expired": False,
                      "size_in_bytes": 100, "expires_at": expiry.isoformat()}]
        self.assertTrue(valid_bundle_run(run, jobs, artifacts, before))
        for key, value in (("conclusion", "cancelled"), ("head_sha", "b" * 40),
                           ("event", "workflow_dispatch"), ("head_branch", "other")):
            with self.subTest(key=key):
                self.assertFalse(valid_bundle_run({**run, key: value}, jobs, artifacts, before))
        self.assertFalse(valid_bundle_run(run, jobs[:-1], artifacts, before))
        malformed_jobs = [dict(job) for job in jobs]
        next(job for job in malformed_jobs if job["name"] == BUNDLE_JOB)["steps"] = 1
        self.assertFalse(valid_bundle_run(run, malformed_jobs, artifacts, before))
        broken_jobs = [dict(job) for job in jobs]
        broken_jobs[0]["conclusion"] = "skipped"
        self.assertFalse(valid_bundle_run(run, broken_jobs, artifacts, before))
        self.assertFalse(valid_bundle_run(run, jobs, [{**artifacts[0], "expired": True}], before))
        self.assertFalse(valid_bundle_run(run, jobs, [], before))
        self.assertFalse(valid_bundle_run(run, jobs, [{"name": "other", "expired": False}], before))
        soon = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(minutes=5)
        self.assertFalse(valid_bundle_run(run, jobs, [{**artifacts[0], "expires_at": soon.isoformat()}], before))
        calls = []
        def fixture_get(path, token):
            calls.append(path)
            if "/workflows/" in path:
                return {"workflow_runs": [run]}
            if path.endswith("/jobs?per_page=100"):
                return {"jobs": jobs}
            return {"artifacts": artifacts}
        self.assertEqual(previous_verified_bundle("owner/repo", before, "synthetic-token", fixture_get), 123)
        self.assertIn(f"head_sha={before}", calls[0])
        self.assertEqual(len(calls), 3)
        self.assertIsNone(previous_verified_bundle("https://invalid", before, "synthetic-token", fixture_get))
        self.assertEqual(len(calls), 3)

    def test_host_produced_bundle_requires_exact_producer_and_consumer_steps(self):
        before = "a" * 40
        run = {"id": 123, "head_sha": before, "head_branch": "main-build-testing",
               "event": "push", "status": "completed", "conclusion": "success"}
        jobs = [{"name": name, "head_sha": before, "status": "completed", "conclusion": "success", "steps": []}
                for name in REQUIRED_BUNDLE_JOBS - {MEDIA3_PRODUCER_JOB}]
        host_steps = ("Enforce no new Android host regression failures",
                      "Verify patched Media3 UI AAR for benchmark publication",
                      "Upload patched Media3 UI AAR")
        for job in jobs:
            names = (host_steps if job["name"] == HOST_JOB else
                     ("Verify patched Media3 UI AAR before Gradle resolution",) if job["name"].startswith("Build ") else
                     ("Upload phone-ready benchmark APK bundle",) if job["name"] == BUNDLE_JOB else ())
            job["steps"] = [{"name": name, "conclusion": "success"} for name in names]
        expiry = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(days=1)
        artifacts = [{"name": f"nuvio-android-startup-profile-{before}", "expired": False,
                      "size_in_bytes": 100, "expires_at": expiry.isoformat()}]
        self.assertTrue(valid_bundle_run(run, jobs, artifacts, before))
        for job in jobs:
            for step in job["steps"]:
                with self.subTest(job=job["name"], step=step["name"]):
                    step["conclusion"] = "skipped"
                    self.assertFalse(valid_bundle_run(run, jobs, artifacts, before))
                    step["conclusion"] = "success"
        for job in jobs:
            if job["name"] == HOST_JOB:
                job["steps"].append(job["steps"][0])
                self.assertFalse(valid_bundle_run(run, jobs, artifacts, before))
                job["steps"].pop()
        self.assertFalse(valid_bundle_run(run, [job for job in jobs if job["name"] != HOST_JOB], artifacts, before))

    def test_full_only_bundle_proof_never_mistakes_store_or_manual_for_routine(self):
        before = "a" * 40
        run = {"id": 123, "head_sha": before, "head_branch": "main-build-testing",
               "event": "push", "status": "completed", "conclusion": "success",
               "repository": {"id": 456}, "head_repository": {"id": 456}}
        jobs = [{"name": name, "head_sha": before, "status": "completed", "conclusion": "success", "steps": []}
                for name in REQUIRED_BUNDLE_JOBS - {MEDIA3_PRODUCER_JOB} - STORE_BUNDLE_JOBS]
        for job in jobs:
            name = job["name"]
            steps = (("Enforce no new Android host regression failures", "Verify patched Media3 UI AAR for benchmark publication",
                      "Upload patched Media3 UI AAR") if name == HOST_JOB else
                     ("Verify patched Media3 UI AAR before Gradle resolution",) if name.startswith("Build ") else
                     ("Upload phone-ready benchmark APK bundle",) if name == BUNDLE_JOB else
                     ("Select benchmark distribution scope",))
            job["steps"] = [{"name": step, "conclusion": "success"} for step in steps]
        expiry = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(days=1)
        artifact = {"name": f"nuvio-android-startup-profile-full-{before}", "expired": False,
                    "size_in_bytes": 100, "expires_at": expiry.isoformat(),
                    "digest": "sha256:" + "b" * 64,
                    "workflow_run": {"id": 123, "repository_id": 456, "head_repository_id": 456,
                                     "head_branch": "main-build-testing", "head_sha": before}}
        self.assertTrue(valid_bundle_run(run, jobs, [artifact], before))
        self.assertFalse(valid_bundle_run(run, jobs, [artifact, artifact], before))
        for suffix in ("", "playstore-", "both-"):
            self.assertFalse(valid_bundle_run(run, jobs, [artifact, {**artifact, "name": f"nuvio-android-startup-profile-{suffix}{before}"}], before))
        self.assertFalse(valid_bundle_run(run, jobs + [{"name": MEDIA3_PRODUCER_JOB}], [artifact], before))
        for field in ("id", "repository_id", "head_repository_id", "head_branch", "head_sha"):
            self.assertFalse(valid_bundle_run(run, jobs, [{**artifact, "workflow_run": {**artifact["workflow_run"], field: "wrong"}}], before))
        self.assertFalse(valid_bundle_run(run, jobs, [{**artifact, "digest": ""}], before))
        for job in jobs:
            self.assertFalse(valid_bundle_run(run, [j for j in jobs if j != job], [artifact], before))
        for scope in ("", "playstore-", "both-"):
            self.assertFalse(valid_bundle_run(run, jobs, [{**artifact, "name": f"nuvio-android-startup-profile-{scope}{before}"}], before))
        self.assertFalse(valid_bundle_run({**run, "event": "workflow_dispatch"}, jobs, [artifact], before))
        self.assertFalse(valid_bundle_run(run, jobs, [{**artifact, "expired": True}], before))

    def test_workflow_routes_only_packaging_and_preserves_every_preflight_and_host_gate(self):
        path = pathlib.Path(__file__).resolve().parents[2] / ".github/workflows/android-startup-profile-benchmark.yml"
        workflow = path.read_text(encoding="utf-8")
        preflight = workflow.split("\n  preflight:\n", 1)[1].split("\n  host-tests:\n", 1)[0]
        self.assertIn("apk_required: ${{ steps.apk-plan.outputs.apk_required }}", preflight)
        self.assertIn("id: apk-plan", preflight)
        self.assertIn("actions: read", preflight)
        self.assertIn("BENCHMARK_READ_TOKEN: ${{ github.token }}", preflight)
        self.assertIn("steps.apk-plan.outputs.previous_bundle_run_id", preflight)
        for fixture in TEST_ONLY_PATHS:
            self.assertIn(fixture.decode(), preflight)
        self.assertEqual(preflight.count("if: steps.apk-plan.outputs.apk_required != 'false'"), 2)
        host = workflow.split("\n  host-tests:\n", 1)[1].split("\n  build:\n", 1)[0]
        self.assertIn("uses: ./.github/workflows/android-host-regression.yml", host)
        self.assertIn("if: github.ref == 'refs/heads/main-build-testing'", host)
        self.assertNotIn("apk_required", host)
        self.assertIn("publish_patched_media3_ui: true", host)
        self.assertNotIn("\n  patched-media3-ui:", workflow)
        host_workflow = path.with_name("android-host-regression.yml").read_text(encoding="utf-8")
        self.assertIn("./gradlew :composeApp:testAndroidHostTest", host_workflow)
        self.assertIn("python3 scripts/tests/check-host-test-baseline.py", host_workflow)
        checker = (path.parents[2] / "scripts/tests/check-host-test-baseline.py").read_text(encoding="utf-8")
        self.assertIn("known-host-test-failures.txt", checker)
        for job in ("build", "bundle"):
            block = workflow.split(f"\n  {job}:\n", 1)[1].split("\n    steps:", 1)[0]
            self.assertIn("if: needs.preflight.outputs.apk_required != 'false'", block)
        self.assertIn("needs: [preflight, host-tests]", workflow)
        self.assertLess(host_workflow.index("Enforce no new Android host regression failures"), host_workflow.index("Upload patched Media3 UI AAR"))
        self.assertIn("needs: [preflight, build]", workflow)

    def test_actual_git_diff_and_exact_checkout_identity(self):
        with tempfile.TemporaryDirectory() as t:
            repo = pathlib.Path(t)
            def git(*args):
                return subprocess.check_output(["git", *args], cwd=repo, stderr=subprocess.DEVNULL).decode().strip()
            git("init", "-q")
            git("config", "user.email", "fixture@example.invalid")
            git("config", "user.name", "Synthetic Fixture")
            fixture = repo / sorted(TEST_ONLY_PATHS)[0].decode()
            fixture.parent.mkdir(parents=True)
            fixture.write_text("before")
            host = repo / "composeApp/src/androidHostTest/kotlin/com/nuvio/HomeTest.kt"
            host.parent.mkdir(parents=True)
            host.write_text("before")
            baseline = repo / HOST_BASELINE_PATH.decode()
            baseline.write_text("before")
            app = repo / "App.kt"
            app.write_text("before")
            git("add", ".")
            git("commit", "-qm", "base")
            before = git("rev-parse", "HEAD")
            fixture.write_text("after")
            host.write_text("after")
            baseline.write_text("after")
            git("add", ".")
            git("commit", "-qm", "test-only")
            head = git("rev-parse", "HEAD")
            self.assertTrue(plan_push(repo, before, head, "push", "refs/heads/main-build-testing", False))
            self.assertTrue(plan_push(repo, before, head, "push", "refs/heads/main-build-testing", False,
                                      prior_bundle=lambda sha: None))
            self.assertFalse(plan_push(repo, before, head, "push", "refs/heads/main-build-testing", False,
                                       prior_bundle=lambda sha: 123 if sha == before else None))
            self.assertTrue(plan_push(repo, before, head, "pull_request", "refs/heads/main-build-testing", False))
            self.assertTrue(plan_push(repo, before, head, "push", "refs/heads/another", False))
            self.assertTrue(plan_push(repo, before, head, "push", "refs/heads/main-build-testing", False, True))
            self.assertTrue(plan_push(repo, "0" * 40, head, "push", "refs/heads/main-build-testing", False))
            self.assertTrue(plan_push(repo, "a" * 40, head, "push", "refs/heads/main-build-testing", False))
            self.assertTrue(plan_push(repo, head, before, "push", "refs/heads/main-build-testing", False))
            app.write_text("after")
            git("add", ".")
            git("commit", "-qm", "mixed")
            self.assertTrue(plan_push(repo, before, git("rev-parse", "HEAD"), "push", "refs/heads/main-build-testing", False,
                                      prior_bundle=lambda sha: 123 if sha == before else None))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--before", default="")
    parser.add_argument("--head", default="")
    parser.add_argument("--event", default="")
    parser.add_argument("--ref", default="")
    parser.add_argument("--forced", default="unknown")
    parser.add_argument("--github-output", type=pathlib.Path)
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__], exit=True)
    else:
        previous = None

        def proof(before):
            global previous
            previous = previous_verified_bundle(os.environ.get("GITHUB_REPOSITORY", ""),
                                                before, os.environ.get("BENCHMARK_READ_TOKEN", ""))
            return previous

        required = plan_push(pathlib.Path.cwd(), args.before, args.head,
                             args.event, args.ref, forced=args.forced != "false", prior_bundle=proof)
        value = "true" if required else "false"
        print(f"apk_required={value}")
        if args.github_output is not None:
            with args.github_output.open("a", encoding="utf-8") as stream:
                stream.write(f"apk_required={value}\n")
                if not required and previous is not None:
                    stream.write(f"previous_bundle_run_id={previous}\n")
