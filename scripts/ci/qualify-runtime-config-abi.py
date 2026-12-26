#!/usr/bin/env python3
"""Isolated Android compiler-cache qualification for stable configuration ABI."""
import argparse
import hashlib
import io
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import time
import tarfile
import unittest
from unittest import mock
import zipfile

APP_TASK = ":composeApp:compileAndroidMain"
CONFIG_TASK = ":runtimeConfig:compileAndroidMain"
VALUES = {
    "one": ("https://qualification-one.example.invalid", "synthetic-abi-key-one"),
    "two": ("https://qualification-two.example.invalid", "synthetic-abi-key-two"),
}


class QualificationError(RuntimeError):
    pass


def segment(text, first, last):
    if text.count(first) != 1 or text.count(last) != 1:
        raise QualificationError("Original runtime configuration anchors changed")
    start = text.index(first)
    end = text.index(last)
    if start >= end:
        raise QualificationError("Unexpected runtime configuration ordering")
    return text[start:end]


def separate_config(compose, settings):
    if 'include(":runtimeConfig")' in settings:
        raise QualificationError("Runtime configuration module already present")
    generator = segment(compose, "abstract class GenerateRuntimeConfigsTask", "plugins {")
    version_name = segment(compose, "val appVersionConfigFile =", "val iosReleaseDisabledPhases =")
    version_code = segment(compose, "val releaseAppVersionCode =", "val iosDistribution =")
    registration = segment(compose, "val runtimeLocalProperties =", "composeCompiler {")
    dir_line = 'val generatedRuntimeConfigDir = layout.buildDirectory.dir("generated/runtime-config/kotlin")\n'
    shared_source = '''        val commonMain = getByName("commonMain") {
            kotlin.srcDir(generatedRuntimeConfigDir)
        }
'''
    dependency_anchor = "        commonMain.dependencies {\n"
    if (compose.count(dir_line) != 1 or compose.count(shared_source) != 1
            or compose.count(dependency_anchor) != 1 or not generator.count("|    const val ")):
        raise QualificationError("Unexpected runtime configuration source setup")
    # Keep every generated object, property name, type, expression, fallback
    # and version source. Only avoid embedding literals in consumer bytecode.
    nonconstant_generator = generator.replace("|    const val ", "|    val ")
    app = compose
    for block in (generator, version_name, version_code, registration, dir_line):
        if app.count(block) != 1:
            raise QualificationError("Ambiguous runtime configuration block")
        app = app.replace(block, "", 1)
    app = app.replace(shared_source, '        val commonMain = getByName("commonMain")\n', 1)
    app = app.replace(dependency_anchor, dependency_anchor + '            implementation(project(":runtimeConfig"))\n', 1)
    if any(marker in app for marker in ("generateRuntimeConfigs", "generatedRuntimeConfigDir",
                                        "releaseAppVersionName", "releaseAppVersionCode")):
        raise QualificationError("Unexpected generated configuration reference")
    module = """import com.nuvio.build.toKotlinStringLiteral
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.util.Properties

""" + nonconstant_generator + """
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

""" + version_name + version_code + dir_line + """
val requestedGradleTasks = gradle.startParameter.taskNames.map { it.substringAfterLast(':').lowercase() }

""" + registration + """
kotlin {
    android {
        namespace = "com.nuvio.runtimeconfig"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        getByName("commonMain") {
            kotlin.srcDir(generatedRuntimeConfigDir)
        }
    }
}

// This module may contain runtime credentials in a real build. The pilot uses
// only synthetic values and deliberately forbids task-cache writes for this
// module. Consumer tasks use ordinary Gradle exact-input caching.
tasks.configureEach {
    outputs.cacheIf("Runtime configuration is credential-bearing") { false }
}
"""
    return app, settings.rstrip() + '\ninclude(":runtimeConfig")\n', module


def task_status(lines, task):
    target = f"> Task {task}"
    observed = {line.strip() for line in lines if line.strip() == target or line.strip().startswith(target + " ")}
    if observed == {target}:
        return "EXECUTED"
    if observed == {target + " FROM-CACHE"}:
        return "FROM-CACHE"
    if observed == {target + " UP-TO-DATE"}:
        return "UP-TO-DATE"
    return None


def snapshot(root, minimum_classes):
    directory = root / "build/classes/kotlin/android/main"
    if not directory.is_dir() or directory.is_symlink() or not directory.resolve().is_relative_to(root.resolve()):
        raise QualificationError("Expected Android class output missing")
    result, seen = {}, set()
    total = classes = 0
    values = {label: [value.encode("ascii") for value in pair] for label, pair in VALUES.items()}
    for path in sorted(directory.rglob("*")):
        if path.is_symlink():
            raise QualificationError("Unexpected class output symlink")
        if not path.is_file():
            continue
        size = path.stat().st_size
        total += size
        if size > 64 * 1024 * 1024 or total > 2 * 1024 * 1024 * 1024 or len(result) >= 100_000:
            raise QualificationError("Class output exceeds qualification bounds")
        data = path.read_bytes()
        result[path.relative_to(directory).as_posix()] = hashlib.sha256(data).hexdigest()
        if path.suffix == ".class":
            classes += 1
        for label, pair in values.items():
            for i, value in enumerate(pair):
                if value in data:
                    seen.add((label, i))
    if classes < minimum_classes:
        raise QualificationError("Expected Android compilation outputs missing")
    return result, seen


