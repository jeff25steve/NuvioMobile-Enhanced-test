#!/usr/bin/env python3
"""Isolated task-scoped actual R8 work/GC measurement and gated replay."""
import argparse
import collections
import decimal
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import time
import unittest
import zipfile

BASE_VERSION = "9.5.29"
R8_TASK = ":androidApp:minifyFullBenchmarkReleaseWithR8"
GC_PAUSE_THRESHOLD_MS = 60_000
class QualificationError(RuntimeError):
    pass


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


def profile_task_ms(text, task=R8_TASK):
    rows = re.findall(re.escape(task) + r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', text)
    if len(rows) != 1 or rows[0][1].strip():
        raise QualificationError("Expected actual non-cached R8 task profile")
    match = re.fullmatch(r"(?:(\d+)h\s*)?(?:(\d+)m\s*)?([\d,]+(?:\.\d+)?)s", rows[0][0])
    if not match:
        raise QualificationError("Unsupported R8 duration format")
    seconds = decimal.Decimal(int(match[1] or "0") * 3600 + int(match[2] or "0") * 60)
    seconds += decimal.Decimal(match[3].replace(",", ""))
    return round(seconds * 1000)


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



def payload_manifest(path):
    with zipfile.ZipFile(path) as archive:
        result = {}
        for entry in archive.infolist():
            if entry.is_dir() or re.fullmatch(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", entry.filename):
                continue
            if entry.filename in result:
                raise QualificationError("Duplicate APK payload entry")
            with archive.open(entry) as stream:
                result[entry.filename] = hashlib.file_digest(stream, "sha256").hexdigest()
        return result


def decide_replay(metrics):
    # Direct pause elimination cannot save more than all observed stop-the-world GC.
    # Other mutator/collector CPU interactions are not bounded by this number.
    # Reject a speculative replay when the directly measured opportunity is small.
    return metrics["gc_pause_ms"] >= GC_PAUSE_THRESHOLD_MS


def recorder_metrics(log, *, fixture=False):
    markers = re.findall(r"(?m)^NUVIO_R8_RUNTIME=(\{[^\n]*\})$", log)
    if len(markers) != 1:
        raise QualificationError("Expected one terminal task-scoped runtime observation")
    data = json.loads(markers[0])
    fields = {"wall_ms", "cpu_ms", "gc_pause_ms", "gc_pauses", "jit_ms", "samples", "r8_samples",
              "r8_buckets", "processors", "max_heap_bytes", "collector"}
    if set(data) != fields:
        raise QualificationError("Invalid runtime observation schema")
    ints = fields - {"r8_buckets", "collector"}
    if any(type(data[k]) is not int or data[k] < 0 for k in ints):
        raise QualificationError("Invalid runtime counter")
    buckets = {"graph", "ir", "shaking", "naming", "dex", "cf", "kotlin", "other"}
    if (set(data["r8_buckets"]) != buckets or
            any(type(n) is not int or n < 0 for n in data["r8_buckets"].values()) or
            sum(data["r8_buckets"].values()) != data["r8_samples"] or
            data["r8_samples"] > data["samples"] or data["gc_pause_ms"] > data["wall_ms"] or
            data["wall_ms"] <= 0 or data["processors"] < 1 or data["max_heap_bytes"] <= 0 or
            data["collector"] not in ("parallel", "g1", "other")):
        raise QualificationError("Inconsistent runtime counters")
    if not fixture and (data["r8_samples"] < 100 or data["collector"] == "other"):
        raise QualificationError("R8 sampling did not establish in-process observation")
    return data


def run_command(root, command, log, *, fixture=False, require_compiler_reuse=False):
    env = os.environ.copy()
    if any("com.android.tools.r8." in env.get(name, "") for name in
           ("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "GRADLE_OPTS")):
        raise QualificationError("Unexpected inherited R8 JVM options")
    profile_root = root/"build/reports/profile"
    old_profiles = set(profile_root.glob("profile-*.html"))
    started = time.monotonic()
    with log.open("w") as stream:
        result = subprocess.run(command, cwd=root, env=env, stdout=stream, stderr=subprocess.STDOUT,
                                check=False, timeout=1200)
    if log.stat().st_size > 64*1024*1024:
        raise QualificationError("Runtime log outside qualification bounds")
    raw = log.read_text(encoding="utf-8", errors="replace")
    print(json.dumps({"gradle_exit": result.returncode, "invocation_ms": round((time.monotonic()-started)*1000),
                      "has_build_failure": "FAILURE: Build failed" in raw,
                      "has_oom": "OutOfMemoryError" in raw or "Java heap space" in raw}), flush=True)
    if result.returncode:
        raise QualificationError("Actual Gradle qualification invocation failed")
    metrics = recorder_metrics(raw, fixture=fixture)
    print(json.dumps(metrics, sort_keys=True), flush=True)
    if not fixture:
        fresh = set(profile_root.glob("profile-*.html"))-old_profiles
        if len(fresh) != 1 or next(iter(fresh)).stat().st_size > 16*1024*1024:
            raise QualificationError("Expected bounded fresh Gradle profile")
        profile = next(iter(fresh)).read_text(encoding="utf-8")
        actual_ms = profile_task_ms(profile)
        print(json.dumps({"gradle_r8_task_ms_including_recorder": actual_ms}), flush=True)
        if require_compiler_reuse:
            rows = re.findall(r':composeApp:compileAndroidMain</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', profile)
            if len(rows) != 1 or rows[0][1].strip() != "UP-TO-DATE":
                raise QualificationError("Candidate compiler task was not up-to-date")
            print(json.dumps({"candidate_compose_compiler":"UP-TO-DATE"}), flush=True)
    return metrics


def gradle_args(root, gc):
    return ["--no-build-cache", "--no-configuration-cache", "--no-daemon", "--console=plain",
            "--profile", "--max-workers=2", "--stacktrace",
            "--init-script", str(root/"scripts/gradle/qualify-r8-runtime.init.gradle"),
            "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+"+gc,
            "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"]


def fixture(root):
    with tempfile.TemporaryDirectory(prefix="r8-recorder-fixture-") as tmp:
        work = pathlib.Path(tmp)
        (work/"settings.gradle").write_text("rootProject.name = 'r8-recorder-fixture'\ninclude ':androidApp'\n")
        project = work/"androidApp"
        project.mkdir()
        (project/"build.gradle").write_text("tasks.register('minifyFullBenchmarkReleaseWithR8') { doLast { System.gc() } }\n")
        command = [str(root/"gradlew"), "-p", str(work), R8_TASK] + gradle_args(root, "UseParallelGC")
        metrics = run_command(root, command, work/"fixture.log", fixture=True)
        if metrics["collector"] != "parallel" or not metrics["gc_pauses"]:
            raise QualificationError("Expected actual parallel collector pause in fixture")


def snapshot(root, key):
    mapping = root/"androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt"
    if mapping_version(mapping) != BASE_VERSION:
        raise QualificationError("Unexpected R8 compiler version")
    apks = list((root/"androidApp/build/outputs/apk/full/benchmarkRelease").glob("*.apk"))
    if len(apks) != 1:
        raise QualificationError("Expected one benchmark APK")
    apk = apks[0]
    facts = verify_apk(apk, root, key)
    metrics = inspect_apk(apk)
    native = metrics.pop("native")
    with mapping.open("rb") as stream:
        mapping_digest = hashlib.file_digest(stream, "sha256").hexdigest()
    result = (class_outputs(root), payload_manifest(apk), mapping_digest, native, facts)
    print(json.dumps({"class_outputs": len(result[0]), "apk_payload_entries": len(result[1]),
                      "native_files": len(native), **metrics}, sort_keys=True), flush=True)
    return result


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true" or (root/"local.properties").exists() or (root/"local.properties").is_symlink():
        raise QualificationError("Requires a fresh isolated synthetic Actions checkout")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Tracked checkout is not clean")
    subprocess.run(["python3", "scripts/ci/prepare-host-runtime-properties.py"], cwd=root, check=True)
    key = debug_key()
    distribution = ["-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore"]
    with tempfile.TemporaryDirectory(prefix="r8-runtime-qualify-") as tmp:
        work = pathlib.Path(tmp)
        baseline = run_command(root, ["./gradlew", ":androidApp:assembleFullBenchmarkRelease"] +
                               distribution + gradle_args(root, "UseParallelGC"), work/"baseline.log")
        if baseline["collector"] != "parallel":
            raise QualificationError("Expected existing parallel collector")
        old = snapshot(root, key)
        if not decide_replay(baseline):
            print(json.dumps({"candidate_executed": False, "reason": "sub_minute_gc_pause_upper_bound"}), flush=True)
            return
        # --rerun is scoped only to R8, not --rerun-tasks. Compilation stays
        # untouched, and normal assemble consumes the actual new R8 outputs.
        candidate = run_command(root, ["./gradlew", R8_TASK, "--rerun", ":androidApp:assembleFullBenchmarkRelease"] +
                                 distribution + gradle_args(root, "UseG1GC"), work/"candidate.log", require_compiler_reuse=True)
        if candidate["collector"] != "g1":
            raise QualificationError("Expected G1 candidate collector")
        new = snapshot(root, key)
        if new != old:
            raise QualificationError("Candidate changed exact compiler/APK payload or mapping identity")
        print(json.dumps({"candidate_executed": True, "exact_outputs": True,
                          "observed_r8_wall_ms_saved": baseline["wall_ms"]-candidate["wall_ms"]}), flush=True)


class Tests(unittest.TestCase):
    def metrics(self):
        return {"wall_ms": 300_000, "cpu_ms": 1_000_000, "gc_pause_ms": 59_999, "gc_pauses": 40,
                "jit_ms": 4_000, "samples": 2000, "r8_samples": 1000,
                "r8_buckets": {k: (1000 if k=="ir" else 0) for k in
                               ("graph", "ir", "shaking", "naming", "dex", "cf", "kotlin", "other")},
                "processors": 4, "max_heap_bytes": 6*1024**3, "collector": "parallel"}

    def test_expensive_replay_requires_minute_bound(self):
        m=self.metrics()
        self.assertFalse(decide_replay(m))
        m["gc_pause_ms"]=60_000
        self.assertTrue(decide_replay(m))

    def test_recorder_is_one_strict_aggregate(self):
        m=self.metrics()
        log="NUVIO_R8_RUNTIME="+json.dumps(m)
        self.assertEqual(recorder_metrics(log),m)
        for bad in ("",log+"\n"+log,log.replace('"r8_samples": 1000','"r8_samples": 1001')):
            with self.assertRaises(QualificationError):
                recorder_metrics(bad)

    def test_payload_manifest_not_signature(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=pathlib.Path(tmp)/"test.apk"
            with zipfile.ZipFile(p, "w") as z:
                z.writestr("classes.dex",b"code")
                z.writestr("META-INF/CERT.SF",b"signature")
                z.writestr("META-INF/services/example",b"service")
            self.assertEqual(set(payload_manifest(p)),{"classes.dex","META-INF/services/example"})


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    modes=parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test",action="store_true")
    modes.add_argument("--gradle-fixture",action="store_true")
    modes.add_argument("--run",action="store_true")
    args=parser.parse_args()
    root=pathlib.Path(__file__).resolve().parents[2]
    if args.self_test:
        unittest.main(argv=[__file__])
    else:
        try:
            if args.gradle_fixture: fixture(root)
            else: execute(root)
        except (QualificationError, OSError, subprocess.SubprocessError, ValueError):
            parser.exit(1,"R8 runtime qualification failed; inspect bounded stage diagnostics.\n")
