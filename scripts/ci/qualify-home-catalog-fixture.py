#!/usr/bin/env python3
"""Isolated before/after execution of the existing Home catalog fixture."""
import argparse
import json
import os
import pathlib
import shutil
import subprocess
import tempfile
import time
import unittest
import xml.etree.ElementTree as ET

BASE = "3bec0c5c91d5208f6b29139ff683d58c7649d3e5"
CASE_CLASS = "com.nuvio.app.features.home.HomeCatalogSettingsRepositoryTest"
CASE_METHOD = "catalogSyncPreservesPendingCollectionHeroSourceChanges"
TEST_PATH = pathlib.Path("composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/home/HomeCatalogSettingsRepositoryTest.kt")
SCOPE = {str(TEST_PATH), ".github/workflows/qualify-home-catalog-fixture.yml", "scripts/ci/qualify-home-catalog-fixture.py"}
EXPECTED_ERROR = "Add-on HTTP client requested before application initialization"

class QualificationError(RuntimeError):
    pass


def write_fixture(path):
    if path.exists() or path.is_symlink():
        raise QualificationError("Refusing to overwrite an existing runtime properties file")
    # Reserved nonroutable names and explicitly nonsecret fixture values only.
    # No telemetry endpoint, real service credentials, or live discovery.
    with path.open("x", encoding="utf-8") as file:
        file.write(
            "NUVIO_ANDROID_DISTRIBUTION=playstore\n"
            "NUVIO_IOS_DISTRIBUTION=appstore\n"
            "NUVIO_SUPABASE_URL=https://host-validation.example.invalid\n"
            "NUVIO_SUPABASE_ANON_KEY=synthetic-host-publishable-key\n"
            "NUVIO_SUPABASE_FALLBACK_URL=\n"
            "SENTRY_DSN=\n"
            "TMDB_API_KEY=synthetic-host-bundled-key\n"
            "TRAKT_CLIENT_ID=\n"
            "SIMKL_CLIENT_ID=\n"
            "MDBLIST_CLIENT_ID=\n"
            "PREMIUMIZE_CLIENT_ID=\n"
            "OMDB_API_KEY=\n"
            "INTRODB_API_URL=\n"
            "IMDB_RATINGS_API_BASE_URL=\n"
            "IMDB_TAPFRAME_API_BASE_URL=\n"
            "CONTRIBUTIONS_URL=https://host-validation.example.invalid/contributors\n"
            "SUPPORTERS_WALL_URL=https://host-validation.example.invalid/supporters\n"
            "DONATIONS_BASE_URL=\n"
            "DONATIONS_DONATE_URL=\n")


def require_result(root, expected_red):
    files = sorted(root.rglob("TEST-*.xml"))
    if len(files) != 1 or files[0].is_symlink() or files[0].stat().st_size > 10 * 1024 * 1024:
        raise QualificationError("Missing or ambiguous targeted report")
    cases = list(ET.parse(files[0]).iter("testcase"))
    if len(cases) != 1 or (cases[0].get("classname"), cases[0].get("name")) != (CASE_CLASS, CASE_METHOD):
        raise QualificationError("Expected exactly the original targeted testcase")
    case = cases[0]
    failures = case.findall("failure")
    if case.find("skipped") is not None or case.find("error") is not None:
        raise QualificationError("Targeted test did not execute normally")
    if expected_red:
        if len(failures) != 1 or EXPECTED_ERROR not in failures[0].get("message", ""):
            raise QualificationError("Targeted baseline did not reproduce missing initialization")
        return "EXPECTED_MISSING_INIT"
    if failures:
        raise QualificationError("Corrected targeted test failed")
    return "PASS"


