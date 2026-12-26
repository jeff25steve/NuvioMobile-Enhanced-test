#!/usr/bin/env python3
"""Isolated synthetic host configuration qualification against an exact test-set oracle."""
import argparse
import hashlib
import json
import os
import pathlib
import subprocess
import tempfile
import time
import unittest
import xml.etree.ElementTree as ET

BASE = "3bec0c5c91d5208f6b29139ff683d58c7649d3e5"
BASE_COUNT = 5681
BASE_IDENTITIES = "a10b38477e6724ca0f436a95f9916ff723c53f31915f9a78a1d46e4d6efd489f"
BASE_OUTCOMES = "c272e92767665af02e68fff11a9c03ccba4c8baf4636aa6d8c34d5c6824afb75"
BASE_SKIPS = "c9a2455db5fc950e814609cdc045aaf4a0639dd31d8a7eecb152005fe2c61b34"
SCOPE = {".github/workflows/qualify-host-runtime-fixture.yml", "scripts/ci/qualify-host-runtime-fixture.py"}

class QualificationError(RuntimeError):
    pass


def digest(items):
    return hashlib.sha256(json.dumps(sorted(items), ensure_ascii=True, separators=(",", ":")).encode()).hexdigest()


def summarize(root):
    cases = {}
    files = sorted(root.rglob("TEST-*.xml"))
    if not files or len(files) > 10_000 or sum(p.stat().st_size for p in files) > 100 * 1024 * 1024:
        raise QualificationError("Missing or oversized host-test reports")
    for path in files:
        if path.is_symlink() or not path.resolve().is_relative_to(root.resolve()):
            raise QualificationError("Unsafe host-test report path")
        for case in ET.parse(path).iter("testcase"):
            identity = (case.get("classname"), case.get("name"))
            if not all(identity) or identity in cases or len(cases) >= 100_000:
                raise QualificationError("Missing, duplicate or unbounded host-case identity")
            outcome = next((name for name in ("failure", "error", "skipped")
                            if case.find(name) is not None), "pass")
            cases[identity] = outcome
    counts = {name: sum(value == name for value in cases.values())
              for name in ("pass", "failure", "error", "skipped")}
    return {"count": len(cases), **counts, "identities": digest(cases),
            "skips": digest(key for key, outcome in cases.items() if outcome == "skipped"),
            "outcomes": digest((*key, outcome) for key, outcome in cases.items())}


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


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in
            ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
             "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
             "SENTRY_DSN", "TMDB_API_KEY", "NUVIO_IOS_DISTRIBUTION", "NUVIO_ANDROID_DISTRIBUTION")):
        raise QualificationError("Qualification requires isolated Actions checkout without runtime secrets")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Expected clean qualification checkout")
    changed = set(subprocess.check_output(["git", "diff", "--name-only", "-z", BASE, "HEAD"], cwd=root)
                  .decode("utf-8").rstrip("\0").split("\0"))
    if changed != SCOPE:
        raise QualificationError("Qualification source tree differs from the exact baseline")
    properties = root / "local.properties"
    write_fixture(properties)
    try:
        with tempfile.TemporaryDirectory(prefix="nuvio-host-synthetic-fixture-") as directory:
            log = pathlib.Path(directory) / "host.log"
            command = ["./gradlew", ":composeApp:testAndroidHostTest", "--configuration-cache",
                       "-Pnuvio.android.distribution=playstore", "-Pnuvio.ios.distribution=appstore",
                       "--init-script", "scripts/gradle/host-test-outcome.init.gradle",
                       "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                       "-Dorg.gradle.vfs.watch=false",
                       "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                       "--max-workers=2", "--stacktrace", "--profile", "--console=plain"]
            started = time.monotonic()
            with log.open("w", encoding="utf-8") as output, subprocess.Popen(
                    command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                    text=True, errors="replace", bufsize=1) as process:
                for line in process.stdout:
                    output.write(line)
                    print(line, end="", flush=True)
                status = process.wait()
            elapsed = round((time.monotonic() - started) * 1000)
            print(json.dumps({"host_invocation_ms": elapsed, "gradle_exit_status": status}), flush=True)
            results = root / "composeApp/build/test-results/testAndroidHostTest"
            # EXACT existing baseline checker: requires fresh host execution, all known
            # baseline failures only, no incomplete or cached test result.
            subprocess.run(["python3", "scripts/tests/check-host-test-baseline.py",
                            str(results), str(log)], cwd=root, check=True)
            summary = summarize(results)
            matches = {"exact_case_set": summary["count"] == BASE_COUNT and summary["identities"] == BASE_IDENTITIES,
                       "exact_skipped_cases": summary["skips"] == BASE_SKIPS,
                       "exact_outcomes": summary["outcomes"] == BASE_OUTCOMES}
            print(json.dumps({"synthetic_host_qualification": {
                **{name: summary[name] for name in ("count", "pass", "failure", "error", "skipped")}, **matches}},
                sort_keys=True), flush=True)
            if not (matches["exact_case_set"] and matches["exact_skipped_cases"]):
                raise QualificationError("Synthetic host case identities or skipped cases differ from exact baseline")
    finally:
        properties.unlink(missing_ok=True)


class Tests(unittest.TestCase):
    def test_exact_identity_skip_and_outcome_digests(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            p = root / "TEST-example.xml"
            p.write_text('<testsuite><testcase classname="a" name="one"/>'
                         '<testcase classname="a" name="two"><skipped/></testcase></testsuite>')
            before = summarize(root)
            self.assertEqual(before["count"], 2)
            self.assertEqual(before["skipped"], 1)
            p.write_text('<testsuite><testcase classname="a" name="one"><skipped/></testcase>'
                         '<testcase classname="a" name="two"/></testsuite>')
            after = summarize(root)
            self.assertEqual(before["identities"], after["identities"])
            self.assertNotEqual(before["skips"], after["skips"])
            self.assertNotEqual(before["outcomes"], after["outcomes"])
            p.write_text('<testsuite><testcase classname="a" name="one"/>'
                         '<testcase classname="a" name="one"/></testsuite>')
            with self.assertRaises(QualificationError):
                summarize(root)

    def test_fixture_refuses_existing_properties(self):
        with tempfile.TemporaryDirectory() as t:
            path = pathlib.Path(t) / "local.properties"
            write_fixture(path)
            self.assertIn("NUVIO_ANDROID_DISTRIBUTION=playstore", path.read_text())
            self.assertIn("https://host-validation.example.invalid", path.read_text())
            self.assertIn("TMDB_API_KEY=synthetic-host-bundled-key", path.read_text())
            self.assertIn("SENTRY_DSN=\n", path.read_text())
            with self.assertRaises(QualificationError):
                write_fixture(path)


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
            execute(pathlib.Path(__file__).resolve().parents[2])
        except (QualificationError, OSError, subprocess.SubprocessError, ET.ParseError) as exc:
            detail = str(exc) if isinstance(exc, QualificationError) else "Host qualification command failed"
            parser.exit(1, f"Qualification failed: {detail}\n")
