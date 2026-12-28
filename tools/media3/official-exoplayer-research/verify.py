#!/usr/bin/env python3
"""Fail closed on unrelated test failures, Maven graph or public API changes."""
import hashlib
import io
import json
import pathlib
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

GAV = ("androidx.media3", "media3-exoplayer", "1.11.1")
SOURCE = "8c6678b657ede1e7883fc164ef73ed483c7796c3"
PATCH_SHA256 = "458776b312dac55bc825e5c97b6f5fa187738ab065405a46e0fe301eeae00654"
TEST_CLASS = "androidx.media3.exoplayer.source.ProgressiveMediaPeriodTest"
TEST_NAMES = {
    "seekToUs_outsideBufferAndFirstOpenFails_retriesLoadFromSeekPosition",
    "continueLoading_openFailsAfterExtractorRequestedSeek_retriesLoadFromRequestedPosition",
}
# Exact unpatched hosted failures, not just any exception/assertion. Truth's
# iterable comparison may report ComparisonFailureWithFacts at the first
# chained assertion (389), and AssertionErrorWithFacts for the second.
EXPECTED_RED = {
    "seekToUs_outsideBufferAndFirstOpenFails_retriesLoadFromSeekPosition": (
        389, "com.google.common.truth.ComparisonFailureWithFacts",
        ("expected    : 3", "but was     : 4", "iterable was: [0, 2269, 101674, 2269]"),
    ),
    "continueLoading_openFailsAfterExtractorRequestedSeek_retriesLoadFromRequestedPosition": (
        470, "com.google.common.truth.AssertionErrorWithFacts",
        ("expected      : [0, 5000, 5000]", "but was       : [0, 5000, 100]"),
    ),
}
TARGET_CLASS = "androidx/media3/exoplayer/source/ProgressiveMediaPeriod$ExtractingLoadable.class"


def require(condition, message):
    if not condition:
        raise SystemExit("FAIL: " + message)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def test_results(directory, phase):
    cases = []
    for path in sorted(directory.glob("TEST-*.xml")):
        root = ET.parse(path).getroot()
        require(root.tag == "testsuite", "unexpected test result format")
        cases.extend(root.findall("testcase"))
    require(cases, "no actual test cases")
    focus = [c for c in cases if c.get("classname") == TEST_CLASS and c.get("name") in TEST_NAMES]
    require(len(focus) == 2 and {c.get("name") for c in focus} == TEST_NAMES, "missing exact upstream tests")
    failed = [c for c in cases if c.find("failure") is not None or c.find("error") is not None]
    if phase == "red":
        require(len(cases) == 2 and len(failed) == 2, "baseline failed for a different reason")
        for case in focus:
            line, assertion_type, fragments = EXPECTED_RED[case.get("name")]
            failure = case.find("failure")
            require(failure is not None and case.find("error") is None
                    and failure.get("type") == assertion_type,
                    "baseline was not the expected Truth assertion failure")
            detail = failure.text or ""
            require(f"ProgressiveMediaPeriodTest.java:{line}" in detail
                    and all(fragment in detail for fragment in fragments),
                    "baseline did not reproduce the exact stale byte positions")
    else:
        require(not failed and all(c.find("skipped") is None for c in focus),
                "candidate did not pass the full Exo host test suite and both target tests")
        # Official pinned source contains 189 Exo test classes. A conservative
        # floor rejects truncated/missing reports without inventing exact counts.
        executed = [c for c in cases if c.find("skipped") is None]
        require(len({(c.get("classname"), c.get("name")) for c in executed}) >= 1_000
                and len({c.get("classname") for c in executed}) >= 100,
                "candidate did not execute the full ExoPlayer host suite")
    return {"tests": len(cases), "failures": len(failed),
            "skips": sum(c.find("skipped") is not None for c in cases)}


def pom_signature(path):
    tree = ET.parse(path).getroot()
    ns = {"m": "http://maven.apache.org/POM/4.0.0"}
    get = lambda node, key: node.findtext("m:" + key, default="", namespaces=ns)
    gav = tuple(get(tree, k) for k in ("groupId", "artifactId", "version"))
    require(gav == GAV and get(tree, "packaging") == "aar", "unexpected Maven coordinate")
    def dep_signature(dep):
        exclusions = sorted((get(e, "groupId"), get(e, "artifactId"))
                            for e in dep.findall("m:exclusions/m:exclusion", ns))
        return (get(dep, "groupId"), get(dep, "artifactId"), get(dep, "version"),
                get(dep, "type") or "jar", get(dep, "scope") or "compile",
                get(dep, "classifier"), get(dep, "optional") or "false", tuple(exclusions))
    return sorted(dep_signature(dep) for dep in tree.findall("m:dependencies/m:dependency", ns))


def module_signature(path):
    data = json.loads(path.read_text())
    component = data.get("component", {})
    require((component.get("group"), component.get("module"), component.get("version")) == GAV,
            "unexpected Gradle module coordinate")
    # Artifact bytes, sizes and digests intentionally change; variants and
    # dependency/capability attributes must not.
    return sorted((v["name"], {k: v[k] for k in v if k != "files"})
                  for v in data["variants"])


def verify_module_artifact(path, aar):
    data = json.loads(path.read_text())
    records = [f for variant in data["variants"] for f in variant.get("files", [])
               if f.get("name") == aar.name]
    require(records, "module metadata does not identify the actual AAR")
    for record in records:
        require(record.get("url") == aar.name and record.get("size") == aar.stat().st_size,
                "module metadata names unexpected artifact bytes")
        require(record.get("sha256") == digest(aar), "module metadata AAR SHA-256 mismatch")


