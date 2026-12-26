#!/usr/bin/env python3
"""Synthetic noncode-data differential R8 qualification, no production changes."""
import argparse
import collections
import decimal
import hashlib
import json
import os
import pathlib
import re
import subprocess
import tempfile
import time
import unittest
import zipfile

R8_TASK = ":androidApp:minifyFullBenchmarkReleaseWithR8"
ASSET = "assets/nuvio-data-only-qualification.txt"
VALUES = (b"nonsecret synthetic dataset revision one", b"nonsecret synthetic dataset second revision with different length")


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


def profile_task(text):
    rows = re.findall(re.escape(R8_TASK) + r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', text)
    if len(rows) != 1 or rows[0][1].strip() not in ("", "FROM-CACHE"):
        raise QualificationError("Expected actual R8 execution or task-cache restoration")
    match = re.fullmatch(r"(?:(\d+)h\s*)?(?:(\d+)m\s*)?([\d,]+(?:\.\d+)?)s", rows[0][0])
    if not match:
        raise QualificationError("Unsupported R8 duration format")
    seconds = decimal.Decimal(int(match[1] or "0") * 3600 + int(match[2] or "0") * 60)
    seconds += decimal.Decimal(match[3].replace(",", ""))
    return rows[0][1].strip() or "EXECUTED", round(seconds * 1000)


def inspect_payload(apk, expected):
    identities = {}
    total = dex_bytes = dex_files = native_files = 0
    with zipfile.ZipFile(apk) as archive:
        entries = archive.infolist()
        indexed = {entry.filename: entry for entry in entries}
        if len(entries) != len(indexed) or len(entries) > 100_000 or ASSET not in indexed:
            raise QualificationError("Missing or ambiguous qualification asset")
        if indexed[ASSET].file_size != len(expected) or archive.read(ASSET) != expected:
            raise QualificationError("Packaged synthetic data does not match the current value")
        for required in ("AndroidManifest.xml", "resources.arsc", "assets/dexopt/baseline.prof"):
            if required not in indexed or indexed[required].file_size <= 0:
                raise QualificationError("Required APK content missing")
        profile = indexed["assets/dexopt/baseline.prof"].file_size
        if profile >= 1572864:
            raise QualificationError("Packaged baseline profile exceeds Android limit")
        for entry in entries:
            if entry.is_dir() or entry.filename == ASSET or re.fullmatch(
                    r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", entry.filename, re.I):
                continue
            total += entry.file_size
            if total > 1024 * 1024 * 1024:
                raise QualificationError("APK content exceeds qualification bounds")
            if entry.filename.startswith("lib/"):
                if not re.fullmatch(r"lib/arm64-v8a/[^/]+\.so", entry.filename):
                    raise QualificationError("Expected arm64-only benchmark native libraries")
                native_files += 1
            if re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", entry.filename):
                with archive.open(entry) as stream:
                    if stream.read(4) != b"dex\n":
                        raise QualificationError("Invalid DEX header")
                dex_files += 1
                dex_bytes += entry.file_size
            with archive.open(entry) as stream:
                identities[entry.filename] = hashlib.file_digest(stream, "sha256").hexdigest()
    if not dex_files or not native_files:
        raise QualificationError("Expected minified DEX and native libraries")
    return identities, {"payload_entries": len(identities), "dex_files": dex_files,
                        "dex_bytes": dex_bytes, "native_files": native_files,
                        "profile_bytes": profile, "apk_bytes": apk.stat().st_size}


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


def run_trial(root, work, stage, key, expected, *, cached, first=False):
    profile_root = root / "build/reports/profile"
    old_profiles = set(profile_root.glob("profile-*.html"))
    env = os.environ.copy()
    env.update({"NUVIO_QUALIFICATION_CACHE": str(work / "task-cache"),
                "NUVIO_QUALIFICATION_CACHE_WRITE": "true" if first else "false"})
    command = ["./gradlew", "--init-script", str(work / "cache.gradle")]
    if first:
        command.append(":composeApp:clean")
    command.extend([":androidApp:clean", ":androidApp:assembleFullBenchmarkRelease",
                    "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
                    "--build-cache" if cached else "--no-build-cache", "--configuration-cache",
                    "--console=plain", "--max-workers=2", "--stacktrace", "--profile",
                    "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                    "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"])
    statuses = set()
    started = time.monotonic()
    print(f"Qualifying {stage}", flush=True)
    with subprocess.Popen(command, cwd=root, env=env, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            target = f"> Task {R8_TASK}"
            if line.strip() == target or line.strip().startswith(target + " "):
                statuses.add(line.strip())
        if process.wait():
            raise QualificationError(f"{stage}: Gradle package failed")
    wall_ms = round((time.monotonic() - started) * 1000)
    new_profiles = set(profile_root.glob("profile-*.html")) - old_profiles
    if len(new_profiles) != 1:
        raise QualificationError("Expected one fresh Gradle profile")
    profile = new_profiles.pop()
    if profile.stat().st_size > 16 * 1024 * 1024:
        raise QualificationError("Gradle profile outside qualification bounds")
    outcome, task_ms = profile_task(profile.read_text(encoding="utf-8"))
    target = f"> Task {R8_TASK}" + (" FROM-CACHE" if outcome == "FROM-CACHE" else "")
    if statuses != {target}:
        raise QualificationError("R8 profile and actual task outcome disagree")
    if (first or not cached) and outcome != "EXECUTED":
        raise QualificationError("Expected independently executed R8 baseline/oracle")
    mapping = root / "androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt"
    version = mapping_version(mapping)
    if version != "9.5.29" or mapping.stat().st_size < 1000:
        raise QualificationError("Unexpected embedded R8 version or mapping")
    with mapping.open("rb") as stream:
        mapping_hash = hashlib.file_digest(stream, "sha256").hexdigest()
    apks = list((root / "androidApp/build/outputs/apk/full/benchmarkRelease").glob("*.apk"))
    if len(apks) != 1:
        raise QualificationError("Expected exactly one full benchmark APK")
    facts = verify_apk(apks[0], root, key)
    payload, metrics = inspect_payload(apks[0], expected)
    classes = class_outputs(root)
    result = {"stage": stage, "r8_status": outcome, "r8_task_ms": task_ms,
              "wall_ms": wall_ms, "r8_version": version, "class_files": len(classes), **metrics}
    print(json.dumps(result, sort_keys=True), flush=True)
    return result, (payload, mapping_hash, facts, classes)


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in (
            "NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
            "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
            "SENTRY_DSN", "TMDB_API_KEY")):
        raise QualificationError("Qualification requires isolated Actions checkout without real runtime properties")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Qualification requires clean tracked checkout")
    properties = root / "local.properties"
    asset = root / "androidApp/src/main" / ASSET
    if any(p.exists() or p.is_symlink() for p in (properties, asset)) or not asset.resolve().is_relative_to(root.resolve()):
        raise QualificationError("Refusing existing runtime properties or asset")
    existed = asset.parent.is_dir()
    asset.parent.mkdir(parents=True, exist_ok=True)
    with properties.open("x", encoding="utf-8") as file:
        file.write("NUVIO_SUPABASE_URL=https://data-only-qualification.example.invalid\n"
                   "NUVIO_SUPABASE_ANON_KEY=synthetic-data-only-qualification\n"
                   "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n")
    try:
        with asset.open("xb") as file:
            file.write(VALUES[0])
        with tempfile.TemporaryDirectory(prefix="nuvio-data-only-r8-") as directory:
            work = pathlib.Path(directory).resolve()
            (work / "cache.gradle").write_text(
                "gradle.settingsEvaluated { settings ->\n"
                "    if (settings.buildCache.remote != null) throw new GradleException('Remote cache not allowed in qualification')\n"
                "    settings.buildCache.local {\n"
                "        directory = new File(System.getenv('NUVIO_QUALIFICATION_CACHE'))\n"
                "        push = System.getenv('NUVIO_QUALIFICATION_CACHE_WRITE') == 'true'\n"
                "    }\n"
                "}\n", encoding="utf-8")
            key = debug_key()
            baseline, exact = run_trial(root, work, "baseline", key, VALUES[0], cached=True, first=True)
            asset.write_bytes(VALUES[1])
            rotated, reused = run_trial(root, work, "rotated", key, VALUES[1], cached=True)
            if exact != reused or rotated["r8_status"] != "FROM-CACHE":
                print(json.dumps({"data_only_r8_qualification": False,
                                  "baseline_other_payload_mapping_signer_classes_exact": exact == reused,
                                  "r8_status_after_asset_change": rotated["r8_status"]}, sort_keys=True), flush=True)
                raise QualificationError("Asset-only clean package did not establish exact R8 cache reuse")
            oracle, clean = run_trial(root, work, "clean-oracle", key, VALUES[1], cached=False)
            identical = reused == clean
            print(json.dumps({"data_only_r8_qualification": identical,
                              "exact_clean_oracle": identical,
                              "r8_task_savings_ms": oracle["r8_task_ms"] - rotated["r8_task_ms"],
                              "package_invocation_savings_ms": oracle["wall_ms"] - rotated["wall_ms"],
                              "r8_status_after_asset_change": rotated["r8_status"]}, sort_keys=True), flush=True)
            if not identical:
                raise QualificationError("Asset-only cached package disagrees with independently executed clean oracle")
    finally:
        asset.unlink(missing_ok=True)
        properties.unlink(missing_ok=True)
        if not existed:
            asset.parent.rmdir()


class Tests(unittest.TestCase):
    def test_exact_payload_and_asset_identity(self):
        with tempfile.TemporaryDirectory() as t:
            path = pathlib.Path(t) / "app.apk"
            def write(value, dex=b"dex\n039\0payload"):
                with zipfile.ZipFile(path, "w") as archive:
                    for name, data in {"AndroidManifest.xml": b"manifest",
                                       "resources.arsc": b"resources",
                                       "assets/dexopt/baseline.prof": b"profile",
                                       "classes.dex": dex, "lib/arm64-v8a/libsynthetic.so": b"native",
                                       ASSET: value, "META-INF/SYNTHETIC.SF": value}.items():
                        archive.writestr(name, data)
            write(VALUES[0])
            first, _ = inspect_payload(path, VALUES[0])
            write(VALUES[1])
            second, _ = inspect_payload(path, VALUES[1])
            self.assertEqual(first, second)
            with self.assertRaises(QualificationError):
                inspect_payload(path, VALUES[0])
            write(VALUES[1], b"dex\n039\0other")
            self.assertNotEqual(first, inspect_payload(path, VALUES[1])[0])

    def test_actual_r8_task_profile_status(self):
        template = '<td>:androidApp:minifyFullBenchmarkReleaseWithR8</td><td class="numeric">348.540s</td><td>{}</td>'
        self.assertEqual(profile_task(template.format("")), ("EXECUTED", 348540))
        self.assertEqual(profile_task(template.format("FROM-CACHE")), ("FROM-CACHE", 348540))
        for value in ("UP-TO-DATE", "FAILED"):
            with self.assertRaises(QualificationError):
                profile_task(template.format(value))
        with self.assertRaises(QualificationError):
            profile_task(template.format("") * 2)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test", action="store_true")
    modes.add_argument("--run", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__])
    else:
        try:
            execute(pathlib.Path(__file__).resolve().parents[2])
        except (QualificationError, OSError, subprocess.SubprocessError, zipfile.BadZipFile) as exc:
            detail = str(exc) if isinstance(exc, QualificationError) else "Package qualification command failed"
            parser.exit(1, f"Qualification failed: {detail}\n")
