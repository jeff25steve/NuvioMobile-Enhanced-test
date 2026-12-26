#!/usr/bin/env python3
"""Compare safe host-test worker budgets on a pinned, nonsecret candidate."""
import argparse
import decimal
import re
import shutil
import threading
import hashlib
import json
import os
import pathlib
import subprocess
import tempfile
import time
import unittest
import xml.etree.ElementTree as ET

CANDIDATE = "c6f47b4bd4380a8f5cb50c63f7a2084d3f3c5c60"
BASE_COUNT = 5681
BASE_IDENTITIES = "a10b38477e6724ca0f436a95f9916ff723c53f31915f9a78a1d46e4d6efd489f"
BASE_OUTCOMES = "c272e92767665af02e68fff11a9c03ccba4c8baf4636aa6d8c34d5c6824afb75"
BASE_SKIPS = "c9a2455db5fc950e814609cdc045aaf4a0639dd31d8a7eecb152005fe2c61b34"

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


def fork_init(text, forks):
    marker = "task.maxParallelForks = 2"
    if forks not in (2, 4) or text.count(marker) != 1:
        raise QualificationError("Unexpected host worker configuration")
    # Configure-time output disappears when Gradle restores configuration state.
    # Inspect the actual fresh test task at execution, including cache hits.
    return text.replace(marker, f"task.maxParallelForks = {forks}\n"
                        "                        task.doFirst { executingTask ->\n"
                        '                            println("NUVIO_QUALIFICATION_FORKS=${executingTask.maxParallelForks}")\n'
                        "                        }")


def require_fork_marker(log, forks):
    markers = [line.strip() for line in log.splitlines()
               if line.strip().startswith("NUVIO_QUALIFICATION_FORKS=")]
    if markers != [f"NUVIO_QUALIFICATION_FORKS={forks}"]:
        raise QualificationError("Actual execution fork count was missing, ambiguous or incorrect")


def require_exact(summary):
    if not (summary["count"] == BASE_COUNT and summary["identities"] == BASE_IDENTITIES
            and summary["skips"] == BASE_SKIPS and summary["outcomes"] == BASE_OUTCOMES):
        raise QualificationError("Fresh host execution differs from the exact case, skip or outcome oracle")


def profile_task(text, path):
    rows = re.findall(re.escape(path) + r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', text)
    if len(rows) != 1:
        raise QualificationError("Expected one exact task profile row")
    match = re.fullmatch(r"(?:(\d+)h\s*)?(?:(\d+)m\s*)?([\d,]+(?:\.\d+)?)s", rows[0][0])
    if not match:
        raise QualificationError("Unexpected task duration format")
    seconds = decimal.Decimal(int(match[1] or "0") * 3600 + int(match[2] or "0") * 60)
    seconds += decimal.Decimal(match[3].replace(",", ""))
    return rows[0][1].strip() or "EXECUTED", round(seconds * 1000)


def available_kib():
    # Aggregate memory only; never inspect environment, command lines or credentials.
    for line in pathlib.Path("/proc/meminfo").read_text().splitlines():
        if line.startswith("MemAvailable:"):
            return int(line.split()[1])
    raise QualificationError("Runner memory information unavailable")


def run_stage(root, temp, stage, forks, warm):
    results = root / "composeApp/build/test-results/testAndroidHostTest"
    if results.exists():
        if results.is_symlink() or not results.resolve().is_relative_to(root):
            raise QualificationError("Unsafe report location")
        shutil.rmtree(results)
    init_source = (root / "scripts/gradle/host-test-outcome.init.gradle").read_text()
    init = temp / f"host-{stage}.init.gradle"
    init.write_text(fork_init(init_source, forks))
    profiles = root / "build/reports/profile"
    before = set(profiles.glob("profile-*.html"))
    log = temp / f"{stage}.log"
    command = ["./gradlew", ":composeApp:testAndroidHostTest", "--configuration-cache",
               "-Pnuvio.android.distribution=playstore", "-Pnuvio.ios.distribution=appstore",
               "--init-script", str(init),
               "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               "-Dorg.gradle.vfs.watch=false",
               "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               f"--max-workers={forks}", "--stacktrace", "--profile", "--console=plain"]
    minimum = [available_kib()]
    stop = threading.Event()
    def monitor():
        while not stop.wait(1):
            minimum[0] = min(minimum[0], available_kib())
    sampler = threading.Thread(target=monitor, daemon=True)
    sampler.start()
    started = time.monotonic()
    try:
        with log.open("w", encoding="utf-8") as output, subprocess.Popen(
                command, cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                text=True, errors="replace", bufsize=1) as process:
            for line in process.stdout:
                output.write(line)
                print(line, end="", flush=True)
            status = process.wait()
    finally:
        stop.set()
        sampler.join()
    elapsed = round((time.monotonic() - started) * 1000)
    # Use the exact unchanged baseline gate and require all case results, not just success.
    subprocess.run(["python3", "scripts/tests/check-host-test-baseline.py", str(results), str(log)],
                   cwd=root, check=True)
    summary = summarize(results)
    require_exact(summary)
    logs = log.read_text()
    require_fork_marker(logs, forks)
    added = set(profiles.glob("profile-*.html")) - before
    if len(added) != 1:
        raise QualificationError("Missing or ambiguous Gradle execution profile")
    profile = next(iter(added)).read_text()
    outcome, task_ms = profile_task(profile, ":composeApp:testAndroidHostTest")
    if outcome not in ("EXECUTED", "FAILED") or status == 0:
        raise QualificationError("Expected fresh suite with the same known failures")
    compiler_states = [profile_task(profile, path)[0] for path in
                       (":composeApp:compileAndroidMain", ":composeApp:compileAndroidHostTest")]
    if warm and any(state not in ("UP-TO-DATE", "FROM-CACHE") for state in compiler_states):
        raise QualificationError("Warm comparison unexpectedly recompiled inputs")
    result = {"stage": stage, "forks": forks, "task_ms": task_ms, "wall_ms": elapsed,
              "gradle_status": status, "minimum_available_kib": minimum[0],
              "compiler_states": compiler_states, "exact_outcomes": True,
              **{name: summary[name] for name in ("count", "pass", "failure", "error", "skipped")}}
    print(json.dumps(result, sort_keys=True), flush=True)
    return result


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in
            ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
             "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
             "SENTRY_DSN", "TMDB_API_KEY", "NUVIO_IOS_DISTRIBUTION", "NUVIO_ANDROID_DISTRIBUTION")):
        raise QualificationError("Qualification requires isolated Actions checkout without runtime secrets")
    if subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip() != CANDIDATE:
        raise QualificationError("Unexpected host parallelism candidate revision")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Expected clean pinned checkout")
    if len(os.sched_getaffinity(0)) < 4:
        raise QualificationError("Four-worker probe requires the established four-CPU runner")
    properties = root / "local.properties"
    write_fixture(properties)
    try:
        with tempfile.TemporaryDirectory(prefix="nuvio-host-fork-budget-") as directory:
            temp = pathlib.Path(directory)
            # Warm the exact graph and runtime dependencies; compare warm 2/4/2 so the
            # four-worker timing cannot be credited for warming Robolectric or Gradle.
            run_stage(root, temp, "warmup", 2, False)
            before = run_stage(root, temp, "baseline-before", 2, True)
            candidate = run_stage(root, temp, "candidate", 4, True)
            after = run_stage(root, temp, "baseline-after", 2, True)
            baseline = min(before["task_ms"], after["task_ms"])
            baseline_wall = min(before["wall_ms"], after["wall_ms"])
            print(json.dumps({"host_fork_budget_qualified": True,
                              "candidate_faster_than_both": candidate["task_ms"] < baseline and candidate["wall_ms"] < baseline_wall,
                              "conservative_task_savings_ms": baseline - candidate["task_ms"],
                              "conservative_wall_savings_ms": baseline_wall - candidate["wall_ms"],
                              "candidate_minimum_available_kib": candidate["minimum_available_kib"]}, sort_keys=True), flush=True)
    finally:
        properties.unlink(missing_ok=True)


