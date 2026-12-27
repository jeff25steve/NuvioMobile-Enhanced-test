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
OUTCOME_MARKER = "NUVIO_HOST_TASK_OUTCOME="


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
    failure_counts = [line.partition(":")[2].strip() for line in lines if line.startswith("# failure-count:")]
    if len(failure_counts) != 1 or not re.fullmatch(r"[0-9]+", failure_counts[0]):
        raise RuntimeError("Known host-test baseline must declare exactly one valid failure-count.")
    entries = [
        line.strip()
        for line in lines
        if line.strip() and not line.lstrip().startswith("#")
    ]
    if len(entries) != int(failure_counts[0]) or len(set(entries)) != len(entries):
        raise RuntimeError("Known host-test failure count and distinct identities do not match.")
    for identity in entries:
        classname, separator, method = identity.partition("#")
        if not separator or not method or not re.fullmatch(r"[A-Za-z0-9_$.]+", classname):
            raise RuntimeError("Malformed known host-test failure identity.")
    return set(entries), int(raw_count)


def load_skip_baseline(path: Path = BASELINE_FILE) -> set[str]:
    """Accept only the explicitly measured skipped testcase identities."""
    lines = path.read_text(encoding="utf-8").splitlines()
    counts = [line.partition(":")[2].strip() for line in lines if line.startswith("# skip-count:")]
    entries = [line.removeprefix("# skip:").strip() for line in lines if line.startswith("# skip:")]
    if len(counts) != 1 or not counts[0].isdecimal():
        raise RuntimeError("Known host-test baseline must declare exactly one valid skip-count.")
    if len(entries) != int(counts[0]) or len(set(entries)) != len(entries):
        raise RuntimeError("Known host-test skip count and distinct identities do not match.")
    for identity in entries:
        classname, separator, method = identity.partition("#")
        if not separator or not method or not re.fullmatch(r"[A-Za-z0-9_$.]+", classname) or "." not in classname:
            raise RuntimeError("Malformed known host-test skip identity.")
    return set(entries)


def read_failures(
    results_dir: Path, expected_tests: int, allowed_skips: set[str] | None = None,
) -> tuple[int, set[str], list[str]]:
    reports = sorted(results_dir.rglob("TEST-*.xml"))
    if not reports:
        raise RuntimeError(f"No JUnit XML reports found under {results_dir}")

    total_tests = 0
    failures: set[str] = set()
    details: list[str] = []
    seen_cases: dict[str, Path] = {}
    failure_classnames: dict[str, str] = {}
    skips: set[str] = set()
    errors = 0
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
            skipped = case.find("skipped")
            terminals = sum(len(case.findall(tag)) for tag in ("failure", "error", "skipped"))
            if terminals > 1:
                raise RuntimeError("Conflicting terminal outcomes in host testcase XML.")
            if skipped is not None:
                skips.add(identity)
            if error is not None:
                errors += 1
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
    if errors:
        raise RuntimeError(f"Host testcase error detected in {errors} case(s); known assertion failures do not allow test errors.")
    if allowed_skips is not None:
        unexpected = skips - allowed_skips
        if unexpected:
            raise RuntimeError(
                f"Unexpected skipped host test count: {len(unexpected)}; inspect the fresh JUnit diagnostics."
            )
        missing = allowed_skips - seen_cases.keys()
        if missing:
            raise RuntimeError(
                f"Known skipped host testcase identities missing from the fresh inventory: {len(missing)}."
            )
    return total_tests, failures, details


