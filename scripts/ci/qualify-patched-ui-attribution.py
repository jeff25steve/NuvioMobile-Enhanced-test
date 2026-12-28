#!/usr/bin/env python3
"""Read-only baseline verification and isolated UI source notice qualification."""
from collections import Counter
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import stat
import sys
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

REPO = "jeff25steve/NuvioMobile-Enhanced-test"
BASE_HEAD = "cdc9e2d15751b3fe61d938beb92faee4953b6636"
RUN, JOB, ARTIFACT = 52233601142, 161526772824, 18026195489
TEST_RUN, TEST_JOB, TEST_ARTIFACT = 51993670236, 160757615485, 17930442408
TEST_HEAD = "6b46567fe0e43880b047d965db1070037b6fdc8c"
TEST_ZIP_SHA = "7f2793df74c5a1ef0c366ce4d14f9abbe7b84f4b5b0e60eb1e3a062e0a9f77e1"
ZIP_SHA = "0efd37786812e8e1a5e8358827128689ee4e29d81154ddc10cf20e1e845b85ca"
AAR_SHA = "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab"
AAR_BLOB = "6ca522abe745785ef62b6a06793ff1af87399c35"
LICENSE_BLOB = "d645695673349e3947e8e5ae42332d0ac3164cd7"
ROBOTO_LICENSE_BLOB = "261eeb9e9f8b2b4b0d119366dda99c6fd7d35c64"
SOURCE = {
    "libraries/ui/src/main/java/androidx/media3/ui/BidiUtils.java":
        "d3a5afa114bb55f1462e43f53bc355de3f2b45a1",
    "libraries/ui/src/test/java/androidx/media3/ui/BidiUtilsTest.java":
        "68c4c1430a2be5cd254af4beecd61fc97ca31bf6",
}
NOTICE = b" * Modified by Nuvio: backported AndroidX 72f611a96427a54dbd06961d31e984f2c3d6a42a."
FOCUS = {
    "containsRtl_nullInput_returnsFalse", "containsRtl_emptyString_returnsFalse",
    "containsRtl_ltrOnly_returnsFalse", "containsRtl_rtlOnly_returnsTrue",
    "containsRtl_mixedText_returnsTrue",
    "wrapText_plainText_wrapsEachLineWithUnicodeWrap",
    "wrapText_plainText_wrapsEachLineWithUnicodeWrap_crlf",
    "wrapText_spansArePreserved", "wrapText_crlf_spansArePreserved",
    "wrapText_asymmetricSuffixOnly_spansArePreserved",
    "wrapText_asymmetricPrefixOnlyMultiline_spansArePreserved",
    "wrapText_rtlFirstLineThenLtrLine_spansArePreserved",
    "wrapText_mixedCrlfAndLfWithEmptyLine_spansArePreserved",
    "wrapText_rtlDefaultLocaleAndExplicitDirectionalControls_forcesLtrContextAndPreservesSpans",
    "wrapText_paragraphSpans_arePreservedAtParagraphBoundaries",
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def blob(raw):
    return hashlib.sha1(f"blob {len(raw)}\0".encode() + raw).hexdigest()


def aar_identity(raw):
    require(len(raw) == 339229 and hashlib.sha256(raw).hexdigest() == AAR_SHA
            and blob(raw) == AAR_BLOB, "AAR identity mismatch")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def api(path):
    req = urllib.request.Request("https://api.github.com/repos/" + REPO + path,
                                 headers={"Authorization": "Bearer " + os.environ["GITHUB_TOKEN"],
                                          "Accept": "application/vnd.github+json"})
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=30) as result:
        return json.load(result)


