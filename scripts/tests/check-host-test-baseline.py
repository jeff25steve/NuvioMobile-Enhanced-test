#!/usr/bin/env python3
"""Fail host CI only for failures beyond the verified baseline, never for incomplete evidence."""

from __future__ import annotations

import io
import re
import sys
import tempfile
from contextlib import redirect_stdout
import xml.etree.ElementTree as ET
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
BASELINE_FILE = REPO_ROOT / "scripts/tests/known-host-test-failures.txt"
HOST_TASK = ":composeApp:testAndroidHostTest"
FAILED_TASK = re.compile(r"^> Task (:[^\s]+) FAILED\s*$", re.MULTILINE)
HOST_TASK_OUTCOME = re.compile(rf"^> Task {re.escape(HOST_TASK)}(?: (FAILED|SKIPPED|FROM-CACHE|UP-TO-DATE|NO-SOURCE))?\s*$", re.MULTILINE)


def load_baseline(path: Path = BASELINE_FILE) -> tuple[set[str], int]:
    if not path.is_file():
        raise RuntimeError(f"Known host-test baseline is missing: {path}")
    lines = path.read_text(encoding="utf-8").splitlines()
    count_lines = [line for line in lines if line.startswith("# test-count:")]
    if len(count_lines) != 1:
        raise RuntimeError("Known host-test baseline must declare exactly one '# test-count: N' metadata line.")
    raw_count = count_lines[0].partition(":")[2].strip()
    if not raw_count.isdecimal() or int(raw_count) <= 0:
        raise RuntimeError(f"Known host-test baseline has an invalid test-count value: {raw_count!r}")
    entries = {
        line.strip()
        for line in lines
        if line.strip() and not line.lstrip().startswith("#")
    }
    if not entries:
        raise RuntimeError("Known host-test baseline is empty; refusing to classify failures.")
    return entries, int(raw_count)


def read_failures(results_dir: Path, expected_tests: int) -> tuple[int, set[str], list[str]]:
    reports = sorted(results_dir.rglob("TEST-*.xml"))
    if not reports:
        raise RuntimeError(f"No JUnit XML reports found under {results_dir}")

    total_tests = 0
    failures: set[str] = set()
    details: list[str] = []
    seen_cases: dict[str, Path] = {}
    failure_classnames: dict[str, str] = {}
    for report in reports:
        try:
            root = ET.parse(report).getroot()
        except (ET.ParseError, UnicodeError) as error:
            raise RuntimeError(f"Invalid JUnit XML report {report}: {error}") from error

        for case in root.iter("testcase"):
            total_tests += 1
            full_classname = case.attrib.get("classname", "")
            name = case.attrib.get("name", "")
            if not full_classname or not name:
                raise RuntimeError(f"JUnit testcase missing classname/name in {report}")
            identity = f"{full_classname}#{name}"
            previous_report = seen_cases.get(identity)
            if previous_report is not None:
                raise RuntimeError(
                    f"Duplicate JUnit testcase identity {identity} in {previous_report} and {report}; "
                    "duplicate testcase entries cannot inflate the completeness count."
                )
            seen_cases[identity] = report

            failure = case.find("failure")
            error = case.find("error")
            if failure is not None or error is not None:
                key = f"{full_classname.rsplit('.', 1)[-1]}#{name}"
                previous_classname = failure_classnames.get(key)
                if previous_classname is not None and previous_classname != full_classname:
                    raise RuntimeError(
                        f"Ambiguous failing testcase identity {key}: {previous_classname} and {full_classname}."
                    )
                failure_classnames[key] = full_classname
                failures.add(key)
                node = failure if failure is not None else error
                message = (node.attrib.get("message", "") if node is not None else "").strip()
                details.append(f"{key}: {message[:240]}")

    if total_tests < expected_tests:
        raise RuntimeError(
            f"Incomplete host suite: found {total_tests} unique tests; expected at least "
            f"{expected_tests}."
        )
    return total_tests, failures, details


