#!/usr/bin/env python3
"""Synthetic runtime getter, Kotlin and R8 boundary qualification; no production changes."""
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
KOTLIN_TASK = ":composeApp:compileAndroidMain"
ASSET = "assets/nuvio-runtime-qualification.bin"
URLS = ("https://runtime-boundary-alpha.example.invalid", "https://runtime-boundary-beta-rotation.example.invalid")
VALUES = tuple(b"NVC1" + len(url).to_bytes(2, "big") + url.encode("ascii") for url in URLS)
APP = "composeApp/src/androidMain/kotlin/com/nuvio/app/NuvioApplication.kt"
ANDROID = "composeApp/src/androidMain/kotlin/com/nuvio/app/core/network/RuntimeConfigQualification.kt"
COMMON = "composeApp/src/commonMain/kotlin/com/nuvio/app/core/network/RuntimeConfigQualification.kt"
IOS = "composeApp/src/iosMain/kotlin/com/nuvio/app/core/network/RuntimeConfigQualification.kt"
GRADLE = "composeApp/build.gradle.kts"
# Only a public synthetic URL is moved. Actual key-bearing values never enter this experiment.
ANDROID_SOURCE = """package com.nuvio.app.core.network

import java.io.DataInputStream
import java.io.InputStream

internal actual fun qualificationRuntimeUrl(): String = RuntimeConfigQualification.url()

object RuntimeConfigQualification {
    @Volatile private var configured: String? = null

    @JvmStatic
    @Synchronized
    fun install(input: InputStream) {
        val value = DataInputStream(input).use { stream ->
            check(configured == null) { "Runtime configuration already installed" }
            require(stream.readInt() == 0x4e564331) { "Runtime configuration schema mismatch" }
            val length = stream.readUnsignedShort()
            require(length in 1..512) { "Runtime configuration length invalid" }
            val bytes = ByteArray(length)
            stream.readFully(bytes)
            require(stream.read() == -1) { "Runtime configuration trailing bytes" }
            require(bytes.all { it.toInt() in 33..126 }) { "Runtime configuration encoding invalid" }
            bytes.toString(Charsets.US_ASCII)
        }
        // Research only, incapable of loading a live endpoint.
        val prefix = "https://runtime-boundary-"
        val suffix = ".example.invalid"
        require(value.startsWith(prefix) && value.endsWith(suffix) &&
            value.length > prefix.length + suffix.length &&
            (prefix.length until value.length - suffix.length).all {
                value[it] in 'a'..'z' || value[it] == '-'
            }) { "Runtime configuration is not synthetic" }
        configured = value
    }

    @JvmStatic
    fun url(): String = checkNotNull(configured) { "Runtime configuration not initialized" }
}
"""
JAVA_PROBE = """import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
public class GetterProbe {
    public static void main(String[] args) throws Exception {
        String expected = args[1];
        boolean cold = args[2].equals("cold");
        long begin = System.nanoTime();
        Class<?> loader = Class.forName("com.nuvio.app.core.network.RuntimeConfigQualification");
        Method install = loader.getMethod("install", InputStream.class);
        Class<?> config = Class.forName("com.nuvio.app.core.network.SupabaseConfig");
        Object singleton = config.getField("INSTANCE").get(null);
        Method getter = config.getMethod("getURL");
        if (cold) {
            long start = System.nanoTime();
            install.invoke(null, Files.newInputStream(Path.of(args[0])));
            long installNs = System.nanoTime() - start;
            if (!expected.equals(getter.invoke(singleton))) throw new AssertionError("Rotated getter mismatch");
            System.out.printf("getter_install_ns=%d getter_cold_probe_ns=%d%n", installNs, System.nanoTime() - begin);
            return;
        }
        byte[] asset = Files.readAllBytes(Path.of(args[0]));
        try {
            getter.invoke(singleton);
            throw new AssertionError("Getter accepted uninitialized state");
        } catch (InvocationTargetException expectedFailure) {
            if (!(expectedFailure.getCause() instanceof IllegalStateException)) throw expectedFailure;
        }
        for (byte[] bad : new byte[][] {
            new byte[0], new byte[] {78,86,67,48,0,1,65},
            new byte[] {78,86,67,49,2,1}, java.util.Arrays.copyOf(asset,asset.length+1)
        }) {
            try {
                install.invoke(null, new ByteArrayInputStream(bad));
                throw new AssertionError("Malformed asset accepted");
            } catch (InvocationTargetException expectedFailure) {
                if (!(expectedFailure.getCause() instanceof IllegalArgumentException)
                     && !(expectedFailure.getCause() instanceof EOFException)) throw expectedFailure;
            }
        }
        install.invoke(null, new ByteArrayInputStream(asset));
        if (!expected.equals(getter.invoke(singleton))) throw new AssertionError("Rotated getter mismatch");
        try {
            install.invoke(null, new ByteArrayInputStream(asset));
            throw new AssertionError("Repeated installation accepted");
        } catch (InvocationTargetException expectedFailure) {
            if (!(expectedFailure.getCause() instanceof IllegalStateException)) throw expectedFailure;
        }
        System.out.println("getter_lifecycle_pass");
    }
}
"""


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise QualificationError("Source anchor changed; qualification refused")
    return text.replace(old, new)


