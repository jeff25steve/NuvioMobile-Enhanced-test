#!/usr/bin/env python3
"""Summarize Media3 Gradle JUnit XML reports without changing test outcomes."""
import argparse
import glob
import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def summarize_root(root, source):
    if root.tag not in {"testsuite", "testsuites"}:
        raise ValueError(f"{source}: expected testsuite/testsuites root, got {root.tag!r}")
    cases = root.findall(".//testcase")
    if not cases:
        raise ValueError(f"{source}: contains no testcase records")
    failures = []
    skipped = 0
    for case in cases:
        name = case.get("name", "<unnamed>")
        classname = case.get("classname", "<unknown class>")
        for child in case:
            if child.tag in {"failure", "error"}:
                message = child.get("message")
                if not message:
                    message = (child.text or "").strip().splitlines()
                    message = message[0] if message else ""
                failures.append((classname, name, child.tag, message[:240]))
            elif child.tag == "skipped":
                skipped += 1
    return len(cases), failures, skipped


def render(reports, allow_empty=False):
    total = failed = skipped = 0
    details = []
    for path in reports:
        try:
            root = ET.parse(path).getroot()
            count, errors, skipped_count = summarize_root(root, path)
        except (ET.ParseError, OSError, ValueError) as error:
            raise ValueError(f"invalid JUnit report {path}: {error}") from error
        total += count
        failed += len(errors)
        skipped += skipped_count
        details.extend((path, *item) for item in errors)
    if not reports:
        if allow_empty:
            return "No JUnit XML reports were produced; inspect earlier validation/Gradle steps.\n"
        raise ValueError("no JUnit XML reports found")
    lines = [
        "### Media3 source-test report summary",
        "",
        f"- JUnit report files: **{len(reports)}**",
        f"- Test cases: **{total}**",
        f"- Failed/error cases: **{failed}**",
        f"- Skipped cases: **{skipped}**",
        "",
    ]
    if details:
        lines += ["#### Failed cases", ""]
        for path, classname, name, kind, message in details[:60]:
            lines.append(f"- `{classname}.{name}` ({kind}) — {message or 'no message'}")
            lines.append(f"  - Report: `{path}`")
        if len(details) > 60:
            lines.append(f"- … {len(details) - 60} additional failed cases remain in the downloadable JUnit artifacts.")
    else:
        lines.append("No failed or errored testcases were recorded.")
    return "\n".join(lines) + "\n"


def self_test():
    xml = ET.fromstring(
        '<testsuites><testsuite><testcase classname="A" name="ok"/>'
        '<testcase classname="B" name="broken"><failure message="assertion failed"/></testcase>'
        '<testcase classname="C" name="crashed"><error>provider unavailable</error></testcase>'
        '<testcase classname="D" name="ignored"><skipped/></testcase>'
        '</testsuite></testsuites>'
    )
    count, errors, skipped = summarize_root(xml, "fixture.xml")
    assert count == 4 and len(errors) == 2 and skipped == 1
    assert errors[0][2] == "failure" and errors[1][2] == "error"
    try:
        summarize_root(ET.fromstring("<testsuite/>"), "empty.xml")
    except ValueError:
        pass
    else:
        raise AssertionError("empty JUnit suite must be rejected")
    try:
        render([])
    except ValueError:
        pass
    else:
        raise AssertionError("empty report set must remain strict by default")
    assert "No JUnit XML reports were produced" in render([], allow_empty=True)
    try:
        summarize_root(ET.fromstring("<unexpected/>"), "wrong-root.xml")
    except ValueError:
        pass
    else:
        raise AssertionError("unexpected XML root must be rejected")
    print("PASS: Media3 JUnit summary self-tests (failure, error, skipped, strict/allowed empty and invalid root)")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--allow-empty", action="store_true")
    parser.add_argument("--reports", default="media3-source/libraries/*/buildout/test-results/testDebugUnitTest/TEST-*.xml")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    paths = sorted(glob.glob(args.reports, recursive=True))
    try:
        summary = render(paths, allow_empty=args.allow_empty)
    except ValueError as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print(summary, end="")
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with Path(summary_path).open("a", encoding="utf-8") as output:
            output.write(summary)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
