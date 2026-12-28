#!/usr/bin/env python3
"""Isolated synthetic-config R8 configuration-analyzer overhead qualification."""
import argparse
import io
import collections
import decimal
import hashlib
import json
import os
import pathlib
import re
import subprocess
import stat
import urllib.request
import unittest
import zipfile

R8_TASK = ":androidApp:minifyFullBenchmarkReleaseWithR8"
ASSEMBLE = ":androidApp:assembleFullBenchmarkRelease"
ANALYZER_PROPERTY = "android.experimental.r8.enableR8ConfigurationAnalyzer"
KOTLIN_TASKS = (":composeApp:compileAndroidMain", ":androidApp:compileFullBenchmarkReleaseKotlin")
MIN_SAVING_MS = 60_000
BASE_VERSION = "9.5.29"

# Exact already-qualified dependency AAR transport from the trusted main push.
REPO = "jeff25steve/NuvioMobile-Enhanced-test"
REPO_ID = 1400738910
UI_SOURCE_HEAD = "cdc9e2d15751b3fe61d938beb92faee4953b6636"
UI_RUN = 52233601142
UI_ARTIFACT = 18026195489
UI_NAME = "nuvio-patched-media3-ui-1.11.1"
UI_ARCHIVE_BYTES = 316196
UI_ARCHIVE_SHA = "0efd37786812e8e1a5e8358827128689ee4e29d81154ddc10cf20e1e845b85ca"
UI_AAR_SHA = "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab"
UI_AAR_BLOB = "6ca522abe745785ef62b6a06793ff1af87399c35"
UI_AAR_NAME = "media3-ui-1.11.1.aar"
MAX_API_BYTES = 4 * 1024 * 1024


class QualificationError(RuntimeError):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def github_json(path):
    if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("GITHUB_REPOSITORY") != REPO:
        raise QualificationError("Dependency proof requires the isolated repository Actions job")
    # Only these fixed GitHub API calls receive the read-only workflow token.
    request = urllib.request.Request("https://api.github.com/repos/" + REPO + path, headers={
        "Accept": "application/vnd.github+json",
        "Authorization": "Bearer " + os.environ["GITHUB_TOKEN"],
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "nuvio-r8-analyzer-research",
    })
    with urllib.request.build_opener(NoRedirect).open(request, timeout=30) as response:
        if response.status != 200:
            raise QualificationError("Unexpected GitHub API response")
        raw = response.read(MAX_API_BYTES + 1)
    if len(raw) > MAX_API_BYTES:
        raise QualificationError("GitHub API response outside bounds")
    return json.loads(raw)


def require_ui_metadata(run, artifact):
    association = artifact["workflow_run"]
    if (run["id"] != UI_RUN or run["head_sha"] != UI_SOURCE_HEAD
            or run["head_branch"] != "main-build-testing" or run["event"] != "push"
            or run["name"] != "Android Startup Profile Benchmark Builds"
            or run["status"] != "completed" or run["conclusion"] != "success"
            or run["run_attempt"] != 1
            or run["repository"]["id"] != REPO_ID or run["head_repository"]["id"] != REPO_ID
            or artifact["id"] != UI_ARTIFACT or artifact["name"] != UI_NAME
            or artifact["size_in_bytes"] != UI_ARCHIVE_BYTES or artifact["expired"] is not False
            or artifact["digest"] != f"sha256:{UI_ARCHIVE_SHA}"
            or association["id"] != UI_RUN or association["head_sha"] != UI_SOURCE_HEAD
            or association["head_branch"] != "main-build-testing"
            or association["repository_id"] != REPO_ID or association["head_repository_id"] != REPO_ID):
        raise QualificationError("Exact trusted dependency artifact provenance mismatch")


def verify_ui_source(root):
    # Both immutable commits must exist locally; no checkout or source rebuild.
    subprocess.run(["git", "cat-file", "-e", UI_SOURCE_HEAD + "^{commit}"], cwd=root, check=True)
    subprocess.run(["git", "diff", "--exit-code", "--quiet", UI_SOURCE_HEAD, "HEAD", "--",
                    "tools/media3", ".github/gradle/maven-central-mirror.init.gradle"], cwd=root, check=True)
    require_ui_metadata(github_json(f"/actions/runs/{UI_RUN}"),
                        github_json(f"/actions/artifacts/{UI_ARTIFACT}"))
    print("Verified exact trusted dependency run, artifact and unchanged source recipe.", flush=True)


