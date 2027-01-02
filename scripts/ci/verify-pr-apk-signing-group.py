#!/usr/bin/env python3
"""Verify same-run APK signing and package identities for a split PR group."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

DEBUG_APP_ID = "com.nuviodebug.com"
PROFILE_APP_ID = "com.nuvio.media.benchmark"
TEST_ID = "com.nuvio.android.baselineprofile"
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
SIGNER = re.compile(r"^(?:Signer .*|V[0-9]+(?:\.[0-9]+)? Signer:.*) certificate SHA-256 digest: ([0-9a-fA-F]{64})$", re.M)


def require(condition):
    if not condition:
        raise ValueError("APK group signing or identity rejected")


def tool_output(*args):
    result = subprocess.run(args, capture_output=True, text=True, timeout=120)
    require(result.returncode == 0)
    return result.stdout


def verify_apk(path, signer, analyzer, expected_app, expected_target=None):
    require(not any(p.is_symlink() for p in (path, *path.parents)))
    require(path.is_file() and path.stat().st_size > 0)
    data = tool_output(str(signer), "verify", "--verbose", "--print-certs", str(path))
    counts = re.findall(r"^Number of signers:\s*([0-9]+)$", data, re.M)
    require(counts == ["1"])
    certs = {digest.lower() for digest in SIGNER.findall(data)}
    require(len(certs) == 1)
    app = tool_output(analyzer, "manifest", "application-id", str(path)).strip()
    require(app == expected_app)
    if expected_target is not None:
        xml = tool_output(analyzer, "manifest", "print", str(path))
        require(len(xml.encode("utf-8")) <= 2 * 1024**2)
        manifest = ET.fromstring(xml)
        require(manifest.tag == "manifest" and manifest.get("package") == expected_app)
        instrumentation = manifest.findall("instrumentation")
        require(len(instrumentation) == 1
                and instrumentation[0].get(ANDROID_NS + "targetPackage") == expected_target)
    return certs.pop()


def apk_paths(module, flavor, variant):
    directory = Path(module) / "build/outputs/apk" / flavor / variant
    require(not any(p.is_symlink() for p in (directory, *directory.parents)))
    if not directory.exists():
        return []
    require(directory.is_dir())
    paths = []
    for path in directory.rglob("*"):
        require(not path.is_symlink() and (path.is_dir() or path.is_file()))
        if path.suffix.casefold() == ".apk":
            # AGP emits the selected APKs at the variant root. Reject an
            # unexpected nested/signing-unchecked APK, while allowing normal
            # baselineProfiles/*.dm and output metadata.
            require(path.is_file() and path.parent == directory and path.suffix == ".apk")
            paths.append(path)
    return sorted(paths)


def verify_group(group):
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    signer = sdk / "build-tools/36.0.0/apksigner"
    analyzer = shutil.which("apkanalyzer")
    if not analyzer:
        candidates = sorted(sdk.glob("cmdline-tools/*/bin/apkanalyzer"))
        analyzer = str(candidates[-1]) if candidates else ""
    require(signer.is_file() and os.access(signer, os.X_OK) and analyzer)
    entries = []
    if group == "debug":
        for flavor, flag in (("full", "RUN_FULL"), ("playstore", "RUN_PLAYSTORE")):
            require(os.environ.get(flag) in ("true", "false"))
            paths = apk_paths("androidApp", flavor, "debug")
            if os.environ[flag] == "true":
                require(len(paths) == 1)
                entries.extend((path, DEBUG_APP_ID, None) for path in paths)
            else:
                require(not paths)
    elif group == "profile":
        for flavor in ("full", "playstore"):
            capture_apps = apk_paths("androidApp", flavor, "nonMinifiedRelease")
            capture_tests = apk_paths("baselineProfile", flavor, "nonMinifiedRelease")
            benchmark_tests = apk_paths("baselineProfile", flavor, "benchmarkRelease")
            # Preserve the exact existing capture pair and required benchmark
            # instrumentation artifact. A benchmark app is optional on this PR
            # lane, but if produced it must use the same isolated identity/key.
            require(len(capture_apps) == len(capture_tests) == len(benchmark_tests) == 1)
            benchmark_apps = apk_paths("androidApp", flavor, "benchmarkRelease")
            require(len(benchmark_apps) <= 1)
            entries.extend((path, PROFILE_APP_ID, None)
                           for path in capture_apps + benchmark_apps)
            entries.extend((path, TEST_ID, TEST_ID) for path in capture_tests + benchmark_tests)
    else:
        require(False)
    require(entries)
    certs = {verify_apk(path, signer, analyzer, expected_app, expected_target)
             for path, expected_app, expected_target in entries}
    require(len(certs) == 1)
    print(f"Verified APK group={group} count={len(entries)} signer_sha256={certs.pop()}")


def main():
    try:
        require(len(sys.argv) == 2)
        verify_group(sys.argv[1])
    except (OSError, KeyError, ValueError, subprocess.SubprocessError, ET.ParseError):
        print("APK group signing or identity verification failed.", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