def noncode_payload(aar):
    with zipfile.ZipFile(aar) as z:
        outer = {name: hashlib.sha256(z.read(name)).hexdigest()
                 for name in z.namelist() if name != "classes.jar" and not name.endswith("/")}
        with zipfile.ZipFile(io.BytesIO(z.read("classes.jar"))) as classes_jar:
            inner = {name: hashlib.sha256(classes_jar.read(name)).hexdigest()
                     for name in classes_jar.namelist() if not name.endswith((".class", "/"))}
    return outer, inner


def classes(aar):
    with zipfile.ZipFile(aar) as z:
        raw = z.read("classes.jar")
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        entries = {name: hashlib.sha256(z.read(name)).hexdigest()
                   for name in z.namelist() if name.endswith(".class")}
    require(entries, "AAR classes.jar is empty")
    return raw, entries


def abi(jar, names):
    javap = shutil.which("javap")
    require(javap, "JDK javap not installed")
    out = []
    for start in range(0, len(names), 75):
        batch = [n.removesuffix(".class").replace("/", ".") for n in names[start:start + 75]]
        result = subprocess.run([javap, "-classpath", str(jar), "-protected", "-s", *batch],
                                check=True, text=True, capture_output=True)
        out.append(result.stdout)
    return "".join(out)


def artifact(directory, source):
    require(source == SOURCE, "unexpected official source commit")
    prefix = "media3-exoplayer-1.11.1."
    candidate = directory / "repository/androidx/media3/media3-exoplayer/1.11.1"
    reference = directory / "reference"
    for suffix in ("aar", "pom", "module"):
        require((candidate / (prefix + suffix)).is_file(), "missing candidate " + suffix)
        require((reference / (prefix + suffix)).is_file(), "missing published reference " + suffix)
    require(pom_signature(candidate / (prefix + "pom")) == pom_signature(reference / (prefix + "pom")),
            "published dependency POM graph changed")
    require(module_signature(candidate / (prefix + "module")) == module_signature(reference / (prefix + "module")),
            "published Gradle variant metadata changed")
    for repo in (candidate, reference):
        verify_module_artifact(repo / (prefix + "module"), repo / (prefix + "aar"))
    require(noncode_payload(candidate / (prefix + "aar")) == noncode_payload(reference / (prefix + "aar")),
            "AAR or classes.jar non-code payload differs from the published artifact; investigate")
    old_raw, old = classes(reference / (prefix + "aar"))
    new_raw, new = classes(candidate / (prefix + "aar"))
    require(old.keys() == new.keys(), "class inventory changed")
    require(TARGET_CLASS in old and old[TARGET_CLASS] != new[TARGET_CLASS],
            "actual patched ExtractingLoadable bytecode is unchanged")
    with tempfile.TemporaryDirectory() as temp:
        lhs, rhs = pathlib.Path(temp) / "old.jar", pathlib.Path(temp) / "new.jar"
        lhs.write_bytes(old_raw)
        rhs.write_bytes(new_raw)
        names = sorted(old)
        require(abi(lhs, names) == abi(rhs, names), "public/protected JVM API changed")
    manifest = {
        "official_source_commit": SOURCE, "source_patch_sha256": PATCH_SHA256,
        "gav": ":".join(GAV), "candidate_aar_sha256": digest(candidate / (prefix + "aar")),
        "published_reference_aar_sha256": digest(reference / (prefix + "aar")),
        "candidate_pom_sha256": digest(candidate / (prefix + "pom")),
        "candidate_module_sha256": digest(candidate / (prefix + "module")),
        "target_class_old_sha256": old[TARGET_CLASS], "target_class_new_sha256": new[TARGET_CLASS],
        "classes": len(old), "bytecode_changed_classes": sum(old[k] != new[k] for k in old),
        "red": test_results(directory / "old-tests", "red"),
        "green": test_results(directory / "final-tests", "green"),
    }
    (directory / "qualification.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(json.dumps(manifest, indent=2))


def downloaded(directory):
    manifest = json.loads((directory / "qualification.json").read_text())
    require(manifest.get("official_source_commit") == SOURCE
            and manifest.get("source_patch_sha256") == PATCH_SHA256
            and manifest.get("gav") == ":".join(GAV),
            "unexpected candidate qualification provenance")
    candidate = directory / "repository/androidx/media3/media3-exoplayer/1.11.1"
    prefix = "media3-exoplayer-1.11.1."
    for suffix in ("aar", "pom", "module"):
        require(digest(candidate / (prefix + suffix)) == manifest.get(f"candidate_{suffix}_sha256"),
                "downloaded candidate artifact/metadata differs from qualification")
    verify_module_artifact(candidate / (prefix + "module"), candidate / (prefix + "aar"))
    print("PASS: exact qualified AAR and Maven metadata retained for app consumption.")


if __name__ == "__main__":
    if sys.argv[1] == "tests":
        print(test_results(pathlib.Path(sys.argv[3]), sys.argv[2]))
    elif sys.argv[1] == "artifact":
        artifact(pathlib.Path(sys.argv[2]), sys.argv[3])
    elif sys.argv[1] == "downloaded":
        downloaded(pathlib.Path(sys.argv[2]))
    else:
        raise SystemExit("unknown mode")