def validate_gradle_log(log_text: str) -> str:
    # Console task lines are progress output, not authoritative task outcomes.
    # The init-script BuildService emits one genuine host TaskFinishEvent marker.
    marker_lines = re.findall(r"^NUVIO_HOST_TASK_OUTCOME=.*$", log_text, re.MULTILINE)
    outcomes = re.findall(
        r"^NUVIO_HOST_TASK_OUTCOME=(SUCCESS|FAILED|SKIPPED|FROM-CACHE|UP-TO-DATE|NO-SOURCE)$",
        log_text,
        re.MULTILINE,
    )
    if len(marker_lines) != 1 or len(outcomes) != 1:
        raise RuntimeError(
            "Gradle log must contain exactly one genuine terminal host-task outcome marker; "
            f"found {len(marker_lines)} marker line(s) and {len(outcomes)} valid outcome(s)."
        )

    outcome = outcomes[0]
    failed_tasks = set(FAILED_TASK.findall(log_text))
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
                "Gradle host task failed outside one isolated test-assertion outcome; "
                f"outcome was {outcome!r}, failed tasks were {sorted(failed_tasks)}."
            )
        return outcome

    if outcome == "SUCCESS":
        if not build_successful or build_failed or failed_tasks:
            raise RuntimeError(
                "Gradle host task success marker conflicts with the final build outcome; "
                f"failed tasks were {sorted(failed_tasks)}."
            )
        return outcome

    raise RuntimeError(
        "Gradle host task did not execute: "
        f"terminal outcome was {outcome!r}."
    )


