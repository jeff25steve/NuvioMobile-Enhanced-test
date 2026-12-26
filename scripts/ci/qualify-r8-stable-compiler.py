#!/usr/bin/env python3
"""Isolated synthetic-config full-minified R8 compiler comparison."""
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
import unittest
import zipfile

BASE_VERSION = "9.5.29"
NEW_VERSION = "9.6.3"
NEW_SHA256 = "1b6a1ae2e088c7821256c71e1e5df7b0d0b1e4ed397bede779bfe116754895ac"
R8_TASK = ":androidApp:minifyFullBenchmarkReleaseWithR8"
MAX_TRACE_BYTES = 256 * 1024 * 1024
MAX_PACKET_BYTES = 4 * 1024 * 1024
PHASES = frozenset({
    b"Run prelude", b"Read app", b"Create AppView", b"Set app services",
    b"Collect synthetic inputs", b"Register references and more setup",
    b"Strip unused code", b"Run center tasks", b"Post optimization code stripping",
    b"Run postlude", b"LIR->IR->DEX", b"DexApplication.write",
})


class QualificationError(RuntimeError):
    pass


def read_varint(data, index):
    value = 0
    for shift in range(0, 70, 7):
        if index >= len(data):
            raise QualificationError("Truncated trace integer")
        byte = data[index]
        index += 1
        value |= (byte & 127) << shift
        if byte < 128:
            return value, index
    raise QualificationError("Invalid trace integer")


def fields(data):
    index = 0
    while index < len(data):
        key, index = read_varint(data, index)
        wire = key & 7
        if key >> 3 == 0:
            raise QualificationError("Invalid trace field")
        if wire == 0:
            value, index = read_varint(data, index)
        else:
            if wire == 2:
                size, index = read_varint(data, index)
            elif wire == 1:
                size = 8
            elif wire == 5:
                size = 4
            else:
                raise QualificationError("Unsupported trace wire type")
            if index + size > len(data):
                raise QualificationError("Truncated trace field")
            value = data[index:index + size]
            index += size
        yield key >> 3, value


def packet_stream(path):
    if not path.is_file() or path.is_symlink() or path.stat().st_size > MAX_TRACE_BYTES:
        raise QualificationError("Trace missing or outside qualification bounds")
    with path.open("rb") as stream:
        while tag := stream.read(1):
            # Perfetto Trace is a repeated length-delimited TracePacket (field 1).
            if tag != b"\x0a":
                raise QualificationError("Unknown trace packet type")
            size = 0
            for shift in range(0, 70, 7):
                raw = stream.read(1)
                if not raw:
                    raise QualificationError("Truncated packet length")
                size |= (raw[0] & 127) << shift
                if raw[0] < 128:
                    break
            else:
                raise QualificationError("Invalid packet length")
            if size > MAX_PACKET_BYTES:
                raise QualificationError("Trace packet exceeds qualification bounds")
            payload = stream.read(size)
            if len(payload) != size:
                raise QualificationError("Truncated trace packet")
            yield dict(fields(payload))


def phase_summary(path, version):
    root_name = ("R8 " + version).encode("ascii")
    active = start = phase_start = phase = None
    depth = 0
    completed = []
    phases = collections.Counter()
    for packet in packet_stream(path):
        if not isinstance(packet.get(8), int) or not isinstance(packet.get(11), bytes):
            continue
        stamp = packet[8]
        e = dict(fields(packet[11]))
        kind, track, name = e.get(9), e.get(11), e.get(23)
        if not isinstance(track, int):
            continue
        if kind == 1 and name == root_name:
            if active is not None or completed:
                raise QualificationError("Ambiguous R8 phase trace")
            active, start, depth = track, stamp, 1
        elif track == active:
            if kind == 1:
                depth += 1
                if depth == 2:
                    phase_start = stamp
                    phase = name.decode("ascii") if name in PHASES else "other"
            elif kind == 2:
                if depth == 2:
                    elapsed = stamp - phase_start
                    if elapsed < 0:
                        raise QualificationError("Nonmonotonic trace phase")
                    phases[phase] += elapsed
                depth -= 1
                if depth == 0:
                    if stamp <= start:
                        raise QualificationError("Invalid R8 duration")
                    completed.append(stamp - start)
                    active = None
    if active is not None or len(completed) != 1 or sum(phases.values()) > completed[0]:
        raise QualificationError("Incomplete or ambiguous R8 trace")
    return {"compiler_ms": round(completed[0] / 1_000_000),
            "phases_ms": {name: round(ns / 1_000_000) for name, ns in phases.items()}}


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