def validate_gradle_log(log_text: str) -> None:
    # Gradle may print the task path more than once while streaming task output.
    # Those bare lines are progress records, not multiple terminal outcomes.
    host_records = HOST_TASK_OUTCOME.findall(log_text)
    if not host_records:
        raise RuntimeError(
            f"Gradle log does not contain an outcome record for {HOST_TASK}."
        )

    terminal_failures = host_records.count("FAILED")
    non_execution_outcomes = {
        "SKIPPED",
        "FROM-CACHE",
        "UP-TO-DATE",
        "NO-SOURCE",
    }.intersection(host_records)
    failed_tasks = set(FAILED_TASK.findall(log_text))
    build_failed = "BUILD FAILED" in log_text
    build_successful = "BUILD SUCCESSFUL" in log_text
    test_failure_marker = "There were failing tests." in log_text

    if build_failed and not build_successful:
        if (
            terminal_failures != 1
            or non_execution_outcomes
            or failed_tasks != {HOST_TASK}
            or not test_failure_marker
        ):
            raise RuntimeError(
                "Gradle build failed outside one terminal host-test assertion outcome; "
                f"host task records were {host_records!r}, failed tasks were {sorted(failed_tasks)}."
            )
        return

    if build_successful and not build_failed:
        if terminal_failures or non_execution_outcomes or failed_tasks:
            raise RuntimeError(
                "Gradle reported a successful build with a failed or non-executed host-test outcome; "
                f"host task records were {host_records!r}, failed tasks were {sorted(failed_tasks)}."
            )
        return

    raise RuntimeError(
        "Gradle log does not prove that the Android host test task executed successfully "
        "or failed solely because of test assertions."
    )


def compare(
    results_dir: Path,
    baseline_file: Path = BASELINE_FILE,
    gradle_log: Path | None = None,
) -> tuple[int, set[str], set[str]]:
    baseline, expected_tests = load_baseline(baseline_file)
    total_tests, failures, details = read_failures(results_dir, expected_tests)
    if gradle_log is None:
        gradle_log = REPO_ROOT / "benchmark-diagnostics/host-tests/gradle.log"
    if not gradle_log.is_file():
        raise RuntimeError(f"Gradle host-test log is missing: {gradle_log}")
    validate_gradle_log(gradle_log.read_text(encoding="utf-8", errors="replace"))
    new_failures = failures - baseline
    recovered = baseline - failures

    print(f"Host tests discovered: {total_tests}")
    print(f"Known baseline failures still present: {len(failures & baseline)}")
    print(f"Previously failing tests recovered: {len(recovered)}")
    for name in sorted(recovered):
        print(f"RECOVERED: {name}")
    if new_failures:
        print(f"FAIL: {len(new_failures)} new host regression(s) detected.")
        for detail in details:
            if detail.split(":", 1)[0] in new_failures:
                print(f"NEW: {detail}")
        return total_tests, failures, new_failures
    print("PASS: no host-test failures beyond the verified main-build-testing baseline.")
    return total_tests, failures, set()


