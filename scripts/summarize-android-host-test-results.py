#!/usr/bin/env python3
"""Create separate, failure-tolerant JUnit summaries for Android host and build logic tests."""
import argparse
import html
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def local_name(tag):
    return tag.rsplit("}", 1)[-1]


def clean(value, limit=240):
    return " ".join(value.split())[:limit]


def testcase_outcome(case):
    children = list(case)
    if any(local_name(node.tag) == "error" for node in children):
        return "errors"
    if any(local_name(node.tag) == "failure" for node in children):
        return "failures"
    if any(local_name(node.tag) == "skipped" for node in children):
        return "skipped"
    if any(local_name(node.tag) in ("flakyFailure", "flakyError") for node in children):
        return "flaky"
    return "passed"


def metadata_mismatches(root, relative_path):
    """Compare producer counters with testcase outcomes without double-counting nested suites."""
    mismatches = []
    for suite in (node for node in root.iter()
                  if local_name(node.tag) in ("testsuite", "testsuites")):
        cases = [node for node in suite.iter() if local_name(node.tag) == "testcase"]
        if not cases:
            continue
        observed = {key: sum(testcase_outcome(case) == key for case in cases)
                    for key in ("failures", "errors", "skipped")}
        observed["tests"] = len(cases)
        for key, actual in observed.items():
            declared = suite.attrib.get(key)
            if declared is None:
                continue
            try:
                expected = int(declared)
            except ValueError:
                mismatches.append(
                    f"{relative_path}: {local_name(suite.tag)} {key} has non-integer value {clean(declared)!r}"
                )
                continue
            if expected != actual:
                mismatches.append(
                    f"{relative_path}: {local_name(suite.tag)} {key} reports {expected} but observed {actual}"
                )
    return mismatches


def summarize(reports_dir, title, exclude_build_logic=False, display_prefix=""):
    files = sorted(reports_dir.rglob("*.xml")) if reports_dir.is_dir() else []
    if exclude_build_logic:
        files = [p for p in files if "buildSrc-test-results" not in p.relative_to(reports_dir).parts]
    total = failures = errors = skipped = flaky = 0
    failed_cases = []
    malformed = []
    mismatches = []
    for report in files:
        relative_path = "/".join(part for part in (display_prefix, report.relative_to(reports_dir).as_posix()) if part)
        try:
            root = ET.parse(report).getroot()
        except (ET.ParseError, OSError, UnicodeError) as exc:
            malformed.append(f"{relative_path}: {clean(str(exc))}")
            continue
        mismatches.extend(metadata_mismatches(root, relative_path))
        for case in (node for node in root.iter() if local_name(node.tag) == "testcase"):
            total += 1
            name = clean(case.attrib.get("name", "(unnamed test)"))
            classname = clean(case.attrib.get("classname", ""))
            identity = f"{classname} > {name}" if classname else name
            outcome = testcase_outcome(case)
            if outcome == "errors":
                errors += 1
                tags = ("error",)
                label = "error"
                fallback = "No error message supplied."
            elif outcome == "failures":
                failures += 1
                tags = ("failure",)
                label = "failure"
                fallback = "No failure message supplied."
            elif outcome == "skipped":
                skipped += 1
                continue
            elif outcome == "flaky":
                flaky += 1
                tags = ("flakyFailure", "flakyError")
                label = "flaky retry"
                fallback = "Failed on an earlier attempt."
            else:
                continue
            node = next(child for child in list(case) if local_name(child.tag) in tags)
            detail = clean(node.attrib.get("message", "") or node.text or fallback)
            failed_cases.append((identity, label, detail))
    passed = max(0, total - failures - errors - skipped - flaky)
    lines = [
        f"### {title}", "",
        f"- JUnit XML files discovered: **{len(files)}**",
        f"- Test cases: **{total}**", f"- Passed: **{passed}**",
        f"- Failed: **{failures}**", f"- Errors: **{errors}**",
        f"- Skipped: **{skipped}**", f"- Flaky retries: **{flaky}**",
        f"- Malformed XML files: **{len(malformed)}**", ""
    ]
    if failed_cases:
        lines += ["#### Failed, errored or flaky test cases", ""]
        lines += [f"- **{html.escape(name)}** ({kind}): {html.escape(detail)}"
                  for name, kind, detail in failed_cases[:50]]
        if len(failed_cases) > 50:
            lines.append(f"- … {len(failed_cases)-50} additional failing cases omitted.")
        lines.append("")
    if malformed:
        lines += [f"**Warning:** Summary is incomplete; {len(malformed)} malformed XML report(s) were excluded from testcase totals.", ""]
        lines += ["#### Reports that could not be parsed", ""]
        lines += [f"- {html.escape(item)}" for item in malformed] + [""]
    if mismatches:
        lines += [f"**Warning:** JUnit suite metadata disagrees with testcase elements in {len(mismatches)} comparison(s). Treat these totals as inconsistent until the raw XML is inspected.", ""]
        lines += ["#### JUnit metadata mismatches", ""]
        lines += [f"- {html.escape(item)}" for item in mismatches] + [""]
    if not files:
        lines += ["No JUnit XML reports were found. Check whether Gradle reached test execution.", ""]
    elif total == 0:
        lines += ["**Warning:** No testcase elements were found; this report cannot prove that the test task executed any tests.", ""]
    return "\n".join(lines)