# Synthetic-only audit: never open an unrelated restored archive. These are
# Gradle's ordinary local task-output cache and versioned artifact-transform
# workspaces, not a scan of arbitrary user files or of real credentials.
CACHE_ENTRY = re.compile(r"[0-9a-f]{32,64}")
CACHE_FILE_LIMIT = 256 * 1024 * 1024
CACHE_TOTAL_LIMIT = 8 * 1024 * 1024 * 1024
CACHE_PATH_LIMIT = 200_000


def cache_snapshot(home):
    caches = home / "caches"
    result = {}
    roots = [(p, "cache") for p in caches.glob("build-cache-*")]
    roots += [(p, "transform") for p in caches.glob("*/transforms")]
    for directory, kind in roots:
        if directory.is_symlink() or not directory.is_dir():
            raise QualificationError("Unexpected cache directory")
        for path in directory.rglob("*"):
            if path.is_symlink():
                raise QualificationError("Unexpected symlink in qualification cache")
            if not path.is_file():
                continue
            if path.name.endswith(".lock") or path.name == "gc.properties":
                continue
            if kind == "cache" and not CACHE_ENTRY.fullmatch(path.name):
                raise QualificationError("Unrecognized task-cache entry")
            info = path.stat()
            result[path.relative_to(home)] = (kind, info.st_size, info.st_mtime_ns, info.st_ino)
            if len(result) > CACHE_PATH_LIMIT:
                raise QualificationError("Qualification cache inventory exceeds bounds")
    return result


def audit_changed_cache(home, before, *, require_task_entries=True, private_package=False):
    after = cache_snapshot(home)
    needles = tuple(value.encode("ascii") for pair in VALUES.values() for value in pair)
    report = {"cache_entries": 0, "transform_files": 0, "members": 0, "bytes": 0,
              "synthetic_task_entries": 0, "synthetic_transform_entries": 0}

    def bounded_read(stream, size):
        if size > CACHE_FILE_LIMIT or report["bytes"] + size > CACHE_TOTAL_LIMIT:
            raise QualificationError("Qualification cache audit exceeds byte bounds")
        data = stream.read(size + 1)
        if len(data) != size:
            raise QualificationError("Qualification cache entry changed during audit")
        report["bytes"] += len(data)
        return data

    def inspect(data, depth=0):
        report["members"] += 1
        if report["members"] > CACHE_PATH_LIMIT:
            raise QualificationError("Qualification cache audit exceeds member bounds")
        found = any(needle in data for needle in needles)
        if found and not private_package:
            raise QualificationError("New shared cache output contains synthetic configuration")
        if data.startswith(b"PK\x03\x04"):
            if depth >= 3:
                raise QualificationError("Qualification archive exceeds nesting bounds")
            with zipfile.ZipFile(io.BytesIO(data)) as archive:
                for member in archive.infolist():
                    if member.is_dir():
                        continue
                    with archive.open(member) as stream:
                        found = inspect(bounded_read(stream, member.file_size), depth + 1) or found
        return found

    for relative, identity in after.items():
        if before.get(relative) == identity:
            continue
        kind, size, _, _ = identity
        path = home / relative
        try:
            found = False
            if kind == "cache":
                report["cache_entries"] += 1
                if size > CACHE_FILE_LIMIT:
                    raise QualificationError("Qualification task-cache archive exceeds bounds")
                with tarfile.open(path, "r:*") as archive:
                    for entry in archive:
                        if entry.isdir():
                            continue
                        if not entry.isfile():
                            raise QualificationError("Unexpected task-cache archive member")
                        with archive.extractfile(entry) as stream:
                            found = inspect(bounded_read(stream, entry.size)) or found
            else:
                report["transform_files"] += 1
                with path.open("rb") as stream:
                    found = inspect(bounded_read(stream, size))
            if found:
                report["synthetic_task_entries" if kind == "cache" else "synthetic_transform_entries"] += 1
        except (tarfile.TarError, zipfile.BadZipFile, OSError, RuntimeError) as exc:
            if isinstance(exc, QualificationError):
                raise
            raise QualificationError("New qualification cache entry is unreadable") from None
    if require_task_entries and (not report["cache_entries"] or not report["members"]):
        raise QualificationError("Qualification observed no newly written task-cache archives")
    if not require_task_entries and report["cache_entries"]:
        raise QualificationError("Unexpected task-cache write during cache-disabled packaging")
    return report


def write_properties(path, label):
    url, key = VALUES[label]
    path.write_text(f"NUVIO_SUPABASE_URL={url}\nNUVIO_SUPABASE_ANON_KEY={key}\n"
                    "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n", encoding="utf-8")