class Tests(unittest.TestCase):
    def test_profile_requires_one_exact_task(self):
        path = ":composeApp:testAndroidHostTest"
        row = f'<td>{path}</td><td class="numeric">2m4.08s</td><td></td>'
        self.assertEqual(profile_task(row, path), ("EXECUTED", 124080))
        self.assertEqual(profile_task(row.replace("<td></td>", "<td>FROM-CACHE</td>"), path),
                         ("FROM-CACHE", 124080))
        for invalid in (row + row, "", row.replace("2m4.08s", "unknown")):
            with self.assertRaises(QualificationError):
                profile_task(invalid, path)

    def test_execution_marker_must_be_unique_and_match_budget(self):
        init = fork_init("task.maxParallelForks = 2", 4)
        self.assertIn("task.doFirst", init)
        self.assertIn("executingTask.maxParallelForks", init)
        require_fork_marker("Reusing configuration cache.\nNUVIO_QUALIFICATION_FORKS=4\n", 4)
        for invalid in ("", "NUVIO_QUALIFICATION_FORKS=2\n", "NUVIO_QUALIFICATION_FORKS=4\nNUVIO_QUALIFICATION_FORKS=4\n"):
            with self.assertRaises(QualificationError):
                require_fork_marker(invalid, 4)

    def test_exact_fork_override(self):
        baseline = "task.maxParallelForks = 2\noutputs.cacheIf { false }\n"
        self.assertIn("task.maxParallelForks = 4", fork_init(baseline, 4))
        self.assertIn("outputs.cacheIf { false }", fork_init(baseline, 4))
        self.assertIn("task.maxParallelForks = 2", fork_init(baseline, 2))
        for invalid in ("", baseline + baseline, "task.maxParallelForks = 3"):
            with self.assertRaises(QualificationError):
                fork_init(invalid, 4)
        with self.assertRaises(QualificationError):
            fork_init(baseline, 8)

    def test_only_exact_fresh_outcomes_qualify(self):
        good = {"count": BASE_COUNT, "identities": BASE_IDENTITIES,
                "skips": BASE_SKIPS, "outcomes": BASE_OUTCOMES}
        require_exact(good)
        for key in good:
            with self.assertRaises(QualificationError):
                require_exact({**good, key: "changed"})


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
            execute(pathlib.Path.cwd().resolve())
        except (QualificationError, OSError, subprocess.SubprocessError, ET.ParseError) as exc:
            detail = str(exc) if isinstance(exc, QualificationError) else "Host qualification command failed"
            parser.exit(1, f"Qualification failed: {detail}\n")