def profile_task_ms(text):
    rows = re.findall(re.escape(R8_TASK) + r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', text)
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


def with_override(settings, jar):
    anchor = "pluginManagement {\n"
    if settings.count(anchor) != 1 or any(c in str(jar) for c in "$\r\n"):
        raise QualificationError("Unexpected settings or compiler path")
    override = "    buildscript {\n        dependencies {\n            classpath(files(" + json.dumps(str(jar)) + "))\n        }\n    }\n"
    return settings.replace(anchor, anchor + override, 1)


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


def run_trial(root, work, label, version, key):
    trace = work / (label + ".perfetto")
    profile_root = root / "build/reports/profile"
    old_profiles = set(profile_root.glob("profile-*.html"))
    # Fresh Gradle process; identical compiler/worker memory budget in both
    # trials, no Gradle task cache and no APK publication.
    options = f"-Dcom.android.tools.r8.dumptracetofile={trace} -Dcom.android.tools.r8.trace.threads=0"
    env = os.environ.copy()
    env["JAVA_TOOL_OPTIONS"] = options
    command = [
        "./gradlew", ":composeApp:clean", ":androidApp:clean", ":androidApp:assembleFullBenchmarkRelease",
        "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
        "--no-build-cache", "--no-configuration-cache", "--no-daemon", "--console=plain",
        "--profile", "--max-workers=2", "--stacktrace",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC " + options,
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
    ]
    print(f"Qualifying {label}", flush=True)
    subprocess.run(command, cwd=root, env=env, check=True)
    new_profiles = set(profile_root.glob("profile-*.html")) - old_profiles
    if len(new_profiles) != 1:
        raise QualificationError("Expected one fresh Gradle profile")
    profile = new_profiles.pop()
    if profile.stat().st_size > 16 * 1024 * 1024:
        raise QualificationError("Gradle profile outside qualification bounds")
    task_ms = profile_task_ms(profile.read_text(encoding="utf-8"))
    mapping = root / "androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt"
    actual_version = mapping_version(mapping)
    if actual_version != version or mapping.stat().st_size < 1000:
        raise QualificationError("Unexpected or empty actual R8 mapping")
    apks = list((root / "androidApp/build/outputs/apk/full/benchmarkRelease").glob("*.apk"))
    if len(apks) != 1:
        raise QualificationError("Expected exactly one full benchmark APK")
    apk = apks[0]
    metrics = inspect_apk(apk)
    native = metrics.pop("native")
    facts = verify_apk(apk, root, key)
    classes = class_outputs(root)
    result = {"label": label, "r8_version": actual_version, "r8_task_ms": task_ms,
              "class_output_files": len(classes), "native_files": len(native), **metrics}
    try:
        result.update(phase_summary(trace, version))
    except QualificationError:
        # Exact measured Gradle task cost and verified APK remain useful when
        # a compiler/worker does not expose a compatible trace.
        result["phase_trace_available"] = False
    print(json.dumps(result, sort_keys=True), flush=True)
    return result, classes, native, facts


def execute(root, jar):
    if not os.environ.get("GITHUB_ACTIONS") == "true":
        raise QualificationError("Actual qualification runs only in an isolated Actions job")
    properties = root / "local.properties"
    settings = root / "settings.gradle.kts"
    if properties.exists() or properties.is_symlink() or settings.is_symlink() or any(
        name in os.environ for name in ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64")
    ):
        raise QualificationError("Qualification requires an isolated checkout without real runtime properties")
    with jar.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != NEW_SHA256:
            raise QualificationError("R8 candidate checksum mismatch")
    original = settings.read_bytes()
    with properties.open("x", encoding="utf-8") as stream:
        stream.write("NUVIO_SUPABASE_URL=https://example.invalid\n"
                     "NUVIO_SUPABASE_ANON_KEY=qualification-not-a-secret\n"
                     "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n")
    try:
        with tempfile.TemporaryDirectory(prefix="nuvio-r8-qualification-") as directory:
            work = pathlib.Path(directory)
            key = debug_key()
            base, base_classes, base_native, base_facts = run_trial(root, work, "embedded", BASE_VERSION, key)
            settings.write_text(with_override(original.decode("utf-8"), jar), encoding="utf-8")
            candidate, classes, native, facts = run_trial(root, work, "stable-candidate", NEW_VERSION, key)
            matched = classes == base_classes
            native_matched = native == base_native
            manifest_matched = facts == base_facts
            print(json.dumps({"class_outputs_equal": matched, "native_libraries_equal": native_matched,
                              "manifest_and_signer_equal": manifest_matched,
                              "r8_task_delta_ms": candidate["r8_task_ms"] - base["r8_task_ms"],
                              "dex_delta_bytes": candidate["dex_bytes"] - base["dex_bytes"],
                              "apk_delta_bytes": candidate["apk_bytes"] - base["apk_bytes"]},
                             sort_keys=True), flush=True)
            if not (matched and native_matched and manifest_matched):
                raise QualificationError("Comparable application input/output invariants were not established")
    finally:
        settings.write_bytes(original)
        properties.unlink()




def varint(value):
    out = bytearray()
    while value >= 128:
        out.append((value & 127) | 128)
        value >>= 7
    out.append(value)
    return bytes(out)


def value_field(tag, value):
    return varint(tag << 3) + varint(value)


def bytes_field(tag, value):
    return varint((tag << 3) | 2) + varint(len(value)) + value


def event(timestamp, kind, track=17, name=None):
    e = value_field(9, kind) + value_field(11, track)
    if name is not None:
        e += bytes_field(23, name)
    return bytes_field(1, value_field(8, timestamp) + bytes_field(11, e))


class Tests(unittest.TestCase):
    def test_trace_projects_only_known_top_level_phases_and_ignores_nested_and_other_tracks(self):
        ms = 1_000_000
        raw = (event(0, 1, name=b"R8 9.5.29")
               + event(1 * ms, 1, name=b"Read app")
               + event(2 * ms, 1, name=b"SECRET_CANARY")
               + event(3 * ms, 2)
               + event(5 * ms, 2)
               + event(5 * ms, 1, name=b"PRIVATE_PHASE")
               + event(6 * ms, 1, track=99, name=b"Read app")
               + event(9 * ms, 2, track=99)
               + event(10 * ms, 2)
               + event(11 * ms, 2))
        with tempfile.TemporaryDirectory() as t:
            path = pathlib.Path(t) / "trace"
            path.write_bytes(raw)
            self.assertEqual(phase_summary(path, "9.5.29"),
                             {"compiler_ms": 11, "phases_ms": {"Read app": 4, "other": 5}})

    def test_trace_rejects_truncation_wrong_compiler_and_multiple_roots(self):
        with tempfile.TemporaryDirectory() as t:
            p = pathlib.Path(t) / "trace"
            one = event(0, 1, name=b"R8 9.6.3") + event(1_000_000, 2)
            for raw in (one[:-1], one + one, event(0, 1, name=b"R8 9.5.29") + event(1000, 2)):
                p.write_bytes(raw)
                with self.assertRaises(QualificationError):
                    phase_summary(p, "9.6.3")

    def test_mapping_requires_r8_version(self):
        with tempfile.TemporaryDirectory() as t:
            p = pathlib.Path(t) / "mapping"
            p.write_text("# compiler: R8\n# compiler_version: 9.6.3\nexample.A -> a:\n")
            self.assertEqual(mapping_version(p), "9.6.3")
            p.write_text("# compiler_version: 9.6.3\n")
            with self.assertRaises(QualificationError):
                mapping_version(p)

    def test_profile_requires_actual_r8_execution(self):
        row = '<td>:androidApp:minifyFullBenchmarkReleaseWithR8</td><td class="numeric">348.540s</td><td></td>'
        self.assertEqual(profile_task_ms(row), 348540)
        for text in (row.replace('<td></td>', '<td>FROM-CACHE</td>'), row + row, ""):
            with self.assertRaises(QualificationError):
                profile_task_ms(text)

    def test_apk_requires_real_dex_resources_profile_and_arm64_only(self):
        with tempfile.TemporaryDirectory() as t:
            p = pathlib.Path(t) / "app.apk"
            entries = {"AndroidManifest.xml": b"manifest", "resources.arsc": b"resources",
                       "classes.dex": b"dex-one", "classes2.dex": b"dex-two",
                       "assets/dexopt/baseline.prof": b"profile", "lib/arm64-v8a/libexample.so": b"native"}
            with zipfile.ZipFile(p, "w") as archive:
                for name, value in entries.items():
                    archive.writestr(name, value)
            result = inspect_apk(p)
            self.assertEqual(result["dex_files"], 2)
            self.assertEqual(result["dex_bytes"], 14)
            self.assertEqual(len(result["native"]), 1)
            with zipfile.ZipFile(p, "a") as archive:
                archive.writestr("lib/x86/libexample.so", b"x")
            with self.assertRaises(QualificationError):
                inspect_apk(p)

    def test_override_uses_exact_existing_plugin_management(self):
        settings = "rootProject.name = \"Nuvio\"\npluginManagement {\n    repositories { google() }\n}\n"
        changed = with_override(settings, pathlib.Path("/tmp/compiler.jar"))
        self.assertIn('classpath(files("/tmp/compiler.jar"))', changed)
        self.assertIn("repositories { google() }", changed)
        with self.assertRaises(QualificationError):
            with_override("pluginManagement {}\n", pathlib.Path("/tmp/compiler.jar"))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test", action="store_true")
    modes.add_argument("--run", type=pathlib.Path, metavar="PINNED_R8_JAR")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__], exit=True)
    else:
        try:
            execute(pathlib.Path(__file__).resolve().parents[2], args.run.resolve())
        except (QualificationError, subprocess.CalledProcessError, OSError, zipfile.BadZipFile) as exc:
            # Paths and raw compiler records are not a diagnostic deliverable.
            message = str(exc) if isinstance(exc, QualificationError) else "Build or verification command failed"
            parser.exit(1, f"Qualification failed: {message}\n")