def install_probe(root):
    build = root / GRADLE
    app = root / APP
    originals = {build: build.read_bytes(), app: app.read_bytes()}
    generated = (root / COMMON, root / ANDROID, root / IOS)
    if any(file.exists() or file.is_symlink() for file in generated):
        raise QualificationError("Qualification source already present")
    build_text = replace_once(build.read_text(),
        '|    const val URL = ${supabaseUrl.get().toKotlinStringLiteral()}',
        '|    val URL: String get() = qualificationRuntimeUrl()')
    build_text = replace_once(build_text, '    @get:Input\n    abstract val supabaseUrl: Property<String>\n\n', '')
    build_text = replace_once(build_text, '    supabaseUrl.set(runtimeConfigValue("NUVIO_SUPABASE_URL"))\n', '')
    app_text = replace_once(app.read_text(), '    override fun onCreate() {',
        '    override fun attachBaseContext(base: android.content.Context) {\n'
        '        super.attachBaseContext(base)\n'
        '        com.nuvio.app.core.network.RuntimeConfigQualification.install(\n'
        '            base.assets.open("nuvio-runtime-qualification.bin"),\n'
        '        )\n'
        '    }\n\n'
        '    override fun onCreate() {')
    sources = (
        "package com.nuvio.app.core.network\ninternal expect fun qualificationRuntimeUrl(): String\n",
        ANDROID_SOURCE,
        'package com.nuvio.app.core.network\ninternal actual fun qualificationRuntimeUrl(): String = error("Android-only synthetic qualification")\n',
    )
    if any(not file.parent.is_dir() for file in generated):
        raise QualificationError("Expected source directory missing")
    try:
        build.write_text(build_text)
        app.write_text(app_text)
        for file, text in zip(generated, sources):
            file.write_text(text)
    except OSError:
        for path, content in originals.items():
            path.write_bytes(content)
        for path in generated:
            path.unlink(missing_ok=True)
        raise
    return originals, generated


def getter_classpath(root):
    target = root / "composeApp/build/classes/kotlin"
    candidates = list(target.rglob("SupabaseConfig.class"))
    if len(candidates) != 1:
        raise QualificationError("Expected one compiled runtime getter")
    classes = candidates[0].parents[5]
    # com/nuvio/app/core/network/SupabaseConfig.class -> Kotlin class root
    if not (classes / "com/nuvio/app/core/network/RuntimeConfigQualification.class").is_file():
        raise QualificationError("Expected compiled bounded loader")
    gradle_home = pathlib.Path(os.environ.get("GRADLE_USER_HOME", pathlib.Path.home()/".gradle"))
    stdlibs = list((gradle_home / "caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.5.0").rglob("kotlin-stdlib-2.5.0.jar"))
    if len(stdlibs) != 1:
        raise QualificationError("Expected exact Kotlin JVM standard library")
    return classes, stdlibs[0]