def compare(
    results_dir: Path,
    baseline_file: Path = BASELINE_FILE,
    gradle_log: Path | None = None,
) -> tuple[int, set[str], set[str]]:
    baseline, expected_tests = load_baseline(baseline_file)
    allowed_skips = load_skip_baseline(baseline_file)
    total_tests, failures, details = read_failures(results_dir, expected_tests, allowed_skips)
    if gradle_log is None:
        gradle_log = REPO_ROOT / "benchmark-diagnostics/host-tests/gradle.log"
    if not gradle_log.is_file():
        raise RuntimeError(f"Gradle host-test log is missing: {gradle_log}")
    outcome = validate_gradle_log(gradle_log.read_text(encoding="utf-8", errors="replace"))
    if (outcome == "FAILED") != bool(failures):
        raise RuntimeError("Gradle host-task outcome conflicts with JUnit assertion-failure evidence.")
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
        baseline.write_text("# test-count: 2\n# failure-count: 1\n# skip-count: 0\nKnownTest#known\n", encoding="utf-8")

        if load_baseline(baseline) != ({"KnownTest#known"}, 2):
            raise RuntimeError("Self-test failed to load the declared host suite size.")

        invalid_manifests = (
            "KnownTest#known\n",
            "# test-count: 2\n# test-count: 3\nKnownTest#known\n",
            "# test-count: 0\nKnownTest#known\n",
            "# test-count: many\nKnownTest#known\n",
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

        # An empty allowlist must be explicitly declared, not inferred from a
        # truncated or otherwise malformed manifest.
        zero = root / "zero-baseline.txt"
        zero.write_text("# test-count: 2\n# failure-count: 0\n# skip-count: 0\n", encoding="utf-8")
        if load_baseline(zero) != (set(), 2):
            raise RuntimeError("Self-test rejected the explicitly verified zero-failure baseline.")
        for invalid in (
            "# test-count: 2\n# skip-count: 0\n",
            "# test-count: 2\n# skip-count: 0\nKnownTest#known\n",
            "# test-count: 2\n# failure-count: 1\n# skip-count: 0\n",
            "# test-count: 2\n# failure-count: many\n# skip-count: 0\n",
            "# test-count: 2\n# failure-count: ٠\n# skip-count: 0\n",
            "# test-count: 2\n# failure-count: 1\n# skip-count: 0\nNoSeparator\n",
            "# test-count: 2\n# failure-count: 0\n# failure-count: 0\n# skip-count: 0\n",
            "# test-count: 2\n# failure-count: -1\n# skip-count: 0\n",
            "# test-count: 2\n# failure-count: 0\n# skip-count: 0\nKnownTest#known\n",
            "# test-count: 2\n# failure-count: 2\n# skip-count: 0\nKnownTest#known\nKnownTest#known\n",
        ):
            malformed = root / "invalid-failure-baseline.txt"
            malformed.write_text(invalid, encoding="utf-8")
            try:
                load_baseline(malformed)
            except RuntimeError:
                pass
            else:
                raise RuntimeError("Self-test accepted malformed failure-count evidence.")

        valid_success = f"{OUTCOME_MARKER}SUCCESS\nBUILD SUCCESSFUL\n"
        valid_failure = (
            f"{OUTCOME_MARKER}FAILED\n> Task {HOST_TASK} FAILED\n"
            "There were failing tests.\nBUILD FAILED\n"
        )
        clean_reports = (
            '<testsuite><testcase classname="sample.KnownTest" name="known"/>'
            '<testcase classname="sample.PassTest" name="pass"/></testsuite>'
        )
        failed_reports = clean_reports.replace(
            '<testcase classname="sample.KnownTest" name="known"/>',
            '<testcase classname="sample.KnownTest" name="known"><failure message="reintroduced"/></testcase>',
        )
        report.write_text(clean_reports, encoding="utf-8")
        gradle_log.write_text(valid_success, encoding="utf-8")
        with redirect_stdout(io.StringIO()):
            total, failures, unexpected = compare(root, zero, gradle_log)
        if total != 2 or failures or unexpected:
            raise RuntimeError("Self-test failed to accept verified zero-failure execution.")

        for reports, log in ((clean_reports, valid_failure), (failed_reports, valid_success)):
            report.write_text(reports, encoding="utf-8")
            gradle_log.write_text(log, encoding="utf-8")
            try:
                compare(root, zero, gradle_log)
            except RuntimeError as error:
                if "conflicts with JUnit" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test allowed conflicting task and assertion outcomes.")
        report.write_text(failed_reports, encoding="utf-8")
        gradle_log.write_text(valid_failure, encoding="utf-8")
        with redirect_stdout(io.StringIO()):
            total, failures, unexpected = compare(root, zero, gradle_log)
        if total != 2 or failures != {"KnownTest#known"} or unexpected != failures:
            raise RuntimeError("Self-test failed to reject a reintroduced retired baseline failure.")

        report.write_text(
            '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
            '<testcase classname="sample.PassTest" name="pass"/></testsuite>',
            encoding="utf-8",
        )
        gradle_log.write_text(
            f"> Task {HOST_TASK}\n> Task {HOST_TASK}\n"
            f"{OUTCOME_MARKER}FAILED\n> Task {HOST_TASK} FAILED\n"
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

        # A fresh test task can still silently lose coverage through a new
        # assumption or disabled test. A count-preserving skip must not pass.
        report.write_text(
            '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
            '<testcase classname="sample.PassTest" name="pass"><skipped/></testcase></testsuite>',
            encoding="utf-8",
        )
        try:
            compare(root, baseline, gradle_log)
        except RuntimeError as error:
            if "Unexpected skipped host test" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test accepted a newly skipped testcase.")

        allowed_skip_baseline = root / "allowed-skip-baseline.txt"
        allowed_skip_baseline.write_text(
            "# test-count: 2\n# failure-count: 1\n# skip-count: 1\n# skip: sample.PassTest#pass\nKnownTest#known\n",
            encoding="utf-8",
        )
        with redirect_stdout(io.StringIO()):
            total, _, unexpected = compare(root, allowed_skip_baseline, gradle_log)
        if total != 2 or unexpected:
            raise RuntimeError("Self-test rejected the exact existing skipped testcase.")

        report.write_text(
            '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
            '<testcase classname="other.PassTest" name="pass"><skipped/></testcase></testsuite>',
            encoding="utf-8",
        )
        try:
            compare(root, allowed_skip_baseline, gradle_log)
        except RuntimeError as error:
            if "Unexpected skipped host test" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test accepted a skipped testcase from a different class.")

        report.write_text(
            '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
            '<testcase classname="sample.PassTest" name="pass"/></testsuite>',
            encoding="utf-8",
        )
        with redirect_stdout(io.StringIO()):
            total, _, unexpected = compare(root, allowed_skip_baseline, gradle_log)
        if total != 2 or unexpected:
            raise RuntimeError("Self-test rejected a recovered skip that now executes.")

        report.write_text(
            '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/></testcase>'
            '<testcase classname="sample.OtherTest" name="other"/></testsuite>',
            encoding="utf-8",
        )
        try:
            compare(root, allowed_skip_baseline, gradle_log)
        except RuntimeError as error:
            if "identities missing" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test accepted a missing known skip hidden by another testcase.")

        report.write_text(
            '<testsuite><testcase classname="sample.KnownTest" name="known"><failure message="known"/><skipped/></testcase>'
            '<testcase classname="sample.PassTest" name="pass"/></testsuite>',
            encoding="utf-8",
        )
        try:
            compare(root, baseline, gradle_log)
        except RuntimeError as error:
            if "Conflicting terminal outcomes" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test accepted a conflicting failed and skipped testcase.")

        for text in (
            "# test-count: 2\n# failure-count: 1\nKnownTest#known\n",
            "# test-count: 2\n# failure-count: 1\n# skip-count: 1\nKnownTest#known\n",
            "# test-count: 2\n# failure-count: 1\n# skip-count: 2\n# skip: sample.PassTest#pass\n# skip: sample.PassTest#pass\nKnownTest#known\n",
        ):
            malformed = root / "malformed-skip-baseline.txt"
            malformed.write_text(text, encoding="utf-8")
            try:
                compare(root, malformed, gradle_log)
            except RuntimeError as error:
                if "skip" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted malformed skip evidence.")

        # A previously known assertion failure changing into a test error is
        # not the verified baseline regression.
        report.write_text(
            '<testsuite><testcase classname="sample.KnownTest" name="known"><error message="crashed"/></testcase>'
            '<testcase classname="sample.PassTest" name="pass"/></testsuite>',
            encoding="utf-8",
        )
        try:
            compare(root, baseline, gradle_log)
        except RuntimeError as error:
            if "Host testcase error" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test accepted an error under a known assertion-failure identity.")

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

        # Repeated console progress records are not terminal outcomes.
        progress_and_success = (
            f"> Task {HOST_TASK}\n> Task {HOST_TASK}\n"
            f"{OUTCOME_MARKER}SUCCESS\nBUILD SUCCESSFUL\n"
        )
        validate_gradle_log(progress_and_success)

        # Missing and duplicate lifecycle markers must fail closed.
        for invalid_log in (
            f"> Task {HOST_TASK}\nBUILD SUCCESSFUL\n",
            f"{OUTCOME_MARKER}SUCCESS\n{OUTCOME_MARKER}SUCCESS\nBUILD SUCCESSFUL\n",
        ):
            try:
                validate_gradle_log(invalid_log)
            except RuntimeError as error:
                if "exactly one genuine terminal" not in str(error):
                    raise
            else:
                raise RuntimeError("Self-test accepted missing or duplicate terminal task outcomes.")

        # A real task failure is distinguishable from a skipped or cached task.
        validate_gradle_log(
            f"> Task {HOST_TASK} FAILED\n{OUTCOME_MARKER}FAILED\n"
            "There were failing tests.\nBUILD FAILED\n"
        )
        for non_execution in ("SKIPPED", "FROM-CACHE", "UP-TO-DATE", "NO-SOURCE"):
            try:
                validate_gradle_log(
                    f"{OUTCOME_MARKER}{non_execution}\nBUILD SUCCESSFUL\n"
                )
            except RuntimeError as error:
                if "did not execute" not in str(error):
                    raise
            else:
                raise RuntimeError(f"Self-test accepted non-executed host task outcome {non_execution}.")

        try:
            validate_gradle_log(
                f"{OUTCOME_MARKER}FAILED\n> Task :composeApp:compileKotlinMetadata FAILED\n"
                "There were failing tests.\nBUILD FAILED\n"
            )
        except RuntimeError as error:
            if "outside one isolated test-assertion outcome" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test allowed an unrelated Gradle task failure.")

        try:
            validate_gradle_log(
                f"{OUTCOME_MARKER}SUCCESS\nBUILD FAILED\n"
            )
        except RuntimeError as error:
            if "conflicts with the final build outcome" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test accepted a success marker with a failed build.")

        # A host-test failure cannot hide an unrelated Gradle task failure.
        mixed_log = (
            f"> Task {HOST_TASK} FAILED\n> Task :composeApp:compileKotlinMetadata FAILED\n"
            f"{OUTCOME_MARKER}FAILED\n"
            "There were failing tests.\nBUILD FAILED\n"
        )
        try:
            validate_gradle_log(mixed_log)
        except RuntimeError as error:
            if "outside one isolated test-assertion outcome" not in str(error):
                raise
        else:
            raise RuntimeError("Self-test allowed a mixed host-test and compilation failure.")

        try:
            validate_gradle_log("There were failing tests.\nBUILD FAILED\n")
        except RuntimeError as error:
            if "exactly one genuine terminal host-task outcome marker" not in str(error):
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
