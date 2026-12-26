#!/usr/bin/env python3
"""Isolated full Android qualification of closed icon input elimination."""
import argparse
import collections
import decimal
import hashlib
import io
import json
import os
import pathlib
import re
import subprocess
import struct
import shutil
import time
import tempfile
import unittest
import zipfile

BASE_VERSION = "9.5.29"
R8_TASK = ":androidApp:minifyFullBenchmarkReleaseWithR8"
VERSION = "1.7.6"
GROUP = "androidx.compose.material"
DIGESTS = {
    "android.module": "ecd73336e136deb45edbaee0dea10f7a54901e1e7815c4bd1627097979893783",
    "android-actual.module": "60696a7ec18fce82370cc6e216a4f9eb216032d87cab40342e334a74723ebdab",
    "material-icons-extended.pom": "ac54af03fa805d636c0bfa458be16ac3598bfbb36dbec180f65a0618503fa3bd",
    "material-icons-extended-android.pom": "25d2174304c3179e6b3bfdd8ce3ce95c90a92c4bd4ae8e0c7b941e5817840060",
    "extended.aar": "07e97e52f35d789ef475d9c687e5ca46cc54f9a0d4af8e1dca92ac25fb21450c",
    "core.aar": "48d182051236b1dfec829b33bf4d3fd06d03c2876d532208e3f7490159d65c46",
}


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


def timed_build_command():
    # Match the ordinary benchmark JVM and worker limits. Instrumenting the
    # compiler itself can dominate the measured task; use Gradle task timing.
    return [
        "./gradlew", ":composeApp:clean", ":androidApp:clean", ":androidApp:assembleFullBenchmarkRelease",
        "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
        "--no-build-cache", "--configuration-cache", "--no-daemon", "--console=plain",
        "--profile", "--max-workers=2", "--stacktrace",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
    ]