def ui_archive_bytes(raw, archive_size, archive_sha, aar_sha, aar_blob):
    if len(raw) != archive_size or hashlib.sha256(raw).hexdigest() != archive_sha:
        raise QualificationError("Dependency artifact ZIP digest/size mismatch")
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        entries = archive.infolist()
        if (len(entries) != 1 or entries[0].filename != UI_AAR_NAME or entries[0].is_dir()
                or stat.S_ISLNK(entries[0].external_attr >> 16)
                or not 1 <= entries[0].file_size <= MAX_API_BYTES):
            raise QualificationError("Unexpected dependency artifact contents")
        aar = archive.read(entries[0])
    blob = hashlib.sha1(f"blob {len(aar)}".encode("ascii") + b"\x00" + aar).hexdigest()
    if hashlib.sha256(aar).hexdigest() != aar_sha or blob != aar_blob:
        raise QualificationError("Exact patched AAR bytes mismatch")
    return aar


def install_ui_archive(directory, destination):
    if not directory.is_dir() or directory.is_symlink():
        raise QualificationError("Dependency archive directory missing")
    children = list(directory.rglob("*"))
    if any(path.is_symlink() for path in children):
        raise QualificationError("Unexpected dependency archive symlink")
    files = [path for path in children if path.is_file()]
    if len(files) != 1 or files[0].stat().st_size != UI_ARCHIVE_BYTES:
        raise QualificationError("Expected one exact dependency ZIP")
    aar = ui_archive_bytes(files[0].read_bytes(), UI_ARCHIVE_BYTES, UI_ARCHIVE_SHA, UI_AAR_SHA, UI_AAR_BLOB)
    with destination.open("xb") as stream:
        stream.write(aar)
    print("Verified immutable ZIP and exact AAR SHA/Git blob; prepared transport only.", flush=True)


def mapping_version(path):
    if not path.is_file() or path.is_symlink() or path.stat().st_size == 0:
        raise QualificationError("R8 mapping missing")
    compiler = version = None
    with path.open(encoding="utf-8", errors="strict") as stream:
        for index, line in enumerate(stream):
            if index >= 32 or not line.startswith("#"):
                break
            if line.strip() == "# compiler: R8":
                compiler = "R8"
            match = re.fullmatch(r"# compiler_version: (\d+\.\d+\.\d+)", line.strip())
            if match:
                version = match[1]
    if compiler != "R8" or version is None:
        raise QualificationError("Expected stable R8 mapping header")
    return version