def verify_metadata():
    run = api(f"/actions/runs/{RUN}")
    require(run["id"] == RUN and run["repository"]["id"] == 1400738910
            and run["head_repository"]["id"] == 1400738910
            and run["head_sha"] == BASE_HEAD and run["head_branch"] == "main-build-testing"
            and run["event"] == "push" and run["run_attempt"] == 1
            and run["conclusion"] == "success", "Prior run identity differs")
    jobs = api(f"/actions/runs/{RUN}/jobs?per_page=100")["jobs"]
    found = [j for j in jobs if j["id"] == JOB]
    require(len(found) == 1, "Missing prior exact host job")
    job = found[0]
    require(job["run_id"] == RUN and job["run_attempt"] == 1 and job["head_sha"] == BASE_HEAD
            and job["conclusion"] == "success", "Prior host job differs")
    for name in ("Run Android host regression tests", "Enforce no new Android host regression failures",
                 "Verify patched Media3 UI AAR for benchmark publication", "Upload patched Media3 UI AAR"):
        steps = [s for s in job["steps"] if s["name"] == name]
        require(len(steps) == 1 and steps[0]["conclusion"] == "success", "Prior step not successful: " + name)
    records = api(f"/actions/runs/{RUN}/artifacts?per_page=100")["artifacts"]
    found = [a for a in records if a["id"] == ARTIFACT]
    require(len(found) == 1, "Missing exact UI artifact")
    a = found[0]
    require(a["name"] == "nuvio-patched-media3-ui-1.11.1" and not a["expired"]
            and a["size_in_bytes"] == 316196 and a["digest"] == "sha256:" + ZIP_SHA,
            "Prior artifact record differs")
    link = a["workflow_run"]
    require(link["id"] == RUN and link["repository_id"] == 1400738910
            and link["head_repository_id"] == 1400738910 and link["head_sha"] == BASE_HEAD
            and link["head_branch"] == "main-build-testing", "Wrong artifact association")

    prior = api(f"/actions/runs/{TEST_RUN}")
    require(prior["id"] == TEST_RUN and prior["repository"]["id"] == 1400738910
            and prior["head_repository"]["id"] == 1400738910
            and prior["head_sha"] == TEST_HEAD and prior["head_branch"] == "ci/source-consequence"
            and prior["event"] == "pull_request" and prior["run_attempt"] == 1
            and prior["conclusion"] == "success", "Prior source-test run differs")
    jobs = api(f"/actions/runs/{TEST_RUN}/jobs?per_page=100")["jobs"]
    found = [j for j in jobs if j["id"] == TEST_JOB]
    require(len(found) == 1, "Missing prior exact UI test job")
    job = found[0]
    require(job["run_id"] == TEST_RUN and job["run_attempt"] == 1 and job["head_sha"] == TEST_HEAD
            and job["name"] == "Media3 host tests (formats)" and job["conclusion"] == "success",
            "Prior UI source-test job differs")
    for name in ("Checkout pinned custom Media3 source", "Apply reviewed Nuvio source patches",
                 "Run common, extractor, UI and ExoPlayer host tests",
                 "Verify host test reports after successful Gradle run", "Upload host test reports"):
        steps = [s for s in job["steps"] if s["name"] == name]
        require(len(steps) == 1 and steps[0]["conclusion"] == "success", "Prior source-test step: " + name)
    records = api(f"/actions/runs/{TEST_RUN}/artifacts?per_page=100")["artifacts"]
    found = [a for a in records if a["id"] == TEST_ARTIFACT]
    require(len(found) == 1, "Missing exact UI-test artifact")
    a = found[0]
    require(a["name"] == "media3-1.11.1-source-test-reports-formats" and not a["expired"]
            and a["size_in_bytes"] == 1767310 and a["digest"] == "sha256:" + TEST_ZIP_SHA,
            "Prior UI test artifact record differs")
    link = a["workflow_run"]
    require(link["id"] == TEST_RUN and link["repository_id"] == 1400738910
            and link["head_repository_id"] == 1400738910 and link["head_sha"] == TEST_HEAD
            and link["head_branch"] == "ci/source-consequence", "Wrong prior UI test artifact association")


def baseline(directory, output):
    files = list(Path(directory).iterdir())
    require(len(files) == 1 and files[0].is_file() and not files[0].is_symlink(), "Unexpected download")
    raw = files[0].read_bytes()
    require(len(raw) == 316196 and hashlib.sha256(raw).hexdigest() == ZIP_SHA, "Raw ZIP identity differs")
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        entries = z.infolist()
        require(len(entries) == 1 and entries[0].filename == "media3-ui-1.11.1.aar"
                and entries[0].file_size == 339229
                and not stat.S_ISLNK(entries[0].external_attr >> 16), "Unexpected ZIP inventory")
        aar = z.read(entries[0])
    aar_identity(aar)
    with Path(output).open("xb") as f:
        f.write(aar)


