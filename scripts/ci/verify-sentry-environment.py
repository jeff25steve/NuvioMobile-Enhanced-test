#!/usr/bin/env python3
"""Verify the non-secret diagnostics label on a merged APK manifest.

Read XML from apkanalyzer's stdout; never print the manifest or its other
metadata. Verification does not initialise Sentry or contact any service.
"""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
ENVIRONMENTS = ("debug", "benchmark", "production")
MAX_MANIFEST_BYTES = 2 * 1024 * 1024


def verify(xml, expected, *, benchmark_app=False):
    if expected not in ENVIRONMENTS or len(xml) > MAX_MANIFEST_BYTES:
        return False
    try:
        root = ET.fromstring(xml)
    except ET.ParseError:
        return False
    if root.tag != "manifest":
        return False
    applications = root.findall("application")
    if len(applications) != 1:
        return False

    if benchmark_app:
        app = applications[0]
        if root.get("package") != "com.nuvio.media.benchmark":
            return False
        # Android defaults debuggable to false. Reject unresolvable values.
        if app.get(ANDROID + "debuggable", "false") != "false":
            return False
        profileable = app.findall("profileable")
        if len(profileable) != 1 or profileable[0].get(ANDROID + "shell") != "true":
            return False

    def values(name):
        return [
            item.get(ANDROID + "value")
            for item in applications[0].findall("meta-data")
            if item.get(ANDROID + "name") == name
        ]

    return (values("io.sentry.environment") == [expected]
            and values("io.sentry.auto-init") == ["false"])


def self_test():
    def manifest(environment, auto_init="false", extra=""):
        return f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
          <application>
            <meta-data android:name="io.sentry.environment" android:value="{environment}" />
            <meta-data android:name="io.sentry.auto-init" android:value="{auto_init}" />
            {extra}
          </application>
        </manifest>'''.encode()

    for expected in ENVIRONMENTS:
        assert verify(manifest(expected), expected)
        assert not verify(manifest(expected, "true"), expected)
        assert not verify(manifest("wrong"), expected)
        assert not verify(manifest(expected, extra=(
            '<meta-data android:name="io.sentry.environment" android:value="wrong"/>'
        )), expected)
    assert not verify(b"<manifest><application/></manifest>", "production")
    assert not verify(b"<manifest>", "debug")
    assert not verify(b"x" * (MAX_MANIFEST_BYTES + 1), "debug")
    app = manifest("benchmark").replace(
        b"<manifest ", b'<manifest package="com.nuvio.media.benchmark" '
    ).replace(b"<application>", b'<application><profileable android:shell="true"/>')
    assert verify(app, "benchmark", benchmark_app=True)
    assert verify(app.replace(b"<application>", b'<application android:debuggable="false">'),
                  "benchmark", benchmark_app=True)
    for invalid in (
        app.replace(b"media.benchmark", b"media"),
        app.replace(b"<application>", b'<application android:debuggable="true">'),
        app.replace(b'android:shell="true"', b'android:shell="false"'),
        app.replace(b"<profileable", b"<activity"),
        app.replace(b"<profileable", b'<profileable android:shell="false"/><profileable'),
    ):
        assert not verify(invalid, "benchmark", benchmark_app=True)
    print("PASS: variant environment and disabled Sentry auto-init manifest checks")


def apk_manifest(apk):
    """Use the installed Android SDK, never a downloaded third-party parser."""
    if not apk.is_file():
        return b""
    analyzer = shutil.which("apkanalyzer")
    if analyzer is None:
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        if sdk:
            candidates = sorted(Path(sdk).glob("cmdline-tools/*/bin/apkanalyzer"))
            analyzer = next((str(path) for path in reversed(candidates)
                             if path.is_file() and os.access(path, os.X_OK)), None)
    if analyzer is None:
        return b""
    try:
        # apkanalyzer works on this local APK only. Do not retain or print
        # any other manifest metadata even if the command fails.
        with subprocess.Popen([analyzer, "manifest", "print", str(apk)],
                              stdout=subprocess.PIPE, stderr=subprocess.DEVNULL) as process:
            try:
                output = process.communicate(timeout=30)[0]
            except subprocess.TimeoutExpired:
                process.kill()
                process.communicate()
                return b""
            return output if process.returncode == 0 else b""
    except OSError:
        return b""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("expected", choices=ENVIRONMENTS, nargs="?")
    parser.add_argument("--benchmark-app", action="store_true", help="also verify benchmark app identity and profiling flags")
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--apk", type=Path, help="read manifest from a local APK with apkanalyzer")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return
    if args.expected is None:
        parser.error("expected environment required")
    xml = apk_manifest(args.apk) if args.apk else sys.stdin.buffer.read(MAX_MANIFEST_BYTES + 1)
    if not verify(xml, args.expected, benchmark_app=args.benchmark_app):
        if args.benchmark_app:
            sys.exit("Invalid benchmark package, debug/profile flags or diagnostics metadata.")
        sys.exit("APK manifest has an invalid diagnostics environment or Sentry auto-init value.")
    print(f"Verified Sentry environment {args.expected} and disabled auto-init.")


if __name__ == "__main__":
    main()