def run_trial(root, label, version, key):
    profile_root = root / "build/reports/profile"
    old_profiles = set(profile_root.glob("profile-*.html"))
    command = timed_build_command()
    env = os.environ.copy()
    # Refuse inherited experimental R8 JVM options instead of silently
    # measuring a different compiler configuration.
    if any("com.android.tools.r8." in env.get(name, "") for name in
           ("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "GRADLE_OPTS")):
        raise QualificationError("Unexpected inherited R8 JVM options")
    print(f"Qualifying {label}", flush=True)
    started = time.monotonic()
    subprocess.run(command, cwd=root, env=env, check=True, timeout=1200)
    wall_ms = round((time.monotonic() - started) * 1000)
    new_profiles = set(profile_root.glob("profile-*.html")) - old_profiles
    if len(new_profiles) != 1:
        raise QualificationError("Expected one fresh Gradle profile")
    profile = new_profiles.pop()
    if profile.stat().st_size > 16 * 1024 * 1024:
        raise QualificationError("Gradle profile outside qualification bounds")
    profile_text = profile.read_text(encoding="utf-8")
    task_ms = profile_task_ms(profile_text)
    kotlin_task_ms = profile_task_ms(profile_text, ":composeApp:compileAndroidMain")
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
              "class_output_files": len(classes), "native_files": len(native),
              "kotlin_task_ms": kotlin_task_ms, "wall_ms": wall_ms, **metrics}
    print(json.dumps(result, sort_keys=True), flush=True)
    return result, classes, native, facts


def sha(path):
    if not path.is_file() or path.is_symlink():
        raise QualificationError("Expected regular artifact")
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_inputs(directory):
    for name, digest in DIGESTS.items():
        if sha(directory / name) != digest:
            raise QualificationError("Published icon input checksum mismatch: " + name)


def parse_icon_imports(source):
    result = set()
    for line in source.splitlines():
        if not re.match(r"^\s*import\s+androidx\.compose\.material\.icons\.", line):
            continue
        match = re.fullmatch(
            r"\s*import\s+androidx\.compose\.material\.icons\."
            r"(Icons|(?:automirrored\.)?(?:filled|outlined|rounded|sharp|twotone)\.[A-Za-z][A-Za-z0-9_]*)"
            r"(?:\s+as\s+[A-Za-z_][A-Za-z0-9_]*)?\s*", line)
        if not match:
            raise QualificationError("Unrecognized or wildcard icon import")
        if match[1] != "Icons":
            result.add("androidx/compose/material/icons/" + match[1].replace(".", "/") + "Kt.class")
    return result


def icon_imports(root):
    paths = subprocess.check_output(["git", "ls-files", "-z", "--", "*.kt"], cwd=root).split(b"\0")
    wanted = set()
    for raw in paths:
        if not raw:
            continue
        p = root / os.fsdecode(raw)
        if p.is_symlink() or not p.resolve().is_relative_to(root.resolve()):
            raise QualificationError("Unsafe tracked Kotlin source")
        source = p.read_text(encoding="utf-8")
        wanted |= parse_icon_imports(source)
        # Reject unknown fully qualified references in addition to imports.
        # Fully qualified Icons receivers are allowed only for a named style/icon;
        # extension resolution still requires the retained/core class.
        body = re.sub(r"(?m)^\s*import[^\n]*$", "", source)
        prefix = "androidx.compose.material.icons."
        for match in re.finditer(re.escape(prefix), body):
            code = body[match.end():]
            use = re.match(r"Icons\.(?:(AutoMirrored)\.)?(Default|Filled|Outlined|Rounded|Sharp|TwoTone)\.([A-Za-z][A-Za-z0-9_]*)", code)
            if not use:
                raise QualificationError("Unqualified icon reference or reflective lookup")
            style = "filled" if use[2] == "Default" else use[2].lower()
            wanted.add("androidx/compose/material/icons/" +
                       ("automirrored/" if use[1] else "") + style + "/" + use[3] + "Kt.class")
    if len(wanted) < 100:
        raise QualificationError("Expected actual Nuvio icon imports")
    return wanted


def classes_in(aar):
    with zipfile.ZipFile(aar) as z, zipfile.ZipFile(io.BytesIO(z.read("classes.jar"))) as j:
        names = [e.filename for e in j.infolist() if e.filename.endswith(".class")]
        if len(set(names)) != len(names):
            raise QualificationError("Duplicate icon class")
        return set(names)


def class_dependencies(data, available):
    # Conservative constant-pool class/descriptor closure within this library.
    if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
        raise QualificationError("Invalid class header")
    index = 1
    pos = 10
    count = struct.unpack_from(">H", data, 8)[0]
    utf = {}
    refs = []
    try:
        while index < count:
            tag = data[pos]
            pos += 1
            if tag == 1:
                length = struct.unpack_from(">H", data, pos)[0]
                pos += 2
                if pos + length > len(data):
                    raise QualificationError("Invalid constant-pool length")
                utf[index] = data[pos:pos+length].decode("utf-8", errors="replace")
                pos += length
            elif tag == 7:
                refs.append(struct.unpack_from(">H", data, pos)[0])
                pos += 2
            elif tag in (8, 16, 19, 20):
                pos += 2
            elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
                pos += 4
            elif tag in (5, 6):
                pos += 8
                index += 1
            elif tag == 15:
                pos += 3
            else:
                raise QualificationError("Unsupported class constant-pool tag")
            if pos > len(data):
                raise QualificationError("Truncated class constant pool")
            index += 1
        deps = {utf[i] + ".class" for i in refs}
        for value in utf.values():
            # Include descriptor references even when absent from CONSTANT_Class.
            deps.update(name + ".class" for name in re.findall(r"L([A-Za-z0-9_/$]+);", value))
            if value + ".class" in available:
                deps.add(value + ".class")
        return deps & available
    except (IndexError, KeyError, struct.error) as error:
        raise QualificationError("Malformed icon constant pool") from error


def slice_aar(source, output, wanted):
    with zipfile.ZipFile(source) as aar:
        entries = aar.infolist()
        if len({x.filename for x in entries}) != len(entries):
            raise QualificationError("Duplicate AAR entry")
        with zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as original:
            items = original.infolist()
            if len({e.filename for e in items}) != len(items):
                raise QualificationError("Duplicate JAR entry")
            classes = {e.filename for e in items if e.filename.endswith(".class")}
            if not wanted or not wanted <= classes:
                raise QualificationError("Missing selected extended icon class")
            keep = set(wanted)
            pending = list(keep)
            while pending:
                for dependency in class_dependencies(original.read(pending.pop()), classes) - keep:
                    keep.add(dependency)
                    pending.append(dependency)
            result = io.BytesIO()
            # Preserve exact compressed method, metadata and byte contents of
            # every selected class and all non-class entries. No recompiled UI.
            with zipfile.ZipFile(result, "w") as subset:
                for entry in items:
                    if entry.filename in classes and entry.filename not in keep:
                        continue
                    subset.writestr(entry, original.read(entry))
            with zipfile.ZipFile(output, "w") as sliced:
                for entry in entries:
                    sliced.writestr(entry, result.getvalue() if entry.filename == "classes.jar" else aar.read(entry))
            stats = {"input_classes": len(classes), "kept_classes": len(keep),
                     "input_uncompressed_class_bytes": sum(original.getinfo(n).file_size for n in classes),
                     "kept_uncompressed_class_bytes": sum(original.getinfo(n).file_size for n in keep)}
    stats.update({"input_aar_bytes": source.stat().st_size, "sliced_aar_bytes": output.stat().st_size})
    return stats


def make_slice(root, pinned, output):
    verify_inputs(pinned)
    wanted = icon_imports(root)
    extended = classes_in(pinned / "extended.aar")
    core = classes_in(pinned / "core.aar")
    if wanted - (extended | core):
        raise QualificationError("Referenced icon not found in exact published artifacts")
    stats = slice_aar(pinned / "extended.aar", output, wanted & extended)
    stats["source_import_classes"] = len(wanted)
    stats["core_classes"] = len(wanted & core)
    print(json.dumps(stats, sort_keys=True), flush=True)
    return stats


def local_repo(pinned, path, aar):
    prefix = path / "androidx/compose/material"
    parent = prefix / "material-icons-extended" / VERSION
    android = prefix / "material-icons-extended-android" / VERSION
    for target in (parent, android):
        target.mkdir(parents=True, exist_ok=False)
    shutil.copyfile(pinned / "android.module", parent / f"material-icons-extended-{VERSION}.module")
    shutil.copyfile(pinned / "material-icons-extended.pom", parent / f"material-icons-extended-{VERSION}.pom")
    shutil.copyfile(pinned / "material-icons-extended-android.pom", android / f"material-icons-extended-android-{VERSION}.pom")
    name = f"material-icons-extended-android-{VERSION}.aar"
    data = aar.read_bytes()
    (android / name).write_bytes(data)
    module = json.loads((pinned / "android-actual.module").read_text())
    changed = 0
    for variant in module["variants"]:
        for entry in variant.get("files", []):
            if entry["url"] != name:
                continue
            entry["size"] = len(data)
            for algorithm in ("sha512", "sha256", "sha1", "md5"):
                entry[algorithm] = hashlib.new(algorithm, data).hexdigest()
            changed += 1
    if changed != 2:
        raise QualificationError("Unexpected published Android AAR variant count")
    (android / f"material-icons-extended-android-{VERSION}.module").write_text(json.dumps(module))


def with_repository(settings, path):
    anchor = "dependencyResolutionManagement {\n    repositories {\n"
    if settings.count(anchor) != 1 or any(c in str(path) for c in "$\r\n"):
        raise QualificationError("Unexpected settings or local repository path")
    repo = "        exclusiveContent {\n" + \
           "            forRepository { maven { url = uri(" + json.dumps(str(path)) + ") } }\n" + \
           '            filter { includeModule("androidx.compose.material", "material-icons-extended"); ' + \
           'includeModule("androidx.compose.material", "material-icons-extended-android") }\n        }\n'
    return settings.replace(anchor, anchor + repo, 1)


def verify_resolved_artifact(root, script, expected):
    script.write_text(
        """gradle.projectsEvaluated {
    // Init scripts also run in included buildSrc; only the app project owns this check.
    def p = gradle.rootProject.findProject(':androidApp')
    if (p == null) return
    p.tasks.register('qualifyIconArtifact') {
        doLast {
            def artifacts = p.configurations.getByName('fullBenchmarkReleaseRuntimeClasspath').incoming.artifactView {
                componentFilter { id ->
                    id instanceof org.gradle.api.artifacts.component.ModuleComponentIdentifier &&
                    id.group == 'androidx.compose.material' && (id.module == 'material-icons-extended' || id.module == 'material-icons-extended-android') &&
                    id.version == '1.7.6'
                }
                attributes { attribute(org.gradle.api.artifacts.type.ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, 'aar') }
            }.artifacts.artifacts
            println('QUALIFICATION_ICON_COUNT=' + artifacts.size())
            if (artifacts.size() != 1) throw new GradleException('Expected one exact icon artifact')
            def file = artifacts.iterator().next().file
            def sha = java.security.MessageDigest.getInstance('SHA-256')
            file.withInputStream { input ->
                byte[] buffer = new byte[1048576]
                int len
                while ((len = input.read(buffer)) > 0) sha.update(buffer, 0, len)
            }
            println('QUALIFICATION_ICON_SHA256=' + sha.digest().encodeHex().toString())
        }
    }
}
""", encoding="utf-8")
    response = subprocess.run(["./gradlew", "--init-script", str(script),
                               "--no-daemon", "--no-configuration-cache", "--console=plain",
                               "--max-workers=2", "-Pnuvio.android.distribution=full",
                               "-Pnuvio.ios.distribution=appstore", ":androidApp:qualifyIconArtifact"],
                              cwd=root, check=False, capture_output=True, text=True, timeout=600)
    found = re.findall(r"(?m)^QUALIFICATION_ICON_SHA256=([0-9a-f]{64})$", response.stdout)
    if response.returncode or found != [expected]:
        # Synthetic-only resolution check. Publish bounded error context, not
        # raw Gradle reports or environment/property values.
        combined = response.stdout + "\n" + response.stderr
        counts = re.findall(r"(?m)^QUALIFICATION_ICON_COUNT=(\d+)$", combined)
        print(json.dumps({"resolution_returncode": response.returncode,
                          "observed_counts": counts, "observed_public_artifact_hashes": found,
                          "expected_public_artifact_hash": expected}, sort_keys=True), flush=True)
        for line in combined.splitlines():
            if (re.search(r"(?i)(what went wrong|could not|cannot|no matching|not found|failed|expected one exact icon|startup failed|unknown property|syntax error)", line)
                    and not re.search(r"(?i)(password|credential|secret|token|api.key|publishable|anon.key)", line)):
                print(line[:280], flush=True)
        raise QualificationError("Exact resolved Android icon artifact was not verified")


def payload_hashes(path):
    result = {}
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            if entry.is_dir() or re.fullmatch(r"META-INF/(?:MANIFEST[.]MF|[^/]+[.](?:SF|RSA|DSA|EC))", entry.filename):
                continue
            if entry.filename in result:
                raise QualificationError("Duplicate APK payload entry")
            with archive.open(entry) as stream:
                result[entry.filename] = hashlib.file_digest(stream, "sha256").hexdigest()
    return result


def execute(root, pinned):
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise QualificationError("Actual qualification runs only in an isolated Actions job")
    properties = root / "local.properties"
    settings = root / "settings.gradle.kts"
    if properties.exists() or properties.is_symlink() or settings.is_symlink() or any(
        name in os.environ for name in ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64",
                                      "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "TMDB_API_KEY", "SENTRY_DSN")
    ):
        raise QualificationError("Qualification requires an isolated checkout without real runtime properties")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Qualification requires a clean tracked checkout")
    original = settings.read_bytes()
    with tempfile.TemporaryDirectory(prefix="nuvio-icon-qualification-") as tmp:
        work = pathlib.Path(tmp)
        sliced = work / "slice.aar"
        make_slice(root, pinned, sliced)
        full_repo, slice_repo = work / "full-maven", work / "slice-maven"
        local_repo(pinned, full_repo, pinned / "extended.aar")
        local_repo(pinned, slice_repo, sliced)
        with properties.open("x", encoding="utf-8") as stream:
            stream.write("NUVIO_SUPABASE_URL=https://example.invalid\n"
                         "NUVIO_SUPABASE_ANON_KEY=qualification-not-a-secret\n"
                         "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n")
        try:
            key = debug_key()
            results = {}
            for label, repo, expected in (("full-icons", full_repo, DIGESTS["extended.aar"]),
                                          ("retained-icons", slice_repo, sha(sliced))):
                settings.write_text(with_repository(original.decode("utf-8"), repo), encoding="utf-8")
                verify_resolved_artifact(root, work / "verify-icon.gradle", expected)
                result, classes, native, facts = run_trial(root, label, BASE_VERSION, key)
                mapping = root / "androidApp/build/outputs/mapping/fullBenchmarkRelease/mapping.txt"
                apk = next((root / "androidApp/build/outputs/apk/full/benchmarkRelease").glob("*.apk"))
                results[label] = (result, classes, native, facts, sha(mapping), payload_hashes(apk))
            base, candidate = results["full-icons"], results["retained-icons"]
            parity = {"class_outputs_equal": base[1] == candidate[1],
                      "native_libraries_equal": base[2] == candidate[2],
                      "manifest_and_signer_equal": base[3] == candidate[3],
                      "mapping_bytes_equal": base[4] == candidate[4],
                      "all_non_signature_payloads_equal": base[5] == candidate[5]}
            if not parity["all_non_signature_payloads_equal"]:
                parity["payload_changed_entries"] = sum(base[5].get(k) != candidate[5].get(k) for k in set(base[5]) | set(candidate[5]))
            print(json.dumps({**parity, "kotlin_task_delta_ms": candidate[0]["kotlin_task_ms"] - base[0]["kotlin_task_ms"],
                              "r8_task_delta_ms": candidate[0]["r8_task_ms"] - base[0]["r8_task_ms"],
                              "invocation_delta_ms": candidate[0]["wall_ms"] - base[0]["wall_ms"]}, sort_keys=True), flush=True)
            if not all(parity[k] for k in ("class_outputs_equal", "native_libraries_equal",
                                          "manifest_and_signer_equal", "mapping_bytes_equal",
                                          "all_non_signature_payloads_equal")):
                raise QualificationError("Exact output equivalence not established")
        finally:
            settings.write_bytes(original)
            properties.unlink()


class Tests(unittest.TestCase):
    def test_timed_command_has_no_compiler_instrumentation(self):
        command = timed_build_command()
        self.assertIn("--no-build-cache", command)
        self.assertIn("--profile", command)
        self.assertIn("--configuration-cache", command)
        self.assertIn(":androidApp:assembleFullBenchmarkRelease", command)
        self.assertNotIn("com.android.tools.r8.", " ".join(command))
        self.assertNotIn("dumptrace", " ".join(command).lower())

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

    def test_slice_keeps_only_requested_classes_and_preserves_every_other_entry(self):
        # Minimal valid classfile constant pool with this_class java/lang/Object.
        clazz = b"\xca\xfe\xba\xbe\x00\x00\x00\x34\x00\x03\x01\x00\x10java/lang/Object\x07\x00\x01"
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            data = io.BytesIO()
            with zipfile.ZipFile(data, "w") as jar:
                jar.writestr("a/A.class", clazz)
                jar.writestr("a/B.class", clazz)
                jar.writestr("META-INF/example.kotlin_module", b"metadata")
            source, out = root / "input.aar", root / "slice.aar"
            with zipfile.ZipFile(source, "w") as aar:
                aar.writestr("classes.jar", data.getvalue())
                aar.writestr("AndroidManifest.xml", b"same")
            details = slice_aar(source, out, {"a/A.class"})
            self.assertEqual(details["kept_classes"], 1)
            with zipfile.ZipFile(out) as aar:
                self.assertEqual(aar.read("AndroidManifest.xml"), b"same")
                with zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as jar:
                    self.assertEqual(set(jar.namelist()), {"a/A.class", "META-INF/example.kotlin_module"})
                    self.assertEqual(jar.read("a/A.class"), clazz)
                    self.assertEqual(jar.read("META-INF/example.kotlin_module"), b"metadata")
            with self.assertRaises(QualificationError):
                slice_aar(source, out, {"a/Missing.class"})

    def test_import_scan_rejects_wildcard_and_unresolved_core(self):
        self.assertEqual(parse_icon_imports("import androidx.compose.material.icons.filled.Home\n"), {"androidx/compose/material/icons/filled/HomeKt.class"})
        for value in ("import androidx.compose.material.icons.filled.*\n",
                      "import androidx.compose.material.icons.filled.Home; import other.*\n"):
            with self.assertRaises(QualificationError):
                parse_icon_imports(value)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test", action="store_true")
    modes.add_argument("--local-slice", type=pathlib.Path, metavar="PINNED_ARTIFACTS_DIR")
    modes.add_argument("--run", type=pathlib.Path, metavar="PINNED_ARTIFACTS_DIR")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__], exit=True)
    elif args.local_slice:
        with tempfile.TemporaryDirectory() as tmp:
            make_slice(pathlib.Path(__file__).resolve().parents[2], args.local_slice, pathlib.Path(tmp) / "slice.aar")
    else:
        try:
            execute(pathlib.Path(__file__).resolve().parents[2], args.run.resolve())
        except (QualificationError, subprocess.SubprocessError, OSError, zipfile.BadZipFile) as exc:
            message = str(exc) if isinstance(exc, QualificationError) else "Build or verification command failed"
            parser.exit(1, f"Qualification failed: {message}\n")