def run_test(root, stage, expected_red):
    results = root / "composeApp/build/test-results/testAndroidHostTest"
    if results.exists():
        if results.is_symlink() or not results.resolve().is_relative_to(root):
            raise QualificationError("Unsafe report location")
        shutil.rmtree(results)
    started = time.monotonic()
    command = ["./gradlew", ":composeApp:testAndroidHostTest", "--tests", CASE_CLASS + "." + CASE_METHOD,
               "--configuration-cache", "-Pnuvio.android.distribution=playstore", "-Pnuvio.ios.distribution=appstore",
               "--init-script", "scripts/gradle/host-test-outcome.init.gradle",
               "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               "-Dorg.gradle.vfs.watch=false",
               "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               "--max-workers=2", "--stacktrace", "--console=plain"]
    log = subprocess.run(command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                         text=True, errors="replace")
    print(log.stdout, end="", flush=True)
    markers = [line.strip() for line in log.stdout.splitlines()
               if line.strip().startswith("NUVIO_HOST_TASK_OUTCOME=")]
    if markers != ["NUVIO_HOST_TASK_OUTCOME=" + ("FAILED" if expected_red else "SUCCESS")]:
        raise QualificationError("Expected fresh targeted test task execution")
    if (log.returncode != 0) != expected_red:
        raise QualificationError("Unexpected targeted invocation exit status")
    result = require_result(results, expected_red)
    print(json.dumps({"stage": stage, "targeted_fixture_result": result,
                      "wall_ms": round((time.monotonic() - started) * 1000)}, sort_keys=True), flush=True)


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in
            ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
             "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
             "SENTRY_DSN", "TMDB_API_KEY", "NUVIO_IOS_DISTRIBUTION", "NUVIO_ANDROID_DISTRIBUTION")):
        raise QualificationError("Qualification requires isolated Actions checkout without runtime secrets")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Expected clean exact candidate checkout")
    changed = set(subprocess.check_output(["git", "diff", "--name-only", "-z", BASE, "HEAD"], cwd=root)
                  .decode("utf-8").rstrip("\0").split("\0"))
    if changed != SCOPE:
        raise QualificationError("Unexpected candidate scope")
    test = root / TEST_PATH
    candidate = test.read_bytes()
    baseline = subprocess.check_output(["git", "show", f"{BASE}:{TEST_PATH}"], cwd=root)
    old = b"assertNotNull(addons.single().manifest)"
    diagnostic = b'assertNotNull(addons.single().manifest, "Manifest missing: ${addons.single().errorMessage}")'
    if baseline.count(old) != 1 or candidate.count(diagnostic) != 1:
        raise QualificationError("Unexpected original testcase assertion")
    properties = root / "local.properties"
    write_fixture(properties)
    try:
        # Only the assertion message differs from the original base; this makes the
        # exact missing initialization error observable without changing behavior.
        test.write_bytes(baseline.replace(old, diagnostic))
        run_test(root, "original", True)
        test.write_bytes(candidate)
        run_test(root, "corrected", False)
        print(json.dumps({"home_catalog_fixture_qualified": True}), flush=True)
    finally:
        test.write_bytes(candidate)
        properties.unlink(missing_ok=True)


class Tests(unittest.TestCase):
    def test_exact_targeted_red_and_green(self):
        with tempfile.TemporaryDirectory() as t:
            path = pathlib.Path(t) / "TEST-example.xml"
            prefix = '<testsuite><testcase classname="' + CASE_CLASS + '" name="' + CASE_METHOD + '">'
            suffix = '</testcase></testsuite>'
            path.write_text(prefix + '<failure message="Manifest missing: Add-on HTTP client requested before application initialization"/>' + suffix)
            self.assertEqual(require_result(pathlib.Path(t), expected_red=True), "EXPECTED_MISSING_INIT")
            with self.assertRaises(QualificationError):
                require_result(pathlib.Path(t), expected_red=False)
            path.write_text(prefix + suffix)
            self.assertEqual(require_result(pathlib.Path(t), expected_red=False), "PASS")
            with self.assertRaises(QualificationError):
                require_result(pathlib.Path(t), expected_red=True)
            path.write_text(prefix + '<failure message="unrelated assertion"/>' + suffix)
            with self.assertRaises(QualificationError):
                require_result(pathlib.Path(t), expected_red=True)

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test", action="store_true")
    modes.add_argument("--run", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__])
    else:
        try:
            execute(pathlib.Path.cwd().resolve())
        except (QualificationError, OSError, subprocess.SubprocessError, ET.ParseError) as exc:
            detail = str(exc) if isinstance(exc, QualificationError) else "Targeted fixture qualification command failed"
            parser.exit(1, f"Qualification failed: {detail}\n")