def summarize_gradle_log(log_path):
    """Expose compiler/build failures when Gradle never produces JUnit XML."""
    if log_path is None:
        return ""
    if not log_path.is_file():
        return f"### Gradle execution diagnostics\n\n**Warning:** Gradle log not found: {html.escape(str(log_path))}\n"
    text = log_path.read_text(encoding="utf-8", errors="replace")
    failed_tasks = sorted(set(re.findall(r"^> Task (:[^\s]+) FAILED\s*$", text, re.MULTILINE)))
    pattern = re.compile(r"^e:\s+file:///(.+?):(\d+):(\d+)\s+(.+)$", re.MULTILINE)
    compiler_errors = []
    for match in pattern.finditer(text):
        source_path, line, column, message = match.groups()
        marker = "/NuvioMobile-Enhanced-test/"
        if marker in source_path:
            source_path = source_path.rsplit(marker, 1)[1]
        compiler_errors.append((source_path, line, column, clean(message)))
    outcome = "BUILD FAILED" if "BUILD FAILED" in text else ("BUILD SUCCESSFUL" if "BUILD SUCCESSFUL" in text else "not recorded")
    if not failed_tasks and not compiler_errors and outcome == "not recorded":
        return ""
    lines = ["### Gradle execution diagnostics", "", f"- Terminal build outcome: **{outcome}**"]
    if failed_tasks:
        lines.append("- Failed Gradle tasks: " + ", ".join(f"`{task}`" for task in failed_tasks))
    if compiler_errors:
        lines += ["", "#### Kotlin compiler diagnostics", ""]
        lines += [f"- `{html.escape(path)}:{line}:{column}` — {html.escape(message)}" for path, line, column, message in compiler_errors[:30]]
        if len(compiler_errors) > 30:
            lines.append(f"- … {len(compiler_errors) - 30} additional compiler diagnostics omitted.")
    lines.append("")
    return "\n".join(lines)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reports-dir", required=True, type=Path,
                        help="Collected composeApp Android host JUnit reports.")
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--gradle-log", type=Path, help="Gradle console log for failures before JUnit execution.")
    args = parser.parse_args()
    host = summarize(args.reports_dir, "Compose Android host regression tests", exclude_build_logic=True)
    build_logic = summarize(args.reports_dir / "buildSrc-test-results", "Gradle build-logic tests", display_prefix="buildSrc-test-results")
    report = "## Android regression test summary\n\n" + host + "\n" + build_logic
    gradle_diagnostics = summarize_gradle_log(args.gradle_log)
    if gradle_diagnostics:
        report += "\n" + gradle_diagnostics
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(report, encoding="utf-8")
    print(report, end="")
    return 0


if __name__ == "__main__":
    sys.exit(main())