def profile_row(text, task):
    rows = re.findall(re.escape(task) + r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', text)
    if len(rows) != 1:
        raise QualificationError("Expected one actual task profile row")
    match = re.fullmatch(r"(?:(\d+)h\s*)?(?:(\d+)m\s*)?([\d,]+(?:\.\d+)?)s", rows[0][0])
    if not match:
        raise QualificationError("Unsupported profile duration format")
    seconds = decimal.Decimal(int(match[1] or "0") * 3600 + int(match[2] or "0") * 60)
    seconds += decimal.Decimal(match[3].replace(",", ""))
    return round(seconds * 1000), rows[0][1].strip()


def require_actual_profile(text, prepared):
    duration, status = profile_row(text, R8_TASK)
    if status or duration <= 0:
        raise QualificationError("R8 must actually execute, not reuse outputs")
    if prepared and any(profile_row(text, task)[1] != "UP-TO-DATE" for task in KOTLIN_TASKS):
        raise QualificationError("Task-only trial unexpectedly rebuilt Kotlin inputs")
    return duration


def inspect_apk(path):
    with zipfile.ZipFile(path) as archive:
        entries = archive.infolist()
        indexed = {entry.filename: entry for entry in entries}
        if len(entries) != len(indexed):
            raise QualificationError("Duplicate APK archive entry")
        dex = [entry for entry in entries if re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", entry.filename)]
        if not dex or not all(entry.file_size > 0 for entry in dex):
            raise QualificationError("APK contains no actual DEX output")
        for required in ("AndroidManifest.xml", "resources.arsc", "assets/dexopt/baseline.prof"):
            if required not in indexed or indexed[required].file_size <= 0:
                raise QualificationError("Required APK content missing")
        profile = indexed["assets/dexopt/baseline.prof"].file_size
        if profile >= 1572864:
            raise QualificationError("Packaged baseline profile exceeds Android limit")
        native = {}
        for entry in entries:
            if not entry.filename.startswith("lib/") or entry.is_dir():
                continue
            if not re.fullmatch(r"lib/arm64-v8a/[^/]+\.so", entry.filename):
                raise QualificationError("Expected arm64-only benchmark native libraries")
            with archive.open(entry) as stream:
                native[entry.filename] = hashlib.file_digest(stream, "sha256").hexdigest()
        if not native:
            raise QualificationError("No native libraries in APK")
        return {"apk_bytes": path.stat().st_size, "dex_files": len(dex),
                "dex_bytes": sum(entry.file_size for entry in dex),
                "resources_bytes": indexed["resources.arsc"].file_size,
                "profile_bytes": profile, "native": native}


def apk_payload(source):
    # Compare actual non-signature content and compression, not ZIP timestamps.
    with zipfile.ZipFile(source) as archive:
        entries = archive.infolist()
        if len({entry.filename for entry in entries}) != len(entries):
            raise QualificationError("Duplicate APK archive entry")
        result = {}
        for entry in entries:
            if entry.is_dir():
                continue
            if re.fullmatch(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", entry.filename, re.I):
                continue
            with archive.open(entry) as stream:
                result[entry.filename] = (entry.compress_type, entry.file_size,
                                          hashlib.file_digest(stream, "sha256").hexdigest())
        if not result:
            raise QualificationError("No APK payload")
        return result


def tool_capture(command, root):
    response = subprocess.run(command, cwd=root, check=False, capture_output=True, text=True)
    if response.returncode:
        raise QualificationError("APK verification command failed")
    return response.stdout.strip()


def debug_key():
    # The job is isolated and uses a benchmark-only Android debug keystore.
    # Reuse an existing one rather than overwrite any signing material.
    path = pathlib.Path(os.environ.get("ANDROID_USER_HOME", str(pathlib.Path.home() / ".android"))) / "debug.keystore"
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(["keytool", "-genkeypair", "-noprompt", "-keystore", str(path),
                        "-storetype", "PKCS12", "-storepass", "android", "-keypass", "android",
                        "-alias", "AndroidDebugKey", "-keyalg", "RSA", "-keysize", "2048",
                        "-validity", "10000", "-dname", "CN=Android Debug,O=Android,C=US"],
                       check=True)
    return path


def verify_apk(apk, root, key):
    sdk = pathlib.Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or "/nonexistent")
    analyzer = next(iter(sorted(sdk.glob("cmdline-tools/*/bin/apkanalyzer"), reverse=True)), None)
    if analyzer is None:
        raise QualificationError("SDK APK analyzer missing")
    signer = sdk / "build-tools/36.0.0/apksigner"
    facts = {name: tool_capture([str(analyzer), "manifest", name, str(apk)], root)
             for name in ("application-id", "min-sdk", "target-sdk", "debuggable")}
    manifest = tool_capture([str(analyzer), "manifest", "print", str(apk)], root)
    if (facts["application-id"] != "com.nuvio.media.benchmark" or facts["debuggable"] != "false"
            or "<profileable" not in manifest or 'android:shell="true"' not in manifest):
        raise QualificationError("Wrong benchmark APK manifest contract")
    verify_cmd = [str(signer), "verify", "--verbose", "--print-certs", str(apk)]
    verification = subprocess.run(verify_cmd, cwd=root, capture_output=True, text=True)
    if verification.returncode:
        # Match the existing bundle gate: recover only a genuinely unsigned
        # temporary APK, never replace an invalid existing certificate.
        unsigned = subprocess.run(["sh", "scripts/is-unsigned-apk-verification-output.sh"],
                                  cwd=root, input=verification.stdout + verification.stderr,
                                  text=True, capture_output=True)
        if unsigned.returncode:
            raise QualificationError("Unexpected APK signature verification failure")
        subprocess.run([str(signer), "sign", "--ks", str(key),
                        "--ks-key-alias", "AndroidDebugKey", "--ks-pass", "pass:android",
                        "--key-pass", "pass:android", str(apk)], cwd=root, check=True)
    certs = tool_capture(verify_cmd, root)
    digests = re.findall(r"certificate SHA-256 digest: ([0-9a-fA-F:]+)", certs)
    if len(digests) != 1:
        raise QualificationError("Expected one verified APK certificate")
    facts["signer"] = digests[0].lower()
    subprocess.run(["sh", "tools/media3/verify-apk-16k.sh", str(apk)], cwd=root, check=True)
    return facts


def class_outputs(root):
    # Compare emitted Kotlin/Java classfiles, not raw reports or Gradle caches.
    # This is corroborating input evidence, not a proof of every AGP R8 input.
    paths = (
        root / "composeApp/build/classes/kotlin",
        root / "androidApp/build/classes/kotlin",
        root / "androidApp/build/tmp/kotlin-classes/fullBenchmarkRelease",
        root / "androidApp/build/intermediates/javac/fullBenchmarkRelease",
    )
    files = {}
    counts = collections.Counter()
    for base in paths:
        if not base.is_dir():
            continue
        if base.is_symlink() or not base.resolve().is_relative_to(root.resolve()):
            raise QualificationError("Class output directory escapes checkout")
        for path in base.rglob("*"):
            if path.is_symlink():
                raise QualificationError("Unexpected symlink in class output")
            if path.is_file() and (path.suffix == ".class" or path.name.endswith(".kotlin_module")):
                rel = path.relative_to(root).as_posix()
                with path.open("rb") as stream:
                    files[rel] = hashlib.file_digest(stream, "sha256").hexdigest()
                counts[rel.split("/")[0]] += 1
    if counts["composeApp"] < 1000 or not counts["androidApp"]:
        raise QualificationError("Expected full application class outputs missing")
    return files


def timed_command(enabled, prepared):
    # Keep assemble in every invocation: the app chooses its arm64 benchmark ABI
    # from requested assemble task names. Only the R8 task is forced to rerun.
    targets = [R8_TASK, "--rerun", ASSEMBLE] if prepared else [":composeApp:clean", ":androidApp:clean", ASSEMBLE]
    return [
        "./gradlew", *targets,
        "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
        f"-P{ANALYZER_PROPERTY}={str(enabled).lower()}",
        "--no-build-cache", "--configuration-cache", "--no-daemon", "--console=plain",
        "--profile", "--max-workers=2", "--stacktrace",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
    ]


def fingerprint(file):
    with file.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def run_trial(root, label, enabled, prepared, key):
    profile_root = root / "build/reports/profile"
    old_profiles = set(profile_root.glob("profile-*.html"))
    mapping_root = root / "androidApp/build/outputs/mapping/fullBenchmarkRelease"
    report = mapping_root / "configanalyzer.html"
    mapping = mapping_root / "mapping.txt"
    apk_root = root / "androidApp/build/outputs/apk/full/benchmarkRelease"
    # Remove only prior output evidence, never dependency/cache or class inputs.
    # This proves the disabled run doesn't leave a stale analyzer report or APK.
    if prepared:
        for path in [report, mapping, *apk_root.glob("*.apk")]:
            if path.is_symlink() or not path.resolve().is_relative_to(root.resolve()):
                raise QualificationError("Unexpected qualification output path")
            if path.exists():
                path.unlink()
    print(f"Qualifying {label}", flush=True)
    subprocess.run(timed_command(enabled, prepared), cwd=root, check=True, timeout=1200)
    profiles = set(profile_root.glob("profile-*.html")) - old_profiles
    if len(profiles) != 1:
        raise QualificationError("Expected one fresh Gradle profile")
    profile = profiles.pop()
    if profile.stat().st_size > 16 * 1024 * 1024:
        raise QualificationError("Gradle profile outside bounds")
    elapsed = require_actual_profile(profile.read_text(encoding="utf-8"), prepared)
    if mapping_version(mapping) != BASE_VERSION or mapping.stat().st_size < 1000:
        raise QualificationError("Unexpected mapping/compiler version")
    if enabled:
        if not report.is_file() or report.is_symlink() or report.stat().st_size < 1000:
            raise QualificationError("Expected fresh enabled analyzer report")
    elif report.exists() or report.is_symlink():
        raise QualificationError("Disabled analyzer still emitted report")
    apks = list(apk_root.glob("*.apk"))
    if len(apks) != 1:
        raise QualificationError("Expected one fresh full benchmark APK")
    apk = apks[0]
    metrics = inspect_apk(apk)
    native = metrics.pop("native")
    facts = verify_apk(apk, root, key)
    subprocess.run(["python3", "scripts/ci/verify-sentry-environment.py", "benchmark",
                    "--benchmark-app", "--apk", str(apk)], cwd=root, check=True)
    classes = class_outputs(root)
    result = {"label": label, "analyzer_enabled": enabled, "r8_task_ms": elapsed,
              "analyzer_bytes": report.stat().st_size if enabled else 0,
              "class_output_files": len(classes), "native_files": len(native), **metrics}
    print(json.dumps(result, sort_keys=True), flush=True)
    # No raw app hashes, mapping/path lists, APK, or config report are published.
    evidence = (classes, native, facts, fingerprint(mapping), apk_payload(apk))
    return result, evidence


def require_unchanged(expected, observed):
    names = ("class_outputs_equal", "native_equal", "manifest_and_signer_equal",
             "mapping_equal", "apk_payload_and_compression_equal")
    checks = {name: before == after for name, before, after in zip(names, expected, observed)}
    if len(expected) != len(names) or len(observed) != len(names) or not all(checks.values()):
        print(json.dumps(checks, sort_keys=True), flush=True)
        raise QualificationError("Actual input/output equivalence failed")
    print(json.dumps(checks, sort_keys=True), flush=True)


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise QualificationError("Real qualification is isolated to Actions")
    properties = root / "local.properties"
    forbidden = ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64",
                 "SENTRY_AUTH_TOKEN", "SENTRY_ORG", "SENTRY_PROJECT")
    if properties.exists() or properties.is_symlink() or any(name in os.environ for name in forbidden):
        raise QualificationError("Qualification requires no actual runtime or release secrets")
    if any("com.android.tools.r8." in os.environ.get(name, "") or ANALYZER_PROPERTY in os.environ.get(name, "")
           for name in ("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "GRADLE_OPTS")):
        raise QualificationError("Unexpected inherited R8 options")
    with properties.open("x", encoding="utf-8") as stream:
        stream.write("NUVIO_SUPABASE_URL=https://example.invalid\n"
                     "NUVIO_SUPABASE_ANON_KEY=qualification-not-a-secret\n"
                     "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n")
    try:
        key = debug_key()
        initial, evidence = run_trial(root, "enabled-cold", True, False, key)
        disabled, observed = run_trial(root, "disabled-task-only", False, True, key)
        require_unchanged(evidence, observed)
        preliminary = initial["r8_task_ms"] - disabled["r8_task_ms"]
        if preliminary < MIN_SAVING_MS:
            print(json.dumps({"decision": "reject-minute-scale-screen",
                              "preliminary_delta_ms": preliminary,
                              "cold_vs_task_only_not_equivalent_timing": True}), flush=True)
            return
        enabled, observed = run_trial(root, "enabled-task-only", True, True, key)
        require_unchanged(evidence, observed)
        paired = enabled["r8_task_ms"] - disabled["r8_task_ms"]
        print(json.dumps({"decision": "promising-repeat-before-production" if paired >= MIN_SAVING_MS else "reject-minute-scale-screen",
                          "preliminary_delta_ms": preliminary,
                          "paired_task_only_delta_ms": paired,
                          "minimum_delta_ms": MIN_SAVING_MS,
                          "production_change": False}, sort_keys=True), flush=True)
    finally:
        properties.unlink()


class Tests(unittest.TestCase):
    def test_exact_dependency_zip_and_aar_bytes(self):
        def fixture(name):
            data = io.BytesIO()
            with zipfile.ZipFile(data, "w") as archive:
                archive.writestr(name, b"synthetic-aar")
            return data.getvalue()
        raw = fixture(UI_AAR_NAME)
        aar = b"synthetic-aar"
        digest = hashlib.sha256(raw).hexdigest()
        aar_digest = hashlib.sha256(aar).hexdigest()
        blob = hashlib.sha1(f"blob {len(aar)}".encode("ascii") + b"\x00" + aar).hexdigest()
        self.assertEqual(ui_archive_bytes(raw, len(raw), digest, aar_digest, blob), aar)
        with self.assertRaises(QualificationError):
            ui_archive_bytes(raw, len(raw), "0" * 64, aar_digest, blob)
        with self.assertRaises(QualificationError):
            ui_archive_bytes(raw, len(raw), digest, aar_digest, "0" * 40)
        other = fixture("../" + UI_AAR_NAME)
        with self.assertRaises(QualificationError):
            ui_archive_bytes(other, len(other), hashlib.sha256(other).hexdigest(), aar_digest, blob)

    def test_dependency_run_and_artifact_association_fail_closed(self):
        run = {"id": UI_RUN, "head_sha": UI_SOURCE_HEAD, "head_branch": "main-build-testing",
               "event": "push", "name": "Android Startup Profile Benchmark Builds",
               "status": "completed", "conclusion": "success", "run_attempt": 1,
               "repository": {"id": REPO_ID}, "head_repository": {"id": REPO_ID}}
        association = {"id": UI_RUN, "head_sha": UI_SOURCE_HEAD, "head_branch": "main-build-testing",
                       "repository_id": REPO_ID, "head_repository_id": REPO_ID}
        artifact = {"id": UI_ARTIFACT, "name": UI_NAME, "size_in_bytes": UI_ARCHIVE_BYTES,
                    "expired": False, "digest": f"sha256:{UI_ARCHIVE_SHA}", "workflow_run": association}
        require_ui_metadata(run, artifact)
        for bad in ({**artifact, "expired": True}, {**artifact, "digest": "sha256:" + "0" * 64},
                    {**artifact, "workflow_run": {**association, "head_sha": "0" * 40}}):
            with self.assertRaises(QualificationError):
                require_ui_metadata(run, bad)
        with self.assertRaises(QualificationError):
            require_ui_metadata({**run, "conclusion": "failure"}, artifact)

    def test_trial_command_same_optimization_and_forced_r8_only(self):
        on = timed_command(True, True)
        off = timed_command(False, True)
        self.assertEqual([x for x in on if not x.startswith(f"-P{ANALYZER_PROPERTY}=")],
                         [x for x in off if not x.startswith(f"-P{ANALYZER_PROPERTY}=")])
        self.assertEqual(on[1:4], [R8_TASK, "--rerun", ASSEMBLE])
        self.assertIn("--no-build-cache", on)
        self.assertNotIn(":composeApp:clean", on)
        self.assertIn(":composeApp:clean", timed_command(True, False))

    def test_profile_requires_actual_r8_and_up_to_date_kotlin(self):
        row = lambda task, status: f'<td>{task}</td><td class="numeric">4m 45.130s</td><td>{status}</td>'
        good = row(R8_TASK, "") + "".join(row(task, "UP-TO-DATE") for task in KOTLIN_TASKS)
        self.assertEqual(require_actual_profile(good, True), 285130)
        for bad in (good.replace("<td></td>", "<td>FROM-CACHE</td>"),
                    good.replace("UP-TO-DATE", ""), good + row(R8_TASK, "")):
            with self.assertRaises(QualificationError):
                require_actual_profile(bad, True)

    def test_exact_payload_distinguishes_content_and_compression_not_signatures(self):
        def fake(content, compression, signature):
            data = io.BytesIO()
            with zipfile.ZipFile(data, "w", compression=compression) as archive:
                archive.writestr("classes.dex", content)
                archive.writestr("META-INF/CERT.RSA", signature)
            data.seek(0)
            return apk_payload(data)
        first = fake(b"dex", zipfile.ZIP_DEFLATED, b"one")
        self.assertEqual(first, fake(b"dex", zipfile.ZIP_DEFLATED, b"two"))
        self.assertNotEqual(first, fake(b"changed", zipfile.ZIP_DEFLATED, b"one"))
        self.assertNotEqual(first, fake(b"dex", zipfile.ZIP_STORED, b"one"))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test", action="store_true")
    modes.add_argument("--run", action="store_true")
    modes.add_argument("--verify-ui-source", action="store_true")
    modes.add_argument("--install-ui-archive", nargs=2, type=pathlib.Path)
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__], exit=True)
    else:
        try:
            root = pathlib.Path(__file__).resolve().parents[2]
            if args.verify_ui_source:
                verify_ui_source(root)
            elif args.install_ui_archive:
                install_ui_archive(*args.install_ui_archive)
            else:
                execute(root)
        except (QualificationError, subprocess.SubprocessError, OSError, zipfile.BadZipFile, KeyError, TypeError, ValueError) as exc:
            message = str(exc) if isinstance(exc, QualificationError) else "Build or verification command failed"
            parser.exit(1, f"Qualification failed: {message}\n")