def add_notice(raw, expected):
    require(blob(raw) == expected, "Patched source preimage mismatch")
    lines = raw.splitlines(keepends=True)
    require(lines[:3] == [b"/*\n", b" * Copyright 2025 The Android Open Source Project\n", b" *\n"],
            "Unexpected notice position")
    lines[2] = NOTICE + b"\n"
    modified = b"".join(lines)
    require(len(modified.splitlines()) == len(raw.splitlines())
            and modified.replace(NOTICE + b"\n", b" *\n", 1) == raw,
            "Not an attribution-only source change")
    return modified


def prepare(source, license_path, roboto_license_path):
    source = Path(source)
    raw = Path(license_path).read_bytes()
    require(blob(raw) == LICENSE_BLOB and (source / "LICENSE").read_bytes() == raw,
            "Exact upstream Apache license differs")
    require(blob(Path(roboto_license_path).read_bytes()) == ROBOTO_LICENSE_BLOB,
            "Historical Roboto Apache license differs")
    font = (source / "libraries/ui/src/main/res/font/roboto_medium_numbers.ttf").read_bytes()
    require(len(font) == 3316 and blob(font) == "b61ac79ddf1fb7fe0b90370806f6da05ac2ef8b3"
            and hashlib.sha256(font).hexdigest() == "acbf6c59d8c5765ffa9af2a839249e2800e0b107aad4045cf5c070765fa29322",
            "Roboto font source differs")
    # Verify both preimages before changing either.
    changes = {source / p: add_notice((source / p).read_bytes(), expected)
               for p, expected in SOURCE.items()}
    for path, modified in changes.items():
        path.write_bytes(modified)
        print(f"Notice-only source: {path.name} {blob(modified)}")


def parse_tests(xmls):
    require(bool(xmls), "Missing UI JUnit XML")
    cases, focused, identities = Counter(), Counter(), Counter()
    for raw in xmls.values():
        require(len(raw) < 20_000_000, "Invalid UI JUnit XML size")
        root = ET.fromstring(raw)
        require(root.tag == "testsuite", "Not a JUnit suite")
        rows = root.findall("testcase")
        require(len(rows) == int(root.attrib["tests"]), "JUnit count mismatch")
        outcomes = Counter()
        for case in rows:
            tags = [x for x in ("failure", "error", "skipped") if case.find(x) is not None]
            require(len(tags) <= 1, "Ambiguous test outcome")
            state = tags[0] if tags else "pass"
            outcomes[state] += 1
            cases[state] += 1
            identities[(case.attrib["classname"], case.attrib["name"])] += 1
            if case.attrib["classname"] == "androidx.media3.ui.BidiUtilsTest":
                require(state == "pass", "Focused regression not passing")
                focused[case.attrib["name"]] += 1
        for tag, attr in (("failure", "failures"), ("error", "errors"), ("skipped", "skipped")):
            require(outcomes[tag] == int(root.attrib.get(attr, "0")), "JUnit outcome mismatch")
    require(cases["failure"] == cases["error"] == cases["skipped"] == 0, "UI source tests not all passing")
    require(cases["pass"] == 294 and len(identities) == 294 and all(n == 1 for n in identities.values()),
            "Complete UI source test inventory changed")
    require(focused == Counter({name: 1 for name in FOCUS}), "Focused BidiUtils tests incomplete")
    return identities