def runtime_probe(root, work, expected):
    classes, stdlib = getter_classpath(root)
    probe = work / "GetterProbe.java"
    probe.write_text(JAVA_PROBE)
    fixture = work / "probe.bin"
    fixture.write_bytes(expected)
    command = ["java", "-cp", os.pathsep.join(map(str, (classes, stdlib))),
               str(probe), str(fixture), expected[6:].decode("ascii")]
    timings = []
    for _ in range(5):
        result = tool_capture(command + ["cold"], root)
        match = re.fullmatch(r"getter_install_ns=(\d+) getter_cold_probe_ns=(\d+)", result)
        if not match:
            raise QualificationError("Missing compiled getter runtime result")
        timings.append((int(match[1]), int(match[2])))
    if tool_capture(command + ["lifecycle"], root) != "getter_lifecycle_pass":
        raise QualificationError("Missing compiled getter lifecycle verification")
    return {"getter_install_median_ns": sorted(t[0] for t in timings)[2],
            "getter_cold_probe_median_ns": sorted(t[1] for t in timings)[2],
            "getter_cold_probe_trials": len(timings)}


ANDROID_APP_PROBE = """package com.nuvio.runtime.qualification;
import android.app.Application;
import android.content.Context;
import android.util.Log;
import com.nuvio.app.core.network.RuntimeConfigQualification;
import com.nuvio.app.core.network.SupabaseConfig;
import java.security.MessageDigest;
public class ProbeApplication extends Application {
    @Override protected void attachBaseContext(Context base) {
        long attachBegin = System.nanoTime();
        super.attachBaseContext(base);
        long installBegin = System.nanoTime();
        try {
            RuntimeConfigQualification.install(base.getAssets().open("nuvio-runtime-qualification.bin"));
            long installNs = System.nanoTime() - installBegin;
            long getterBegin = System.nanoTime();
            String value = SupabaseConfig.INSTANCE.getURL();
            long getterNs = System.nanoTime() - getterBegin;
            long attachNs = System.nanoTime() - attachBegin;
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format(java.util.Locale.ROOT,"%02x",b & 255));
            Log.i("NuvioRuntimeBoundary", "attach_ns=" + attachNs + " install_ns=" + installNs
                + " getter_ns=" + getterNs + " value_sha256=" + hex);
        } catch (Exception e) {
            throw new IllegalStateException("Synthetic runtime qualification failed",e);
        }
    }
}
"""
ANDROID_ACTIVITY_PROBE = """package com.nuvio.runtime.qualification;
public class ProbeActivity extends android.app.Activity {
    @Override protected void onCreate(android.os.Bundle state) { super.onCreate(state); }
}
"""
ANDROID_MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android"
 package="com.nuvio.runtime.qualification" android:versionCode="1" android:versionName="1">
 <application android:name=".ProbeApplication" android:label="Runtime qualification">
  <activity android:name=".ProbeActivity" android:exported="true"/>
 </application>
