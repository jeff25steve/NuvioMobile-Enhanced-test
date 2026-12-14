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
MIN_EXPECTED_TESTS = 4946
HOST_TASK = ":composeApp:testAndroidHostTest"
FAILED_TASK = re.compile(r"^> Task (:[^\s]+) FAILED\s*$", re.MULTILINE)
TASK_OUTCOME = re.compile(
    r"^NUVIO_GRADLE_TASK_OUTCOME task=([^\s]+) outcome=([A-Z-]+)\s*$",
    re.MULTILINE,
)
VALID_OUTCOMES = {"SUCCESS", "FAILED", "SKIPPED", "FROM-CACHE", "UP-TO-DATE", "NO-SOURCE"}


def load_baseline(path: Path = BASELINE_FILE) -> set[str]:
    if not path.is_file():
        raise RuntimeError(f"Known host-test baseline is missing: {path}")
    entries = {
        line.strip()
        for line in path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.lstrip().startswith("#")
    }
    if not entries:
        raise RuntimeError("Known host-test baseline is empty; refusing to classify failures.")
    return entries


def read_failures(results_dir: Path) -> tuple[int, set[str], list[str]]:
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

    if total_tests < MIN_EXPECTED_TESTS:
        raise RuntimeError(
            f"Incomplete host suite: found {total_tests} unique tests; expected at least "
            f"{MIN_EXPECTED_TESTS}."
        )
    return total_tests, failures, details


def validate_gradle_log(log_text: str) -> None:
    # Preserve the first causal Gradle failure when compilation prevents JUnit
    # reports and therefore prevents the host task from reaching afterTask.
    failed_tasks = set(FAILED_TASK.findall(log_text))
    compiler_diagnostics = [
        line.strip()
        for line in log_text.splitlines()
        if re.search(r"^e: file://|^> Task .* FAILED$", line.strip())
    ][:6]

    # Only the Gradle init-script lifecycle callback can emit authoritative
    # outcomes. Console task lines are progress and are intentionally ignored.
    records = [
        (task, outcome)
        for task, outcome in TASK_OUTCOME.findall(log_text)
        if task == HOST_TASK
    ]
    if len(records) != 1:
        evidence = (
            f"failed Gradle tasks: {sorted(failed_tasks)}; "
            f"first causal diagnostics: {compiler_diagnostics}"
        )
        raise RuntimeError(
            "Gradle log must contain exactly one lifecycle outcome for the Android host-test task; "
            f"found {records!r}; {evidence}."
        )

    _, outcome = records[0]
    if outcome not in VALID_OUTCOMES:
        raise RuntimeError(f"Unknown terminal host-test task outcome: {outcome!r}.")

    build_failed = "BUILD FAILED" in log_text
    build_successful = "BUILD SUCCESSFUL" in log_text
    test_failure_marker = "There were failing tests." in log_text

    if outcome == "FAILED":
        if (
            not build_failed
            or build_successful
            or failed_tasks != {HOST_TASK}
            or not test_failure_marker
        ):
            raise RuntimeError(
                "Host-test FAILED outcome is not an isolated Gradle test-assertion failure; "
                f"failed tasks were {sorted(failed_tasks)}."
            )
        return

    if outcome == "SUCCESS":
        if not build_successful or build_failed or failed_tasks:
            raise RuntimeError(
                "Host-test SUCCESS outcome is inconsistent with the final Gradle build result."
            )
        return

    raise RuntimeError(
        f"Host-test task did not execute successfully (terminal outcome: {outcome})."
    )