def self_test() -> None:
    with tempfile.TemporaryDirectory() as temporary:
        root = Path(temporary)
        report = root / "TEST-sample.xml"
        duplicate_dir = root / "duplicate"
        duplicate_dir.mkdir()
        baseline = root / "baseline.txt"
        gradle_log = root / "gradle.log"
        baseline.write_text("# test-count: 2\\nKnownTest#known\\n", encoding="utf-8")

        if load_baseline(baseline) != ({"KnownTest#known"}, 2):
            raise RuntimeError("Self-test failed to load the declared host suite size.")

        invalid_manifests = (
            "KnownTest#known\\n",
            "# test-count: 2\\n# test-count: 3\\nKnownTest#known\\n",
            "# test-count: 0\\nKnownTest#known\\n",
            "# test-count: many\\nKnownTest#known\\n",
        )
        for invalid_manifest in invalid_manifests:
            malformed_baseline = root / "invalid-baseline.txt"
            malformed_baseline.write_text(invalid_manifest, encoding="utf-8")
            try:
                load_baseline(malformed_baseline)
            except RuntimeError:
                pass
            else:
                raise RuntimeError("Self-test accepted missing, duplicate or invalid suite-count metadata.")

        try:
            report.write_text(
                '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
                '<testcase classname="sample.PassTest" name="pass"/></testsuite>',
                encoding="utf-8",
            )
            gradle_log.write_text(
                f"> Task {HOST_TASK}\n> Task {HOST_TASK}\n> Task {HOST_TASK} FAILED\n"
                "There were failing tests.\nBUILD FAILED\n",
                encoding="utf-8",
            )
            with redirect_stdout(io.StringIO()):
                total, failures, unexpected = compare(root, baseline, gradle_log)
            if total != 2 or failures != {"KnownTest#known"} or unexpected:
                raise RuntimeError("Self-test failed to accept a known baseline-only test failure.")

            report.write_text(
                '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
                '<testcase classname="sample.NewTest" name="new"><failure message="new"/></testcase>'
                '<testcase classname="sample.PassTest" name="pass"/></testsuite>',
                encoding="utf-8",
            )
            with redirect_stdout(io.StringIO()):
                total, _, unexpected = compare(root, baseline, gradle_log)
            if total != 3 or unexpected != {"NewTest#new"}:
                raise RuntimeError("Self-test failed to detect a newly introduced host-test failure.")

            report.write_text(
                '<testsuite><testcase classname="first.KnownTest" name="known"><failure message="first"/></testcase>'
                '<testcase classname="second.KnownTest" name="known"><failure message="second"/></testcase></testsuite>',
                encoding="utf-8",
            )
            try:
                read_failures(root, 2)
            except RuntimeError as error:
                if "Ambiguous failing testcase identity" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted colliding failing-test baseline identities.")

            report.write_text(
                '<testsuite><testcase classname="sample.PassTest" name="only"/></testsuite>',
                encoding="utf-8",
            )
            try:
                compare(root, baseline, gradle_log)
            except RuntimeError as error:
                if "Incomplete host suite" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted an incomplete host-test report.")

            report.write_text("<testsuite><testcase", encoding="utf-8")
            try:
                read_failures(root, 2)
            except RuntimeError as error:
                if "Invalid JUnit XML" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted malformed JUnit XML.")

            report.write_text(
                '<testsuite><testcase classname="sample.PassTest" name="duplicate"/>'
                '<testcase classname="sample.PassTest" name="duplicate"/></testsuite>',
                encoding="utf-8",
            )
            try:
                read_failures(root, 2)
            except RuntimeError as error:
                if "Duplicate JUnit testcase identity" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted duplicate testcase identities within one report.")

            report.write_text(
                '<testsuite><testcase classname="sample.PassTest" name="unique"/></testsuite>',
                encoding="utf-8",
            )
            (duplicate_dir / "TEST-copy.xml").write_text(report.read_text(encoding="utf-8"), encoding="utf-8")
            try:
                read_failures(root, 2)
            except RuntimeError as error:
                if "Duplicate JUnit testcase identity" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted duplicate testcase identities across reports.")

            # A command mention or SKIPPED outcome is not proof that the test task ran.
            for skipped_log in (
                f"Command: ./gradlew {HOST_TASK}\n> Task {HOST_TASK} SKIPPED\nBUILD SUCCESSFUL\n",
                f"Command: ./gradlew {HOST_TASK}\nBUILD SUCCESSFUL\n",
            ):
                try:
                    validate_gradle_log(skipped_log)
                except RuntimeError:
                    pass
                else:
                    raise RuntimeError("Self-test accepted a skipped or unreported host-test task.")

            validate_gradle_log(f"> Task {HOST_TASK}\nBUILD SUCCESSFUL\n")
            try:
                validate_gradle_log(
                    f"> Task {HOST_TASK} FAILED\n> Task {HOST_TASK} FAILED\n"
                    "There were failing tests.\nBUILD FAILED\n"
                )
            except RuntimeError as error:
                if "one terminal host-test assertion outcome" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted duplicate terminal host-task failure outcomes.")

            # A host-test failure cannot hide an unrelated Gradle task failure.
            mixed_log = (
                f"> Task {HOST_TASK} FAILED\n> Task :composeApp:compileKotlinMetadata FAILED\n"
                "There were failing tests.\nBUILD FAILED\n"
            )
            try:
                validate_gradle_log(mixed_log)
            except RuntimeError as error:
                if "outside one terminal host-test assertion outcome" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test allowed a mixed host-test and compilation failure.")

            try:
                validate_gradle_log("There were failing tests.\nBUILD FAILED\n")
            except RuntimeError as error:
                if "does not contain an outcome record" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted a failure marker without host-task outcome evidence.")


def main() -> int:
    if len(sys.argv) == 2 and sys.argv[1] == "--self-test":
        self_test()
        print("PASS: host regression baseline checker self-tests.")
        return 0
    results_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else REPO_ROOT / "composeApp/build/test-results/testAndroidHostTest"
    gradle_log = Path(sys.argv[2]) if len(sys.argv) > 2 else REPO_ROOT / "benchmark-diagnostics/host-tests/gradle.log"
    try:
        _, _, new_failures = compare(results_dir, gradle_log=gradle_log)
    except RuntimeError as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 2
    return 1 if new_failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
