#!/usr/bin/env python3
"""Verify the executed official ExoPlayer host suite, not a stale report or skip."""
import json
import pathlib
import sys
import xml.etree.ElementTree as ET

FOCUS_CLASS = "androidx.media3.exoplayer.source.ProgressiveMediaPeriodTest"
FOCUS = {
    "seekToUs_outsideBufferAndFirstOpenFails_retriesLoadFromSeekPosition",
    "continueLoading_openFailsAfterExtractorRequestedSeek_retriesLoadFromRequestedPosition",
}
MIN_CASES = 10098
MIN_EXECUTED = 9932
MIN_CLASSES = 190
MAX_SKIPS = 166


def inspect(directory: pathlib.Path) -> dict:
    cases = {}
    for path in sorted(directory.glob("TEST-*.xml")):
        if path.is_symlink():
            raise ValueError("Unexpected linked XML")
        root = ET.parse(path).getroot()
        if root.tag != "testsuite":
            raise ValueError("Unexpected test report format")
        rows = root.findall("testcase")
        if int(root.get("tests", "-1")) != len(rows):
            raise ValueError("Incomplete test report")
        for attribute, child in (("failures", "failure"), ("errors", "error"), ("skipped", "skipped")):
            if int(root.get(attribute, "-1")) != sum(case.find(child) is not None for case in rows):
                raise ValueError("Inconsistent test report counters")
        for case in rows:
            key = (case.get("classname"), case.get("name"))
            if not all(key) or key in cases:
                raise ValueError("Missing or repeated test identity")
            outcome = "fail" if case.find("failure") is not None or case.find("error") is not None else (
                "skip" if case.find("skipped") is not None else "pass"
            )
            cases[key] = outcome
    counts = {
        "tests": len(cases),
        "passed": sum(value == "pass" for value in cases.values()),
        "skipped": sum(value == "skip" for value in cases.values()),
        "failed": sum(value == "fail" for value in cases.values()),
        "classes": len({key[0] for key in cases}),
        "focus_passed": all(cases.get((FOCUS_CLASS, name)) == "pass" for name in FOCUS),
    }
    counts["qualified"] = (
        counts["tests"] >= MIN_CASES
        and counts["passed"] >= MIN_EXECUTED
        and counts["skipped"] <= MAX_SKIPS
        and counts["failed"] == 0
        and counts["classes"] >= MIN_CLASSES
        and counts["focus_passed"]
    )
    return counts


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: verify-source-tests.py XML_DIRECTORY EVIDENCE_JSON")
    result = inspect(pathlib.Path(sys.argv[1]))
    pathlib.Path(sys.argv[2]).write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result, sort_keys=True))
    raise SystemExit(0 if result["qualified"] else 1)