def compare(
    results_dir: Path,
    baseline_file: Path = BASELINE_FILE,
    gradle_log: Path | None = None,
) -> tuple[int, set[str], set[str]]:
    baseline = load_baseline(baseline_file)
    if gradle_log is None:
        gradle_log = REPO_ROOT / "benchmark-diagnostics/host-tests/gradle.log"
    if not gradle_log.is_file():
        raise RuntimeError(f"Gradle host-test log is missing: {gradle_log}")
    # Validate execution provenance before looking for JUnit output. A compile
    # failure legitimately produces no host JUnit XML and must remain the
    # primary diagnostic rather than being misreported as an empty test suite.
    validate_gradle_log(gradle_log.read_text(encoding="utf-8", errors="replace"))
    total_tests, failures, details = read_failures(results_dir)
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
        baseline.write_text("KnownTest#known\n", encoding="utf-8")

        global MIN_EXPECTED_TESTS
        original_minimum = MIN_EXPECTED_TESTS
        MIN_EXPECTED_TESTS = 2
        try:
            report.write_text(
                '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
                '<testcase classname="sample.PassTest" name="pass"/></testsuite>',
                encoding="utf-8",
            )
            gradle_log.write_text(
                f"> Task {HOST_TASK}\n> Task {HOST_TASK}\n> Task {HOST_TASK} FAILED\n"
                f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=FAILED\n"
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
                read_failures(root)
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
                read_failures(root)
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
                read_failures(root)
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
                read_failures(root)
            except RuntimeError as error:
                if "Duplicate JUnit testcase identity" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted duplicate testcase identities across reports.")

            # A command mention or SKIPPED outcome is not proof that the test task ran.
            for skipped_outcome in ("SKIPPED", "FROM-CACHE", "UP-TO-DATE", "NO-SOURCE"):
                skipped_log = (
                    f"Command: ./gradlew {HOST_TASK}\n"
                    f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome={skipped_outcome}\n"
                    "BUILD SUCCESSFUL\n"
                )
                try:
                    validate_gradle_log(skipped_log)
                except RuntimeError as error:
                    if f"terminal outcome: {skipped_outcome}" not in str(error):
                        raise
                else:
                    raise RuntimeError(
                        f"Self-test accepted a non-executed host-test outcome: {skipped_outcome}."
                    )

            try:
                validate_gradle_log(f"Command: ./gradlew {HOST_TASK}\nBUILD SUCCESSFUL\n")
            except RuntimeError as error:
                if "exactly one lifecycle outcome" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted a host-test command without lifecycle evidence.")

            validate_gradle_log(f"> Task {HOST_TASK}\nNUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=SUCCESS\nBUILD SUCCESSFUL\n")
            try:
                validate_gradle_log(
                    f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=FAILED\n"
                    f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=FAILED\n"
                    "There were failing tests.\nBUILD FAILED\n"
                )
            except RuntimeError as error:
                if "exactly one lifecycle outcome" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted duplicate terminal host-task failure outcomes.")

            # Repeated bare records are progress when followed by one explicit terminal failure.
            validate_gradle_log(
                f"> Task {HOST_TASK}\n> Task {HOST_TASK}\n> Task {HOST_TASK} FAILED\n"
                f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=FAILED\n"
                "There were failing tests.\nBUILD FAILED\n"
            )

            # A successful task needs exactly one terminal success record.
            for duplicate_success in (
                f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=SUCCESS\n"
                f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=SUCCESS\nBUILD SUCCESSFUL\n",
                f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=SUCCESS\n"
                f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=UP-TO-DATE\nBUILD SUCCESSFUL\n",
            ):
                try:
                    validate_gradle_log(duplicate_success)
                except RuntimeError:
                    pass
                else:
                    raise RuntimeError("Self-test accepted duplicate or non-executed terminal host outcomes.")

            try:
                validate_gradle_log(f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=SKIPPED\nBUILD SUCCESSFUL\n")
            except RuntimeError:
                pass
            else:
                raise RuntimeError("Self-test accepted a skipped host-test terminal outcome.")

            # A host-test failure cannot hide an unrelated Gradle task failure.
            mixed_log = (
                f"NUVIO_GRADLE_TASK_OUTCOME task={HOST_TASK} outcome=FAILED\n> Task :composeApp:compileKotlinMetadata FAILED\n"
                "There were failing tests.\nBUILD FAILED\n"
            )
            try:
                validate_gradle_log(mixed_log)
            except RuntimeError as error:
                if "not an isolated Gradle test-assertion failure" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test allowed a mixed host-test and compilation failure.")

            try:
                validate_gradle_log("There were failing tests.\nBUILD FAILED\n")
            except RuntimeError as error:
                if "exactly one lifecycle outcome" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted a failure marker without host-task outcome evidence.")

            compile_failure_log = (
                "> Task :composeApp:compileAndroidMain FAILED\n"
                "e: file:///workspace/PosterDetailsNavigation.kt:50:32 Unresolved reference 'catalogMetaProviderKey'.\n"
                "BUILD FAILED\n"
            )
            try:
                validate_gradle_log(compile_failure_log)
            except RuntimeError as error:
                message = str(error)
                if "compileAndroidMain" not in message or "catalogMetaProviderKey" not in message:
                    raise
            else:
                raise RuntimeError("Self-test lost the causal compile diagnostic when host lifecycle evidence was absent.")

            # Reuse the compile-failure log so compare() must report the missing
            # lifecycle evidence before attempting to parse absent JUnit XML.
            gradle_log.write_text(compile_failure_log, encoding="utf-8")
            empty_reports = root / "no-junit-reports"
            empty_reports.mkdir(exist_ok=True)
            try:
                compare(empty_reports, baseline, gradle_log)
            except RuntimeError as error:
                if "exactly one lifecycle outcome" not in str(error):
                    raise
                if "No JUnit XML reports found" in str(error):
                    raise RuntimeError("Self-test reported missing JUnit before the causal Gradle outcome.")
            else:
                raise RuntimeError("Self-test accepted missing host lifecycle evidence.")
        finally:
            MIN_EXPECTED_TESTS = original_minimum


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