def prior_tests(directory):
    files = list(Path(directory).iterdir())
    require(len(files) == 1 and files[0].is_file() and not files[0].is_symlink(), "Unexpected UI-test download")
    raw = files[0].read_bytes()
    require(len(raw) == 1767310 and hashlib.sha256(raw).hexdigest() == TEST_ZIP_SHA, "Prior UI-test ZIP differs")
    xmls = {}
    prefix = "ui/buildout/test-results/testDebugUnitTest/"
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        for entry in z.infolist():
            if not entry.filename.startswith(prefix) or not entry.filename.endswith(".xml"):
                continue
            name = entry.filename[len(prefix):]
            require(name.startswith("TEST-") and name == PurePosixPath(name).name and "\\" not in name
                    and name not in xmls and not stat.S_ISLNK(entry.external_attr >> 16)
                    and entry.file_size < 20_000_000, "Unexpected prior UI XML entry")
            xmls[name] = z.read(entry)
    require(len(xmls) == 7, "Prior UI XML inventory differs")
    return parse_tests(xmls)


def tests(directory, oracle):
    xmls = {}
    for path in sorted(Path(directory).glob("TEST-*.xml")):
        require(path.is_file() and not path.is_symlink() and path.stat().st_size < 20_000_000,
                "Invalid UI JUnit XML")
        xmls[path.name] = path.read_bytes()
    current = parse_tests(xmls)
    require(current == prior_tests(oracle), "Exact prior UI testcase identities changed")
    print(json.dumps({"ui_cases": sum(current.values()), "focused_bidi_passed": len(FOCUS),
                      "exact_prior_test_identities": True}))


def compare(old, new):
    before, after = Path(old).read_bytes(), Path(new).read_bytes()
    aar_identity(before)
    aar_identity(after)
    require(before == after, "Candidate AAR not byte-identical")
    # Existing AAR has no license/NOTICE asset; research candidate keeps bytes identical.
    # App distribution needs its own exact LICENSE and UI-specific NOTICE.
    print(json.dumps({"whole_aar_identical": True, "size": len(after), "sha256": AAR_SHA,
                      "git_blob": AAR_BLOB}))


def self_test():
    sample = b"/*\n * Copyright 2025 The Android Open Source Project\n *\n */\nclass Test {}\n"
    result = add_notice(sample, blob(sample))
    require(result.count(b"\n") == sample.count(b"\n") and NOTICE in result, "Notice test failed")
    for bad, expected in ((sample, "wrong"), (sample.replace(b" *\n", b" * changed\n"), None)):
        try:
            add_notice(bad, expected or blob(bad))
        except ValueError:
            pass
        else:
            raise ValueError("Invalid source admitted")
    try:
        aar_identity(b"not an AAR")
    except ValueError:
        pass
    else:
        raise ValueError("Invalid AAR admitted")
    # Synthetic XML exercise of the exact complete-inventory and focused gate.
    root = ET.Element("testsuite", tests="294", failures="0", errors="0", skipped="0")
    for name in sorted(FOCUS):
        ET.SubElement(root, "testcase", classname="androidx.media3.ui.BidiUtilsTest", name=name)
    for i in range(294 - len(FOCUS)):
        ET.SubElement(root, "testcase", classname="synthetic.OtherTest", name=f"case{i}")
    require(sum(parse_tests({"synthetic": ET.tostring(root)}).values()) == 294,
            "Synthetic complete inventory rejected")
    # Same case count, but a duplicate hides one expected distinct case.
    root[-1].set("name", root[-2].attrib["name"])
    try:
        parse_tests({"synthetic": ET.tostring(root)})
    except ValueError:
        pass
    else:
        raise ValueError("Duplicate testcase admitted")
    print("Notice, AAR and exact test-inventory guard self-tests passed")


if __name__ == "__main__":
    cmd = sys.argv[1:]
    if cmd == ["--self-test"]:
        self_test()
    elif cmd == ["--verify-metadata"]:
        verify_metadata()
    elif len(cmd) == 3 and cmd[0] == "--baseline":
        baseline(*cmd[1:])
    elif len(cmd) == 4 and cmd[0] == "--prepare":
        prepare(*cmd[1:])
    elif len(cmd) == 2 and cmd[0] == "--verify-prior-tests":
        print("Verified prior UI cases:", sum(prior_tests(cmd[1]).values()))
    elif len(cmd) == 3 and cmd[0] == "--tests":
        tests(*cmd[1:])
    elif len(cmd) == 3 and cmd[0] == "--compare":
        compare(*cmd[1:])
    else:
        raise SystemExit("Invalid research operation")