</manifest>"""


def android_probe_apks(root, work, key):
    """Package actual compiled Kotlin getter classes in a minimal ABI-free APK.

    The full Nuvio benchmark APK is arm64-only; hosted x86_64 ART cannot be
    assumed to run it. This fixture has no network permission/native code.
    It measures the exact loader on Android, not full Nuvio startup.
    """
    sdk = pathlib.Path(os.environ["ANDROID_SDK_ROOT"])
    tools = sdk / "build-tools/36.0.0"
    android_jar = sdk / "platforms/android-36/android.jar"
    classes, stdlib = getter_classpath(root)
    probe = work / "android-probe"
    probe.mkdir()
    compiled = probe / "java"
    compiled.mkdir()
    dex = probe / "dex"
    dex.mkdir()
    sources = []
    for name, text in (("ProbeApplication.java", ANDROID_APP_PROBE), ("ProbeActivity.java", ANDROID_ACTIVITY_PROBE)):
        source = probe / name
        source.write_text(text)
        sources.append(str(source))
    manifest = probe / "AndroidManifest.xml"
    manifest.write_text(ANDROID_MANIFEST)
    subprocess.run(["javac", "--release", "8", "-cp", os.pathsep.join(map(str, (android_jar, classes, stdlib))),
                    "-d", str(compiled), *sources], cwd=root, check=True)
    package = classes / "com/nuvio/app/core/network"
    kotlin_classes = [package / name for name in ("RuntimeConfigQualification.class",
                       "RuntimeConfigQualificationKt.class", "SupabaseConfig.class")]
    if not all(path.is_file() for path in kotlin_classes):
        raise QualificationError("Missing exact compiled Kotlin runtime classes")
    subprocess.run([str(tools / "d8"), "--min-api", "24", "--lib", str(android_jar), "--output", str(dex),
                    *map(str, kotlin_classes), *map(str, compiled.rglob("*.class")), str(stdlib)], cwd=root, check=True)
    assets = probe / "assets"
    assets.mkdir()
    apks = []
    for index, value in enumerate(VALUES):
        (assets / pathlib.Path(ASSET).name).write_bytes(value)
        unaligned = probe / f"unaligned-{index}.apk"
        aligned = probe / f"probe-{index}.apk"
        subprocess.run([str(tools / "aapt2"), "link", "-I", str(android_jar), "--manifest", str(manifest),
                        "-A", str(assets), "--min-sdk-version", "24", "--target-sdk-version", "36",
                        "-o", str(unaligned)], cwd=root, check=True)
        with zipfile.ZipFile(unaligned, "a") as archive:
            for file in sorted(dex.glob("classes*.dex")):
                archive.write(file, file.name, compress_type=zipfile.ZIP_STORED)
        subprocess.run([str(tools / "zipalign"), "-f", "4", str(unaligned), str(aligned)], check=True)
        subprocess.run([str(tools / "apksigner"), "sign", "--ks", str(key),
                        "--ks-key-alias", "AndroidDebugKey", "--ks-pass", "pass:android",
                        "--key-pass", "pass:android", str(aligned)], check=True)
        subprocess.run([str(tools / "apksigner"), "verify", str(aligned)], check=True)
        apks.append(aligned)
    return apks


def android_runtime_probe(root, work, key):
    apks = android_probe_apks(root, work, key)
    sdk = pathlib.Path(os.environ["ANDROID_SDK_ROOT"])
    adb = [str(sdk / "platform-tools/adb"), "-s", "emulator-5556"]
    avdmanager = next(iter(sorted(sdk.glob("cmdline-tools/*/bin/avdmanager"), reverse=True)), None)
    if avdmanager is None or not os.access("/dev/kvm", os.R_OK | os.W_OK):
        raise QualificationError("Hosted Android ART qualification requires KVM and SDK AVD tools")
    subprocess.run([str(avdmanager), "create", "avd", "--force", "--name", "nuvio-runtime-boundary",
                    "--package", "system-images;android-36;google_apis;x86_64"],
                   input="no\n", text=True, check=True, stdout=subprocess.DEVNULL)
    emulator_log = work / "emulator.log"
    with emulator_log.open("wb") as log:
        process = subprocess.Popen([str(sdk / "emulator/emulator"), "-avd", "nuvio-runtime-boundary",
            "-port", "5556", "-no-window", "-no-audio", "-no-snapshot", "-wipe-data",
            "-no-boot-anim", "-gpu", "swiftshader_indirect", "-memory", "2048", "-cores", "2"],
            stdout=log, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 240
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise QualificationError("Android emulator stopped before boot")
                response = subprocess.run(adb + ["shell", "getprop", "sys.boot_completed"],
                    capture_output=True, text=True, timeout=15)
                if response.returncode == 0 and response.stdout.strip() == "1":
                    break
                time.sleep(3)
            else:
                raise QualificationError("Android emulator boot timeout")
            for index, apk in enumerate(apks):
                tool_capture(adb + ["install", "-r", str(apk)], root)
                digest = hashlib.sha256(URLS[index].encode("ascii")).hexdigest()
                timings = []
                for _ in range(5):
                    tool_capture(adb + ["shell", "am", "force-stop", "com.nuvio.runtime.qualification"], root)
                    tool_capture(adb + ["logcat", "-c"], root)
                    tool_capture(adb + ["shell", "am", "start", "-W", "-n",
                                      "com.nuvio.runtime.qualification/.ProbeActivity"], root)
                    log_text = tool_capture(adb + ["logcat", "-d", "-s", "NuvioRuntimeBoundary:I", "*:S"], root)
                    matches = re.findall(r"attach_ns=(\d+) install_ns=(\d+) getter_ns=(\d+) value_sha256=([a-f0-9]{64})", log_text)
                    if len(matches) != 1 or matches[0][3] != digest:
                        raise QualificationError("Android ART getter identity or cold timing missing")
                    timings.append(tuple(map(int, matches[0][:3])))
                print(json.dumps({"android_runtime_fixture": index, "cold_trials": len(timings),
                    "attach_median_ns": sorted(t[0] for t in timings)[2],
                    "install_median_ns": sorted(t[1] for t in timings)[2],
                    "getter_median_ns": sorted(t[2] for t in timings)[2]}, sort_keys=True), flush=True)
        finally:
            process.terminate()
            try:
                process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=15)


def write_properties(path):
    path.write_text("NUVIO_SUPABASE_ANON_KEY=synthetic-runtime-boundary\n"
                    "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n")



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


def profile_task(text, task=R8_TASK):
    rows = re.findall(re.escape(task) + r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', text)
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
                data = archive.read(entry)
                if data[:4] != b"dex\n":
                    raise QualificationError("Invalid DEX header")
                if any(value.encode("ascii") in data for value in URLS):
                    raise QualificationError("R8 output contains volatile runtime data")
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
    response = subprocess.run(command, cwd=root, check=False, capture_output=True, text=True, timeout=90)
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
    command.append(":composeApp:clean")
    command.extend([":androidApp:clean", ":androidApp:assembleFullBenchmarkRelease",
                    "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
                    "--build-cache" if cached else "--no-build-cache", "--configuration-cache",
                    "--console=plain", "--max-workers=2", "--stacktrace", "--profile",
                    "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                    "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"])
    statuses = {R8_TASK: set(), KOTLIN_TASK: set()}
    started = time.monotonic()
    print(f"Qualifying {stage}", flush=True)
    with subprocess.Popen(command, cwd=root, env=env, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            for task in statuses:
                target = f"> Task {task}"
                if line.strip() == target or line.strip().startswith(target + " "):
                    statuses[task].add(line.strip())
        if process.wait():
            raise QualificationError(f"{stage}: Gradle package failed")
    wall_ms = round((time.monotonic() - started) * 1000)
    new_profiles = set(profile_root.glob("profile-*.html")) - old_profiles
    if len(new_profiles) != 1:
        raise QualificationError("Expected one fresh Gradle profile")
    profile = new_profiles.pop()
    if profile.stat().st_size > 16 * 1024 * 1024:
        raise QualificationError("Gradle profile outside qualification bounds")
    profile_text = profile.read_text(encoding="utf-8")
    outcome, task_ms = profile_task(profile_text)
    kotlin_status, kotlin_ms = profile_task(profile_text, KOTLIN_TASK)
    for task, status in ((R8_TASK, outcome),(KOTLIN_TASK, kotlin_status)):
        target = f"> Task {task}" + (" FROM-CACHE" if status == "FROM-CACHE" else "")
        if statuses[task] != {target}:
            raise QualificationError("Task profile and actual task outcome disagree")
        if (first or not cached) and status != "EXECUTED":
            raise QualificationError("Expected independently executed baseline/oracle")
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
    getter = runtime_probe(root, work, expected)
    # Neither rotated synthetic marker may be embedded in Kotlin class outputs.
    for rel in classes:
        data = (root / rel).read_bytes()
        if any(value.encode("ascii") in data for value in URLS):
            raise QualificationError("Compiler output contains volatile runtime data")
    result = {"stage": stage, "r8_status": outcome, "r8_task_ms": task_ms,
              "kotlin_status": kotlin_status, "kotlin_task_ms": kotlin_ms, **getter,
              "wall_ms": wall_ms, "r8_version": version, "class_files": len(classes), **metrics}
    print(json.dumps(result, sort_keys=True), flush=True)
    return result, (payload, mapping_hash, facts, classes)


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in (
            "NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
            "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
            "SENTRY_DSN", "TMDB_API_KEY", "TRAKT_CLIENT_ID", "SIMKL_CLIENT_ID",
            "MDBLIST_CLIENT_ID", "OMDB_API_KEY", "PREMIUMIZE_CLIENT_ID",
            "NUVIO_RELEASE_STORE_FILE", "NUVIO_RELEASE_STORE_PASSWORD",
            "NUVIO_RELEASE_KEY_PASSWORD", "GRADLE_ENCRYPTION_KEY")):
        raise QualificationError("Qualification requires isolated Actions checkout without real runtime properties")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Qualification requires clean tracked checkout")
    properties = root / "local.properties"
    asset = root / "androidApp/src/main" / ASSET
    if any(p.exists() or p.is_symlink() for p in (properties, asset)) or not asset.resolve().is_relative_to(root.resolve()):
        raise QualificationError("Refusing existing runtime properties or asset")
    existed = asset.parent.is_dir()
    asset.parent.mkdir(parents=True, exist_ok=True)
    with properties.open("x", encoding="utf-8"):
        pass
    write_properties(properties)
    originals, generated = install_probe(root)
    try:
        with asset.open("xb") as file:
            file.write(VALUES[0])
        with tempfile.TemporaryDirectory(prefix="nuvio-runtime-boundary-") as directory:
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
            if exact != reused or rotated["r8_status"] != "FROM-CACHE" or rotated["kotlin_status"] != "FROM-CACHE":
                print(json.dumps({"runtime_data_boundary_qualification": False,
                                  "baseline_other_payload_mapping_signer_classes_exact": exact == reused,
                                  "r8_status_after_asset_change": rotated["r8_status"]}, sort_keys=True), flush=True)
                raise QualificationError("Rotated runtime data did not establish exact Kotlin/R8 cache reuse")
            oracle, clean = run_trial(root, work, "clean-oracle", key, VALUES[1], cached=False)
            identical = reused == clean
            print(json.dumps({"runtime_data_boundary_qualification": identical,
                              "exact_clean_oracle": identical,
                              "r8_task_savings_ms": oracle["r8_task_ms"] - rotated["r8_task_ms"],
                              "kotlin_task_savings_ms": oracle["kotlin_task_ms"] - rotated["kotlin_task_ms"],
                              "package_invocation_savings_ms": oracle["wall_ms"] - rotated["wall_ms"],
                              "r8_status_after_asset_change": rotated["r8_status"]}, sort_keys=True), flush=True)
            if not identical:
                raise QualificationError("Rotated runtime data cached package disagrees with independently executed clean oracle")
            android_runtime_probe(root, work, key)
            print(json.dumps({"android_art_runtime_fixture_pass": True}), flush=True)
    finally:
        for path, content in originals.items():
            path.write_bytes(content)
        for path in generated:
            path.unlink(missing_ok=True)
        asset.unlink(missing_ok=True)
        properties.unlink(missing_ok=True)
        if not existed:
            asset.parent.rmdir()


class Tests(unittest.TestCase):
    def test_isolated_patch_uses_exact_anchors_and_removes_compiler_input(self):
        repo = pathlib.Path(__file__).resolve().parents[2]
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            for relative in (GRADLE, APP):
                target = root / relative
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes((repo / relative).read_bytes())
            for relative in (COMMON, ANDROID, IOS):
                (root / relative).parent.mkdir(parents=True, exist_ok=True)
            originals, generated = install_probe(root)
            build = (root / GRADLE).read_text()
            self.assertNotIn("abstract val supabaseUrl:", build)
            self.assertNotIn("supabaseUrl.set(", build)
            self.assertIn("val URL: String get() = qualificationRuntimeUrl()", build)
            self.assertIn("override fun attachBaseContext", (root / APP).read_text())
            self.assertEqual(len(generated), 3)
            self.assertEqual(len(originals), 2)
            self.assertNotIn(URLS[0], (root / ANDROID).read_text())
            with self.assertRaises(QualificationError):
                install_probe(root)

    def test_asset_is_bounded_versioned_nonsecret_and_distinct(self):
        for url, data in zip(URLS, VALUES):
            self.assertEqual(data[:4], b"NVC1")
            self.assertEqual(int.from_bytes(data[4:6], "big"), len(url))
            self.assertEqual(data[6:], url.encode("ascii"))
            self.assertTrue(url.endswith(".invalid"))
        self.assertNotEqual(VALUES[0], VALUES[1])

    def test_android_fixture_uses_actual_getter_and_has_no_network_permission(self):
        self.assertIn("RuntimeConfigQualification.install(base.getAssets().open", ANDROID_APP_PROBE)
        self.assertIn("SupabaseConfig.INSTANCE.getURL()", ANDROID_APP_PROBE)
        self.assertIn("super.attachBaseContext(base)", ANDROID_APP_PROBE)
        self.assertNotIn("uses-permission", ANDROID_MANIFEST)
        self.assertNotIn("android.permission.INTERNET", ANDROID_MANIFEST)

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
