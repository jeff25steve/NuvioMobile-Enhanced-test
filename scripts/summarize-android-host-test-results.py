#!/usr/bin/env python3
"""Create a concise, failure-tolerant summary from Gradle JUnit XML reports."""
import argparse
import html
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

def local_name(tag):
    return tag.rsplit("}", 1)[-1]

def clean(value, limit=240):
    return " ".join(value.split())[:limit]

def summarize(reports_dir):
    files = sorted(reports_dir.rglob("*.xml")) if reports_dir.is_dir() else []
    total = failures = errors = skipped = 0
    failed_cases = []
    malformed = []
    for report in files:
        try:
            root = ET.parse(report).getroot()
        except (ET.ParseError, OSError) as exc:
            malformed.append(f"{report.relative_to(reports_dir).as_posix()}: {clean(str(exc))}")
            continue
        for case in (node for node in root.iter() if local_name(node.tag) == "testcase"):
            total += 1
            name = clean(case.attrib.get("name", "(unnamed test)"))
            classname = clean(case.attrib.get("classname", ""))
            identity = f"{classname} > {name}" if classname else name
            children = list(case)
            failed = [node for node in children if local_name(node.tag) == "failure"]
            errored = [node for node in children if local_name(node.tag) == "error"]
            omitted = [node for node in children if local_name(node.tag) == "skipped"]
            if errored:
                errors += 1
                node = errored[0]
                detail = clean(node.attrib.get("message", "") or node.text or "No error message supplied.")
                failed_cases.append((identity, "error", detail))
            elif failed:
                failures += 1
                node = failed[0]
                detail = clean(node.attrib.get("message", "") or node.text or "No failure message supplied.")
                failed_cases.append((identity, "failure", detail))
            elif omitted:
                skipped += 1
    passed = max(0, total - len(failed_cases) - skipped)
    lines = [
        "## Android host regression test summary", "",
        f"- JUnit XML files discovered: **{len(files)}**",
        f"- Test cases: **{total}**", f"- Passed: **{passed}**",
        f"- Failed: **{failures}**", f"- Errors: **{errors}**",
        f"- Skipped: **{skipped}**", f"- Malformed XML files: **{len(malformed)}**", ""
    ]
    if failed_cases:
        lines += ["### Failing test cases", ""]
        lines += [f"- **{html.escape(name)}** ({kind}): {html.escape(detail)}"
                  for name, kind, detail in failed_cases[:50]]
        if len(failed_cases) > 50:
            lines.append(f"- … {len(failed_cases)-50} additional failing cases omitted.")
        lines.append("")
    if malformed:
        lines += [f"**Warning:** Summary is incomplete; {len(malformed)} malformed XML report(s) were excluded from testcase totals.", ""]
        lines += ["### Reports that could not be parsed", ""]
        lines += [f"- {html.escape(item)}" for item in malformed] + [""]
    if not files:
        lines += ["No JUnit XML reports were found. Check whether Gradle reached test execution.", ""]
    elif total == 0:
        lines += ["No testcase elements were found in the discovered reports.", ""]
    return "\n".join(lines)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reports-dir", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    report = summarize(args.reports_dir)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(report, encoding="utf-8")
    print(report, end="")
    return 0

if __name__ == "__main__":
    sys.exit(main())