def invoke(root, rotate):
    command = ["./gradlew"]
    if rotate:
        command.append(":composeApp:clean")
    command.extend([
        APP_TASK, "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
        "--build-cache", "--configuration-cache", "--console=plain", "--max-workers=2",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "--stacktrace",
    ])
    observed = set()
    with subprocess.Popen(command, cwd=root, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            if line.startswith(f"> Task {APP_TASK}") or line.startswith(f"> Task {CONFIG_TASK}"):
                observed.add(line.strip())
        if process.wait():
            raise QualificationError("Synthetic Android compilation failed")
    return task_status(observed, APP_TASK), task_status(observed, CONFIG_TASK)


def verify_getters(root):
    # Execute only pure generated configuration getters, not app startup or
    # providers. No backend requests, no real credential values.
    with tempfile.TemporaryDirectory(prefix="nuvio-abi-probe-") as t:
        probe = pathlib.Path(t) / "Probe.java"
        probe.write_text("""class Probe {
  public static void main(String[] args) throws Exception {
    Class<?> c = Class.forName("com.nuvio.app.core.network.SupabaseConfig");
    Object config = c.getField("INSTANCE").get(null);
    if (!args[0].equals(c.getMethod("getURL").invoke(config))
        || !args[1].equals(c.getMethod("getANON_KEY").invoke(config))) System.exit(1);
    System.out.println("PASS: generated getters return rotated synthetic values");
  }
}
""", encoding="utf-8")
        subprocess.run(["java", "-cp", str(root / "runtimeConfig/build/classes/kotlin/android/main"),
                        str(probe), *VALUES["two"]], cwd=root, check=True)


MINIFIED_TASK = ":androidApp:minifyFullBenchmarkReleaseWithR8"
DATA_ASSET_ENTRY = "assets/nuvio-qualification-data.txt"
DATA_VALUES = (b"nonsecret synthetic dataset revision one", b"nonsecret synthetic dataset revision two")


def inspect_minified_apk(apk):
    with zipfile.ZipFile(apk) as archive:
        entries = archive.infolist()
        index = {x.filename: x for x in entries}
        if len(entries) != len(index):
            raise QualificationError("Duplicate APK entry")
        required = ("AndroidManifest.xml", "resources.arsc", "assets/dexopt/baseline.prof")
        if any(name not in index or index[name].file_size <= 0 for name in required):
            raise QualificationError("Required minified package content missing")
        profile_bytes = index[required[-1]].file_size
        if profile_bytes >= 1572864:
            raise QualificationError("Packaged baseline profile exceeds Android limit")
        dex = [entry for entry in entries if re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", entry.filename)]
        if not dex or len(dex) > 256 or sum(x.file_size for x in dex) > 1024 * 1024 * 1024:
            raise QualificationError("Missing or oversized minified DEX output")
        seen = set()
        for entry in dex:
            if entry.file_size > CACHE_FILE_LIMIT:
                raise QualificationError("Oversized minified DEX entry")
            data = archive.read(entry)
            if not data.startswith(b"dex\n"):
                raise QualificationError("Invalid DEX header")
            for label, pair in VALUES.items():
                for i, value in enumerate(pair):
                    if value.encode("ascii") in data:
                        seen.add((label, i))
        if seen != {("two", 0), ("two", 1)}:
            raise QualificationError("Minified APK has missing or stale synthetic configuration")
        native = [x for x in entries if x.filename.startswith("lib/") and not x.is_dir()]
        if not native or any(not re.fullmatch(r"lib/arm64-v8a/[^/]+\.so", x.filename) for x in native):
            raise QualificationError("Expected arm64-only benchmark native libraries")
        return {"apk_bytes": apk.stat().st_size, "dex_files": len(dex),
                "dex_bytes": sum(x.file_size for x in dex), "native_files": len(native),
                "resources_bytes": index["resources.arsc"].file_size,
                "profile_bytes": profile_bytes, "rotated_values_in_dex": True,
                "stale_values_in_dex": False}


def package_content_identity(apk, expected):
    """Hash all APK payload entries except the verified data asset and signatures.
    Only in-memory digests are retained; nothing is written or uploaded.
    """
    identities = {}
    total = 0
    with zipfile.ZipFile(apk) as archive:
        entries = archive.infolist()
        names = {entry.filename for entry in entries}
        if len(entries) != len(names) or len(entries) > 100_000 or DATA_ASSET_ENTRY not in names:
            raise QualificationError("Missing or ambiguous qualification asset")
        if archive.getinfo(DATA_ASSET_ENTRY).file_size != len(expected) or archive.read(DATA_ASSET_ENTRY) != expected:
            raise QualificationError("Packaged synthetic data does not match the current value")
        for entry in entries:
            if entry.is_dir() or entry.filename == DATA_ASSET_ENTRY or re.fullmatch(
                    r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", entry.filename, re.I):
                continue
            total += entry.file_size
            if total > 1024 * 1024 * 1024:
                raise QualificationError("APK payload exceeds qualification bounds")
            with archive.open(entry) as stream:
                identities[entry.filename] = hashlib.file_digest(stream, "sha256").hexdigest()
    return identities


def verify_minified_package(root, key, asset_value, require_execution, package_home):
    # The previously qualified consumer remains in place. Do not write package
    # outputs to any task cache, publish APKs, or change optimization/keep rules.
    command = ["./gradlew", ":androidApp:assembleFullBenchmarkRelease",
               "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
               "--no-build-cache", "--configuration-cache", "--console=plain", "--max-workers=2",
               "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               "--stacktrace"]
    observed = set()
    started = time.monotonic()
    # Do not change the setup-gradle action's own environment. The packaging
    # process alone uses a private disposable home, never an exported cache.
    env = os.environ.copy()
    env["GRADLE_USER_HOME"] = str(package_home)
    with subprocess.Popen(command, cwd=root, env=env, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            if line.startswith(f"> Task {MINIFIED_TASK}") or line.startswith(f"> Task {APP_TASK}"):
                observed.add(line.strip())
        if process.wait():
            raise QualificationError("Synthetic minified Android packaging failed")
    wall_ms = round((time.monotonic() - started) * 1000)
    r8_status = task_status(observed, MINIFIED_TASK)
    if r8_status not in {"EXECUTED", "UP-TO-DATE"} or require_execution and r8_status != "EXECUTED":
        raise QualificationError("Expected observed R8 execution or exact up-to-date outcome")
    mapping = root / "androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt"
    if not mapping.is_file() or mapping.stat().st_size < 1000:
        raise QualificationError("Actual R8 mapping missing")
    with mapping.open(encoding="utf-8") as stream:
        header = [stream.readline().strip() for _ in range(12)]
    if "# compiler: R8" not in header:
        raise QualificationError("Actual R8 mapping header missing")
    apks = list((root / "androidApp/build/outputs/apk/full/benchmarkRelease").glob("*.apk"))
    if len(apks) != 1:
        raise QualificationError("Expected exactly one minified benchmark APK")
    apk = apks[0]
    result = inspect_minified_apk(apk)
    sdk = pathlib.Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or "/nonexistent")
    analyzer = next(iter(sorted(sdk.glob("cmdline-tools/*/bin/apkanalyzer"), reverse=True)), None)
    signer = sdk / "build-tools/36.0.0/apksigner"
    if analyzer is None or not signer.is_file():
        raise QualificationError("Expected SDK package verification tools")
    def capture(args):
        verified = subprocess.run(args, cwd=root, capture_output=True, text=True)
        if verified.returncode:
            raise QualificationError("APK verification command failed")
        return verified.stdout.strip()
    if (capture([str(analyzer), "manifest", "application-id", str(apk)]) != "com.nuvio.media.benchmark"
            or capture([str(analyzer), "manifest", "debuggable", str(apk)]) != "false"):
        raise QualificationError("Wrong minified benchmark application identity")
    manifest = capture([str(analyzer), "manifest", "print", str(apk)])
    if "<profileable" not in manifest or 'android:shell="true"' not in manifest:
        raise QualificationError("Benchmark APK is not shell profileable")
    verify = [str(signer), "verify", "--verbose", "--print-certs", str(apk)]
    signed = subprocess.run(verify, cwd=root, capture_output=True, text=True)
    if signed.returncode:
        # Follow the existing integration-bundle recovery rule: recover only a
        # truly unsigned temporary APK, never replace an invalid certificate.
        unsigned = subprocess.run(["sh", "scripts/is-unsigned-apk-verification-output.sh"], cwd=root,
                                  input=signed.stdout + signed.stderr, text=True, capture_output=True)
        if unsigned.returncode:
            raise QualificationError("APK signature verification failed")
        if not key.exists():
            subprocess.run(["keytool", "-genkeypair", "-noprompt", "-keystore", str(key),
                            "-storetype", "PKCS12", "-storepass", "android", "-keypass", "android",
                            "-alias", "AndroidDebugKey", "-keyalg", "RSA", "-keysize", "2048",
                            "-validity", "10000", "-dname", "CN=Android Debug,O=Android,C=US"], check=True)
        subprocess.run([str(signer), "sign", "--ks", str(key), "--ks-key-alias", "AndroidDebugKey",
                        "--ks-pass", "pass:android", "--key-pass", "pass:android", str(apk)], check=True)
    certs = re.findall(r"certificate SHA-256 digest: ([0-9a-fA-F:]+)", capture(verify))
    if len(certs) != 1:
        raise QualificationError("Expected one verified APK certificate")
    subprocess.run(["sh", "tools/media3/verify-apk-16k.sh", str(apk)], cwd=root, check=True)
    result["consumer_task_status_during_packaging"] = task_status(observed, APP_TASK) or "NOT_OBSERVED"
    result.update({"r8_task_status": r8_status, "package_invocation_ms": wall_ms})
    print(json.dumps({"minified_package_qualification": result}, sort_keys=True), flush=True)
    with mapping.open("rb") as stream:
        mapping_hash = hashlib.file_digest(stream, "sha256").hexdigest()
    return result, (package_content_identity(apk, asset_value), mapping_hash, certs[0])


def seed_fresh_home(source, target):
    """Only dependency artifacts/metadata and the exact verified distribution.
    No project history, transform/task caches, daemon files or properties.
    """
    if target.exists() or target.is_symlink():
        raise QualificationError("Gradle home must be fresh")
    roots = ("caches/modules-2", "wrapper/dists/gradle-9.9.4-bin")
    total = 0
    count = 0
    for name in roots:
        original = source / name
        if not original.is_dir() or original.is_symlink():
            raise QualificationError("Required dependency seed missing")
        destination = target / name
        destination.mkdir(parents=True, exist_ok=False)
        for path in original.rglob("*"):
            if path.is_symlink():
                raise QualificationError("Unexpected symlink in dependency seed")
            if not path.is_file() or path.name.endswith((".lock", ".lck", ".part")) or path.name == "gc.properties":
                continue
            total += path.stat().st_size
            count += 1
            if count > 100_000 or total > 5 * 1024 * 1024 * 1024:
                raise QualificationError("Dependency seed exceeds qualification bounds")
            copied = destination / path.relative_to(original)
            copied.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, copied)
    return {"dependency_seed_files": count, "dependency_seed_bytes": total}


def qualify_packaged_data(root, home):
    path = root / "androidApp/src/main" / DATA_ASSET_ENTRY
    if path.exists() or path.is_symlink() or not path.resolve().is_relative_to(root.resolve()):
        raise QualificationError("Unexpected qualification asset")
    existed = path.parent.is_dir()
    path.parent.mkdir(parents=True, exist_ok=True)
    try:
        # Seed an explicitly nonsecret asset, not a production configuration
        # migration. No source, generated code or optimizer settings change.
        with path.open("xb") as file:
            file.write(DATA_VALUES[0])
        # Close the initial Gradle daemon, then seed only dependency artifacts
        # and the exact wrapper into a home outside the action-managed home.
        subprocess.run(["./gradlew", "--gradle-user-home", str(home), "--stop"], cwd=root, check=True)
        before_package = cache_snapshot(home)
        with tempfile.TemporaryDirectory(prefix="nuvio-abi-private-package-") as t:
            private = pathlib.Path(t).resolve()
            package_home = private / "gradle-home"
            if private.is_relative_to(home.resolve()) or private.is_relative_to(root.resolve()):
                raise QualificationError("Private package home overlaps shared build state")
            seed_started = time.monotonic()
            seed = seed_fresh_home(home, package_home)
            seed["dependency_seed_ms"] = round((time.monotonic() - seed_started) * 1000)
            print(json.dumps({"isolated_package_seed": seed}, sort_keys=True), flush=True)
            key = private / "debug.keystore"
            try:
                private_before = cache_snapshot(package_home)
                baseline, exact = verify_minified_package(root, key, DATA_VALUES[0], True, package_home)
                shared_audit = audit_changed_cache(home, before_package, require_task_entries=False)
                if shared_audit["transform_files"]:
                    raise QualificationError("Private package unexpectedly altered the shared transform cache")
                private_audit = audit_changed_cache(package_home, private_before, require_task_entries=False, private_package=True)
                print(json.dumps({"shared_post_package_cache_audit": shared_audit,
                                  "private_post_package_cache_audit": private_audit}, sort_keys=True), flush=True)
                path.write_bytes(DATA_VALUES[1])
                private_before_rotate = cache_snapshot(package_home)
                shared_before_rotate = cache_snapshot(home)
                second, changed = verify_minified_package(root, key, DATA_VALUES[1], False, package_home)
                shared_audit = audit_changed_cache(home, shared_before_rotate, require_task_entries=False)
                if shared_audit["transform_files"]:
                    raise QualificationError("Private data rotation unexpectedly altered the shared transform cache")
                private_audit = audit_changed_cache(package_home, private_before_rotate, require_task_entries=False, private_package=True)
                print(json.dumps({"shared_post_asset_cache_audit": shared_audit,
                                  "private_post_asset_cache_audit": private_audit}, sort_keys=True), flush=True)
                identical = exact == changed
                print(json.dumps({"data_only_asset_qualification": {
                    "other_payload_entries_mapping_signer_exact": identical,
                    "payload_entries_compared": len(exact[0]),
                    "r8_status_after_asset_rotation": second["r8_task_status"],
                    "baseline_package_ms": baseline["package_invocation_ms"],
                    "rotated_package_ms": second["package_invocation_ms"],
                    "r8_eliminated": identical and second["r8_task_status"] == "UP-TO-DATE",
                }}, sort_keys=True), flush=True)
                if not identical:
                    raise QualificationError("Unrelated package content, mapping or signer changed")
            finally:
                subprocess.run(["./gradlew", "--gradle-user-home", str(package_home), "--stop"], cwd=root, check=False)
    finally:
        path.unlink(missing_ok=True)
        if not existed:
            path.parent.rmdir()


def execute(root, package_check=False):
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise QualificationError("Qualification requires an isolated Actions checkout")
    compose_path = root / "composeApp/build.gradle.kts"
    settings_path = root / "settings.gradle.kts"
    properties = root / "local.properties"
    module = root / "runtimeConfig"
    if (properties.exists() or properties.is_symlink() or module.exists() or module.is_symlink()
            or compose_path.is_symlink() or settings_path.is_symlink()
            or any(name in os.environ for name in ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64"))):
        raise QualificationError("Qualification refuses existing runtime configuration or module")
    clean = subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root)
    if clean:
        raise QualificationError("Qualification checkout must be clean")
    compose_before, settings_before = compose_path.read_bytes(), settings_path.read_bytes()
    app, settings, build = separate_config(compose_before.decode(), settings_before.decode())
    home = pathlib.Path(os.environ.get("GRADLE_USER_HOME", pathlib.Path.home() / ".gradle")).resolve()
    cache_before = cache_snapshot(home)
    module.mkdir()
    try:
        # Temporary experiment, not a production move. Restore tracked files
        # and remove the synthetic module even on a compiler failure.
        compose_path.write_text(app, encoding="utf-8")
        settings_path.write_text(settings, encoding="utf-8")
        (module / "build.gradle.kts").write_text(build, encoding="utf-8")
        with properties.open("x", encoding="utf-8"):
            pass
        write_properties(properties, "one")
        first = invoke(root, rotate=False)
        if first != ("EXECUTED", "EXECUTED"):
            raise QualificationError("Expected actual initial consumer and config compilation")
        consumer_before, app_canaries = snapshot(root / "composeApp", 1000)
        config_before, config_canaries = snapshot(module, 11)
        if app_canaries or config_canaries != {("one", 0), ("one", 1)}:
            raise QualificationError("Synthetic config must be confined to its module")
        write_properties(properties, "two")
        second = invoke(root, rotate=True)
        consumer_after, app_canaries = snapshot(root / "composeApp", 1000)
        config_after, config_canaries = snapshot(module, 11)
        exact = consumer_before == consumer_after
        confined = not app_canaries and config_canaries == {("two", 0), ("two", 1)}
        rotated = config_before != config_after
        print(json.dumps({"consumer_status_after_rotation": second[0],
                          "config_status_after_rotation": second[1],
                          "consumer_files": len(consumer_after),
                          "consumer_outputs_exact": exact, "config_changed": rotated,
                          "synthetic_values_confined": confined}, sort_keys=True), flush=True)
        if second != ("FROM-CACHE", "EXECUTED") or not (exact and confined and rotated):
            raise QualificationError("Stable config ABI did not establish exact consumer cache reuse")
        verify_getters(root)
        # Audit after both executions while all synthetic output is still
        # present. Do not write, export or inspect old restored cache entries.
        cache_report = audit_changed_cache(home, cache_before)
        print(json.dumps({"new_cache_audit": cache_report, "synthetic_canary_hits": 0}, sort_keys=True), flush=True)
        if package_check:
            qualify_packaged_data(root, home)
    finally:
        compose_path.write_bytes(compose_before)
        settings_path.write_bytes(settings_before)
        if properties.exists():
            properties.unlink()
        shutil.rmtree(module)


class Tests(unittest.TestCase):
    def test_seed_only_dependencies_and_pinned_wrapper_into_fresh_home(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            old, new = root / "old", root / "new"
            fixtures = ("caches/modules-2/files-2.1/dependency.jar",
                        "caches/modules-2/modules-2.lock",
                        "caches/modules-2/gc.properties",
                        "wrapper/dists/gradle-9.9.4-bin/hash/distribution.zip",
                        "wrapper/dists/gradle-9.9.4-bin/hash/distribution.zip.lck",
                        "wrapper/dists/gradle-9.9.4-bin/hash/distribution.zip.ok",
                        "wrapper/dists/gradle-9.9.3-bin/unrelated.zip",
                        "caches/build-cache-1/old-task", "caches/9.9.4/transforms/old",
                        "daemon/old.pid", "gradle.properties")
            for name in fixtures:
                file = old / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_bytes(name.encode())
            seed_fresh_home(old, new)
            self.assertEqual({p.relative_to(new).as_posix() for p in new.rglob("*") if p.is_file()},
                             {fixtures[0], fixtures[3], fixtures[5]})
            with self.assertRaises(QualificationError):
                seed_fresh_home(old, new)

    def test_isolated_package_transform_canary_never_qualifies_shared_home(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            shared, private = root / "shared", root / "private"
            shared.mkdir()
            private.mkdir()
            shared_before = cache_snapshot(shared)
            private_before = cache_snapshot(private)
            transform = private / "caches/9.9.4/transforms/fixture/transformed"
            transform.mkdir(parents=True)
            (transform / "value.jar").write_bytes(VALUES["two"][1].encode())
            self.assertEqual(audit_changed_cache(shared, shared_before, require_task_entries=False)["members"], 0)
            with self.assertRaisesRegex(QualificationError, "synthetic configuration"):
                audit_changed_cache(private, private_before, require_task_entries=False)
            report = audit_changed_cache(private, private_before, require_task_entries=False, private_package=True)
            self.assertEqual(report["synthetic_transform_entries"], 1)
            self.assertEqual(report["synthetic_task_entries"], 0)
            (shared / "caches/9.9.4/transforms/fixture").mkdir(parents=True)
            (shared / "caches/9.9.4/transforms/fixture/value.jar").write_bytes(VALUES["two"][1].encode())
            with self.assertRaisesRegex(QualificationError, "synthetic configuration"):
                audit_changed_cache(shared, shared_before, require_task_entries=False)

    def test_asset_only_rotation_requires_exact_other_package_entries(self):
        with tempfile.TemporaryDirectory() as t:
            apk = pathlib.Path(t) / "benchmark.apk"
            def write(asset, dex=b"dex"):
                with zipfile.ZipFile(apk, "w", zipfile.ZIP_DEFLATED) as out:
                    out.writestr("classes.dex", dex)
                    out.writestr("AndroidManifest.xml", b"manifest")
                    out.writestr(DATA_ASSET_ENTRY, asset)
                    out.writestr("META-INF/SYNTHETIC.SF", asset)
            write(DATA_VALUES[0])
            first = package_content_identity(apk, DATA_VALUES[0])
            write(DATA_VALUES[1])
            self.assertEqual(first, package_content_identity(apk, DATA_VALUES[1]))
            with self.assertRaises(QualificationError):
                package_content_identity(apk, DATA_VALUES[0])
            write(DATA_VALUES[1], dex=b"changed")
            self.assertNotEqual(first, package_content_identity(apk, DATA_VALUES[1]))

    def test_packaging_reaudits_new_cache_entries_before_trying_data_rotation(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t) / "checkout"
            home = pathlib.Path(t) / "gradle-home"
            root.mkdir()
            home.mkdir()
            def simulated_package(*args):
                cache = home / "caches/build-cache-1"
                cache.mkdir(parents=True)
                payload = VALUES["two"][1].encode("ascii")
                with tarfile.open(cache / ("f" * 32), "w:gz") as archive:
                    entry = tarfile.TarInfo("synthetic.class")
                    entry.size = len(payload)
                    archive.addfile(entry, io.BytesIO(payload))
                return {}, ({}, "", "")
            def seed(_source, target):
                target.mkdir()
                return {"dependency_seed_files": 0, "dependency_seed_bytes": 0}
            with mock.patch(__name__ + ".verify_minified_package", side_effect=simulated_package) as verify, \
                    mock.patch(__name__ + ".seed_fresh_home", side_effect=seed), \
                    mock.patch(__name__ + ".subprocess.run"):
                with self.assertRaisesRegex(QualificationError, "synthetic configuration"):
                    qualify_packaged_data(root, home)
                self.assertEqual(verify.call_count, 1)
            self.assertFalse((root / "androidApp/src/main" / DATA_ASSET_ENTRY).exists())

    def test_move_exact_generator_and_nonconstant_values_without_touching_other_logic(self):
        repo = pathlib.Path(__file__).resolve().parents[2]
        compose = (repo / "composeApp/build.gradle.kts").read_text()
        settings = (repo / "settings.gradle.kts").read_text()
        app, root, module = separate_config(compose, settings)
        self.assertIn('include(":runtimeConfig")', root)
        self.assertIn('implementation(project(":runtimeConfig"))', app)
        self.assertNotIn("abstract class GenerateRuntimeConfigsTask", app)
        self.assertNotIn("generatedRuntimeConfigDir", app)
        self.assertNotIn("releaseAppVersionName", app)
        self.assertIn("iosReleaseDisabledPhases", app)
        self.assertIn("androidDistributionSourceDir", app)
        self.assertIn("abstract class GenerateRuntimeConfigsTask", module)
        self.assertIn("namespace = \"com.nuvio.runtimeconfig\"", module)
        self.assertIn("iosArm64()", module)
        self.assertIn("iosSimulatorArm64()", module)
        self.assertIn("outputs.cacheIf", module)
        self.assertEqual(module.count("|    val "), compose.count("|    const val "))
        self.assertEqual(module.count("|object "), compose.count("|object "))
        self.assertNotIn("|    const val ", module)

    def test_unrecognized_or_already_modified_script_refuses_to_patch(self):
        repo = pathlib.Path(__file__).resolve().parents[2]
        compose = (repo / "composeApp/build.gradle.kts").read_text()
        settings = (repo / "settings.gradle.kts").read_text()
        for source, root in ((compose.replace("abstract class GenerateRuntimeConfigsTask", "changed"), settings),
                             (compose, settings + '\ninclude(":runtimeConfig")\n')):
            with self.assertRaises(QualificationError):
                separate_config(source, root)

    def test_snapshot_discriminates_synthetic_values_and_exact_class_content(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            classes = root / "build/classes/kotlin/android/main"
            classes.mkdir(parents=True)
            out = classes / "Example.class"
            out.write_bytes(b"synthetic " + VALUES["one"][0].encode("ascii"))
            first, seen = snapshot(root, 1)
            self.assertEqual(seen, {("one", 0)})
            out.write_bytes(b"synthetic " + VALUES["two"][1].encode("ascii"))
            second, seen = snapshot(root, 1)
            self.assertNotEqual(first, second)
            self.assertEqual(seen, {("two", 1)})
            with self.assertRaises(QualificationError):
                snapshot(root, 1000)

    def test_cache_audit_reads_only_new_entries_and_detects_nested_canaries(self):
        import io
        import tarfile
        import zipfile
        with tempfile.TemporaryDirectory() as t:
            home = pathlib.Path(t)
            cache = home / "caches/build-cache-1"
            transforms = home / "caches/9.9.4/transforms/fixture/transformed"
            cache.mkdir(parents=True)
            transforms.mkdir(parents=True)
            # Never read unrelated restored entries, even if they contain a canary.
            (cache / ("a" * 32)).write_bytes(VALUES["one"][0].encode())
            before = cache_snapshot(home)
            data = io.BytesIO()
            with zipfile.ZipFile(data, "w", zipfile.ZIP_DEFLATED) as z:
                z.writestr("Value.class", VALUES["two"][1].encode())
            with tarfile.open(cache / ("b" * 32), "w:gz") as archive:
                entry = tarfile.TarInfo("fixture.jar")
                entry.size = len(data.getvalue())
                archive.addfile(entry, io.BytesIO(data.getvalue()))
            (transforms / "value.jar").write_bytes(data.getvalue())
            with self.assertRaisesRegex(QualificationError, "synthetic configuration"):
                audit_changed_cache(home, before)
            (cache / ("b" * 32)).unlink()
            (transforms / "value.jar").unlink()
            with tarfile.open(cache / ("c" * 32), "w:gz") as archive:
                entry = tarfile.TarInfo("ordinary.class")
                entry.size = 4
                archive.addfile(entry, io.BytesIO(b"safe"))
            (transforms / "ordinary.class").write_bytes(b"safe")
            report = audit_changed_cache(home, before)
            self.assertEqual(report["cache_entries"], 1)
            self.assertEqual(report["transform_files"], 1)
            self.assertGreaterEqual(report["members"], 2)

    def test_cache_audit_fails_closed_for_unreadable_task_entry(self):
        with tempfile.TemporaryDirectory() as t:
            home = pathlib.Path(t)
            cache = home / "caches/build-cache-1"
            cache.mkdir(parents=True)
            before = cache_snapshot(home)
            (cache / ("d" * 32)).write_bytes(b"not an archive")
            with self.assertRaisesRegex(QualificationError, "unreadable"):
                audit_changed_cache(home, before)

    def test_minified_apk_requires_rotated_config_and_no_stale_values(self):
        with tempfile.TemporaryDirectory() as t:
            apk = pathlib.Path(t) / "benchmark.apk"
            def write(values, profile=True):
                with zipfile.ZipFile(apk, "w", zipfile.ZIP_DEFLATED) as out:
                    out.writestr("classes.dex", b"dex\n039\0" + b"\0".join(v.encode() for v in values))
                    out.writestr("AndroidManifest.xml", b"manifest")
                    out.writestr("resources.arsc", b"resources")
                    if profile:
                        out.writestr("assets/dexopt/baseline.prof", b"profile")
                    out.writestr("lib/arm64-v8a/libsynthetic.so", b"native")
            write(VALUES["two"])
            result = inspect_minified_apk(apk)
            self.assertEqual(result["dex_files"], 1)
            self.assertEqual(result["native_files"], 1)
            for values, profile in ((VALUES["one"], True), (VALUES["two"] + VALUES["one"], True),
                                    (VALUES["two"][:1], True), (VALUES["two"], False)):
                write(values, profile)
                with self.assertRaises(QualificationError):
                    inspect_minified_apk(apk)

    def test_requires_exact_observed_task_status(self):
        task = ":composeApp:compileAndroidMain"
        self.assertEqual(task_status([f"> Task {task}"], task), "EXECUTED")
        self.assertEqual(task_status([f"> Task {task} FROM-CACHE"], task), "FROM-CACHE")
        self.assertEqual(task_status([f"> Task {task} UP-TO-DATE"], task), "UP-TO-DATE")
        self.assertIsNone(task_status([f"> Task {task}", f"> Task {task} FAILED"], task))



if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--self-test", action="store_true")
    mode.add_argument("--run", action="store_true")
    parser.add_argument("--package-check", action="store_true", help="also build and verify a local synthetic minified APK")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__], exit=True)
    else:
        try:
            execute(pathlib.Path(__file__).resolve().parents[2], package_check=args.package_check)
        except (QualificationError, OSError, subprocess.CalledProcessError) as exc:
            detail = str(exc) if isinstance(exc, QualificationError) else "Qualification command failed"
            parser.exit(1, f"Qualification failed: {detail}\n")
