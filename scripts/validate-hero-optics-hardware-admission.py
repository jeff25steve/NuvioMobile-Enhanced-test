#!/usr/bin/env python3
"""Fail-closed, research-only admission checks for the isolated hero optical device test.

Inputs are the actual APK's manifest as printed by SDK apkanalyzer, and the
unmodified stdout of adb shell am instrument -w -r. The caller must separately
validate the exact APK SHA, signature, artifact metadata, ADB return code, and
the diagnostic frame files; this script does not install or run anything.
"""
import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID = "{http://schemas.android.com/apk/res/android}"
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
HELPER_ACTIVITIES = frozenset({
    "androidx.test.core.app.InstrumentationActivityInvoker$BootstrapActivity",
    "androidx.test.core.app.InstrumentationActivityInvoker$EmptyActivity",
    "androidx.test.core.app.InstrumentationActivityInvoker$EmptyFloatingActivity",
})
PRODUCTION_PACKAGES = {"com.nuvio.media", "com.nuvio.media.benchmark", "com.nuviodebug.com"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def a(element, name, default=None):
    return element.get(ANDROID + name, default)


def fqcn(name, package):
    require(bool(name), "component name missing")
    if name.startswith("."):
        return package + name
    return package + "." + name if "." not in name else name


def read_bounded(path, limit=2 * 1024 * 1024):
    with Path(path).open("rb") as stream:
        data = stream.read(limit + 1)
    require(len(data) <= limit, "evidence input exceeds bound")
    return data.decode("utf-8", errors="strict")


def validate_manifest(raw, package, activity):
    require(package not in PRODUCTION_PACKAGES and
            re.fullmatch(r"com\.nuvio(?:\.[a-z][a-z0-9_]*)*\.research", package) is not None,
            "expected package must identify only the isolated research application")
    require(activity.startswith("com.nuvio.app.features.home.components."),
            "expected activity must be the exact synthetic hero fixture class")
    require("<!DOCTYPE" not in raw.upper() and "<!ENTITY" not in raw.upper(),
            "external or embedded XML declarations are not allowed")
    manifest = ET.fromstring(raw)
    require(manifest.tag == "manifest" and manifest.get("package") == package,
            "APK manifest package mismatch")
    require(a(manifest, "sharedUserId") is None, "shared UID forbidden")
    require(not any(manifest.findall(tag) for tag in ("permission-tree", "permission-group", "queries")),
            "unexpected permission definitions or package-visibility query")
    require(manifest.get("split") is None and a(manifest, "isSplitRequired") in (None, "false"),
            "split APK is not a standalone self-instrumenting artifact")
    instrumentation = manifest.findall("instrumentation")
    require(len(instrumentation) == 1, "exactly one instrumentation required")
    inst = instrumentation[0]
    require(fqcn(a(inst, "name"), package) == RUNNER and a(inst, "targetPackage") == package,
            "not the expected self-instrumenting AndroidJUnitRunner APK")
    require(a(inst, "targetProcesses") in (None, package), "unexpected instrumentation process scope")

    # AndroidX Core can define one signature-only package-local receiver
    # permission. Permit it only if the definition really is signature-only.
    # No Android/system/other package permission is granted by this fixture.
    receiver_permission = package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
    definitions = manifest.findall("permission")
    require(len(definitions) <= 1, "unexpected manifest permission definitions")
    if definitions:
        definition = definitions[0]
        require(a(definition, "name") == receiver_permission and
                a(definition, "protectionLevel") in ("signature", "0x00000002", "0x2", "2"),
                "only same-package signature receiver permission is allowed")
    permissions = [a(e, "name") for e in manifest
                   if e.tag.startswith("uses-permission")]
    require(len(permissions) == len(set(permissions)), "duplicate permission")
    require(all(p == receiver_permission for p in permissions) and
            (not permissions or bool(definitions)),
            "APK requests a network/device/other permission")

    apps = manifest.findall("application")
    require(len(apps) == 1, "exactly one application required")
    app = apps[0]
    require(a(app, "name") in (None, "android.app.Application"), "non-bare Application")
    require(a(app, "appComponentFactory") in (None, "androidx.core.app.CoreComponentFactory"),
            "unexpected component factory")
    require(a(app, "testOnly") == "true", "APK not test-only")
    require(a(app, "debuggable") == "true", "research APK must be debuggable for private evidence extraction")
    require(a(app, "allowBackup") == "false", "APK backup not disabled")
    require(a(app, "hardwareAccelerated") == "true", "hardware acceleration not explicit")
    require(a(app, "process") in (None, package), "unexpected app process")
    require(a(app, "zygotePreloadName") is None, "unexpected zygote preload")
    require(a(app, "backupAgent") is None, "custom backup agent forbidden")
    require(a(app, "manageSpaceActivity") is None, "unexpected manage-space activity")
    for flag in ("persistent", "directBootAware"):
        require(a(app, flag) in (None, "false"), "unexpected application flag " + flag)
    for tag in ("provider", "service", "receiver", "activity-alias"):
        require(not app.findall(tag), "unexpected packaged " + tag + " component")

    actual_activities = []
    for element in app.findall("activity"):
        name = fqcn(a(element, "name"), package)
        require(name == activity or name in HELPER_ACTIVITIES,
                "unexpected packaged activity: " + name)
        require(a(element, "exported") == "false",
                "fixture/runner activity must be nonexported: " + name)
        require(a(element, "process") in (None, package), "unexpected activity process")
        require(a(element, "hardwareAccelerated") in (None, "true"), "software-only activity")
        if name == activity:
            require(not element.findall("intent-filter"), "fixture activity has public intent filters")
            require(a(element, "enabled") in (None, "true"), "fixture activity disabled")
        actual_activities.append(name)
    require(len(actual_activities) == len(set(actual_activities)) and activity in actual_activities,
            "synthetic activity missing or duplicate")
    return {"package": package, "runner": RUNNER, "testOnly": True,
            "permissions": permissions, "activities": sorted(actual_activities)}


def manifest_diagnostics(raw, package, activity):
    """Bounded structural witness: never print arbitrary attribute or metadata values."""
    require("<!DOCTYPE" not in raw.upper() and "<!ENTITY" not in raw.upper(),
            "external or embedded XML declarations are not allowed")
    manifest = ET.fromstring(raw)
    def component_name(element):
        name = a(element, "name")
        return fqcn(name, package) if name else None

    def flag(element, name):
        value = a(element, name)
        return value if value in ("true", "false") else ("absent" if value is None else "other")

    receiver_permission = package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
    definitions = manifest.findall("permission")
    permissions = [a(e, "name") for e in manifest if e.tag.startswith("uses-permission")]
    instrumentation = manifest.findall("instrumentation")
    apps = manifest.findall("application")
    report = {
        "packageMatches": manifest.tag == "manifest" and manifest.get("package") == package,
        "sharedUidAbsent": a(manifest, "sharedUserId") is None,
        "forbiddenManifestElements": {tag: len(manifest.findall(tag))
                                      for tag in ("permission-tree", "permission-group", "queries")},
        "standalone": manifest.get("split") is None and a(manifest, "isSplitRequired") in (None, "false"),
        "instrumentationCount": len(instrumentation),
        "instrumentationMatches": len(instrumentation) == 1 and
            component_name(instrumentation[0]) == RUNNER and a(instrumentation[0], "targetPackage") == package and
            a(instrumentation[0], "targetProcesses") in (None, package),
        "permissionDefinitionCount": len(definitions),
        "permissionDefinitionsAllowed": len(definitions) <= 1 and all(
            a(e, "name") == receiver_permission and
            a(e, "protectionLevel") in ("signature", "0x00000002", "0x2", "2") for e in definitions),
        "permissionRequestCount": len(permissions),
        "permissionRequestsAllowed": len(permissions) == len(set(permissions)) and
            all(p == receiver_permission for p in permissions) and (not permissions or bool(definitions)),
        "applicationCount": len(apps),
    }
    if len(apps) == 1:
        app = apps[0]
        activities = app.findall("activity")
        names = [component_name(e) for e in activities]
        report.update({
            "bareApplication": a(app, "name") in (None, "android.app.Application"),
            "componentFactoryAllowed": a(app, "appComponentFactory") in (None, "androidx.core.app.CoreComponentFactory"),
            "applicationFlags": {name: flag(app, name) for name in
                                 ("testOnly", "debuggable", "allowBackup", "hardwareAccelerated", "persistent", "directBootAware")},
            "applicationProcessAllowed": a(app, "process") in (None, package),
            "forbiddenApplicationAttributesAbsent": {name: a(app, name) is None for name in
                                                     ("zygotePreloadName", "backupAgent", "manageSpaceActivity")},
            "forbiddenComponents": {tag: len(app.findall(tag)) for tag in
                                    ("provider", "service", "receiver", "activity-alias")},
            "activityCount": len(activities),
            "fixturePresentOnce": names.count(activity) == 1,
            "uniqueActivities": len(names) == len(set(names)),
            "unknownActivities": sum(name != activity and name not in HELPER_ACTIVITIES for name in names),
            "exportedOrUnspecifiedActivities": sum(a(e, "exported") != "false" for e in activities),
            "unexpectedActivityProcesses": sum(a(e, "process") not in (None, package) for e in activities),
            "softwareOnlyActivities": sum(a(e, "hardwareAccelerated") not in (None, "true") for e in activities),
            "fixtureIntentFilters": sum(len(e.findall("intent-filter")) for e in activities if component_name(e) == activity),
            "disabledFixtures": sum(a(e, "enabled") not in (None, "true") for e in activities if component_name(e) == activity),
        })
    return report


def validate_signer_certificate_rows(lines):
    """Exact Android 17 apksigner single-V2 certificate rows (not a signature verifier)."""
    require(len(lines) == 4, "unexpected certificate row count")
    require(lines[0] == "V2 Signer: certificate DN: C=US, O=Android, CN=Android Debug",
            "expected one exact Android Debug certificate subject")
    for line, label, size in zip(lines[1:], ("SHA-256", "SHA-1", "MD5"), (64, 40, 32)):
        require(re.fullmatch(r"V2 Signer: certificate " + label + r" digest: [0-9a-f]{" + str(size) + r"}", line)
                is not None, "malformed certificate digest row: " + label)
    return lines[1].rsplit(" ", 1)[1]


def validate_signature(raw):
    """Require successful verifier's exact verbose single-V2 debug signer output.

    Caller must independently require apksigner verify exit zero and exact APK
    SHA; text alone is not cryptographic verification.
    """
    lines = raw.splitlines()
    require(bool(lines) and lines[0] == "Verifies", "missing successful signature verification")
    # Android 17 release CLI emits the following scheme summary in this order;
    # V3.2 is present in newer CLI source. Reject all other scheme/signer rows.
    require(len(lines) > 8, "truncated verbose signature verification")
    require(lines[1] in ("Verified using v1 scheme (JAR signing): false",
                         "Verified using v1 scheme (JAR signing): true"),
            "unexpected v1 verification row")
    require(lines[2:5] == [
        "Verified using v2 scheme (APK Signature Scheme v2): true",
        "Verified using v3 scheme (APK Signature Scheme v3): false",
        "Verified using v3.1 scheme (APK Signature Scheme v3.1): false",
    ], "expected verified V2 and no V3 signing scheme")
    cursor = 5
    if lines[cursor] == "Verified using v3.2 scheme (APK Signature Scheme v3.2): false":
        cursor += 1
    require(lines[cursor:cursor + 3] == [
        "Verified using v4 scheme (APK Signature Scheme v4): false",
        "Verified for SourceStamp: false",
        "Number of signers: 1",
    ], "unexpected v4/source stamp or multiple signers")
    cursor += 3
    require(len(lines) == cursor + 9, "unexpected extra/missing signer rows")
    digest = validate_signer_certificate_rows(lines[cursor:cursor + 4])
    key_lines = lines[cursor + 4:]
    require(key_lines[0] == "V2 Signer: key algorithm: RSA", "unexpected debug signer key algorithm")
    match = re.fullmatch(r"V2 Signer: key size \(bits\): ([1-9][0-9]{0,4})", key_lines[1])
    require(match is not None and int(match.group(1)) >= 2048, "unexpected debug signer key size")
    for line, label, size in zip(key_lines[2:], ("SHA-256", "SHA-1", "MD5"), (64, 40, 32)):
        require(re.fullmatch(r"V2 Signer: public key " + label + r" digest: [0-9a-f]{" + str(size) + r"}", line)
                is not None, "malformed public key digest row: " + label)
    return {"verifiedScheme": "V2", "signerCount": 1, "certificateSha256": digest}


def validate_result(raw, expected):
    require(expected and len(expected) == len(set(expected)), "expected tests must be unique")
    require(all(re.fullmatch(r"[A-Za-z_$][\w.$]*#[A-Za-z_$][\w$]*", test)
                for test in expected), "invalid expected test identity")
    wanted = set(expected)
    starts = set()
    passed = set()
    active = None
    status = {}
    finished = False
    result_phase = False
    final_stream = False
    summary = []
    for line in raw.splitlines():
        if line.startswith(("INSTRUMENTATION_FAILED", "INSTRUMENTATION_ABORTED")):
            raise ValueError("runner failed/aborted")
        if finished:
            require(not line.strip(), "output after terminal instrumentation code")
            continue
        if line.startswith("INSTRUMENTATION_STATUS: "):
            require(not result_phase, "test status after final result")
            key, sep, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
            require(sep and key in {"id", "numtests", "current", "class", "test", "stream"} and key not in status,
                    "malformed, unexpected, or duplicate status field")
            status[key] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            require(not result_phase, "test code after final result")
            code = line.removeprefix("INSTRUMENTATION_STATUS_CODE: ")
            require(code in ("0", "1"), "failed, ignored, or unexpected status code: " + code)
            require(status.get("id") == "AndroidJUnitRunner" and
                    status.get("numtests") == str(len(wanted)) and
                    "class" in status and "test" in status and
                    not any(k in status for k in ("stack", "shortMsg", "Error")),
                    "test status missing identity/count or contains failure")
            identity = status["class"] + "#" + status["test"]
            require(identity in wanted, "unexpected test identity: " + identity)
            if code == "1":
                require(active is None and identity not in starts and
                        status.get("current") == str(len(starts) + 1),
                        "duplicate or out-of-order test start")
                starts.add(identity)
                active = identity
            else:
                require(active == identity and identity not in passed and
                        status.get("current") == str(len(starts)),
                        "test completion without matching start")
                passed.add(identity)
                active = None
            status = {}
        elif line.startswith("INSTRUMENTATION_RESULT: "):
            require(not status and active is None, "partial test status before final result")
            result_phase = True
            key, sep, value = line.removeprefix("INSTRUMENTATION_RESULT: ").partition("=")
            require(sep and key == "stream" and not final_stream,
                    "unexpected final result field or duplicate final stream")
            final_stream = True
            if value:
                summary.append(value)
        elif line.startswith("INSTRUMENTATION_CODE: "):
            require(result_phase and final_stream and not status and active is None,
                    "terminal result before completed tests")
            require(line == "INSTRUMENTATION_CODE: -1", "runner final code not RESULT_OK")
            finished = True
        elif line.startswith("INSTRUMENTATION_"):
            raise ValueError("unknown instrumentation protocol line")
        elif result_phase:
            summary.append(line)
        # Non-protocol continuation lines in per-test streams are diagnostic
        # only; never use their human-readable content to count a test.
    require(finished and starts == wanted and passed == wanted and active is None,
            "missing or incomplete exact test outcomes")
    summary_matches = [line.strip() for line in summary
                       if re.fullmatch(r"OK \([0-9]+ tests?\)", line.strip())]
    require(summary_matches == [f"OK ({len(wanted)} {'test' if len(wanted) == 1 else 'tests'})"],
            "JUnit final stream does not confirm exact passing count")
    require(not any("FAILURES!!!" in line or "Tests run:" in line for line in summary),
            "JUnit final stream contains failure")
    return {"passed": sorted(passed), "count": len(passed), "runnerResult": -1}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_subparsers(dest="mode", required=True)
    manifest = modes.add_parser("manifest")
    manifest.add_argument("--file", required=True)
    manifest.add_argument("--package", required=True)
    manifest.add_argument("--activity", required=True)
    manifest.add_argument("--diagnose", action="store_true")
    signature = modes.add_parser("signature")
    signature.add_argument("--file", required=True)
    result = modes.add_parser("result")
    result.add_argument("--file", required=True)
    result.add_argument("--test", action="append", required=True)
    args = parser.parse_args()
    try:
        raw = read_bounded(args.file)
        if args.mode == "manifest":
            if args.diagnose:
                print("HERO-HARDWARE MANIFEST SHAPE " + json.dumps(manifest_diagnostics(raw, args.package, args.activity), sort_keys=True), flush=True)
            output = validate_manifest(raw, args.package, args.activity)
        elif args.mode == "signature":
            output = validate_signature(raw)
        else:
            output = validate_result(raw, args.test)
    except (OSError, UnicodeError, ET.ParseError, ValueError) as error:
        print("HOLD: " + str(error), file=sys.stderr)
        return 1
    print(json.dumps(output, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
