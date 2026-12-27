#!/usr/bin/env python3
"""Actual minified Store APK trial through the cacheable generated-source task."""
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
import uuid
import time
import importlib.util
ORACLE_SPEC=importlib.util.spec_from_file_location("resource_encoded",pathlib.Path(__file__).with_name("qualify-resource-lazy-factory.py"))
ORACLE=importlib.util.module_from_spec(ORACLE_SPEC);ORACLE_SPEC.loader.exec_module(ORACLE)

BASE_VERSION = "9.5.29"
OUTLINE_PROOF = "3161cce774e912f823222bd3e639219587c5e246"
R8_TASK = ":androidApp:minifyFullBenchmarkReleaseWithR8"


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


# Sentry Gradle plugin 6.27.0 derives the UUID from the R8 mapping header's
# SHA-256 hash (Files.kt and SentryGenerateProguardUuidTask.kt). Validate that
# coupling; normalize only the single exact UUID value in its generated asset.
SENTRY_ASSET="assets/sentry-debug-meta.properties"
def verified_sentry_metadata(data,mapping):
    if len(data)>65536:raise QualificationError("Oversized generated Sentry metadata")
    with mapping.open(encoding="utf-8",errors="strict") as stream:
        lines=[stream.readline() for _ in range(21)]
    hashes=[m.group(1) for line in lines if (m:=re.fullmatch(r"# pg_map_hash: SHA-256 ([0-9a-f]{64})\n?",line))]
    if len(hashes)!=1:raise QualificationError("Expected one exact R8 mapping hash for Sentry")
    expected=str(uuid.UUID(bytes=hashlib.md5(hashes[0].encode(),usedforsecurity=False).digest(),version=3)).encode()
    pattern=rb"(?m)^io\.sentry\.ProguardUuids=([0-9a-f-]{36})$"
    if re.findall(pattern,data)!=[expected] or len(re.findall(rb"(?m)^io\.sentry\.ProguardUuids\s*[:=]",data))!=1 or len(re.findall(rb"(?m)^io\.sentry\.build-tool=gradle$",data))!=1:
        raise QualificationError("Generated Sentry metadata does not match actual R8 mapping")
    return re.sub(pattern,b"io.sentry.ProguardUuids=<verified-mapping-uuid>",data,count=1)


def payload_difference_categories(first,second):
    changed={n for n in set(first)|set(second) if first.get(n)!=second.get(n)}
    categories=collections.Counter()
    for name in changed:
        if name=="resources.arsc":category="resource_table"
        elif name=="AndroidManifest.xml":category="manifest"
        elif name==SENTRY_ASSET:category="sentry_other_metadata"
        elif name.startswith("assets/"):category="asset"
        elif name.startswith("res/"):category="resource"
        elif name.startswith("META-INF/"):category="meta_inf"
        elif name.startswith("lib/"):category="native"
        else:category="other"
        categories[category]+=1
    return dict(categories)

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
    facts["manifest_sha256"] = hashlib.sha256(manifest.encode()).hexdigest()
    subprocess.run(["python3","scripts/ci/verify-sentry-environment.py","--benchmark-app","benchmark"],cwd=root,input=manifest,text=True,check=True)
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


def class_outputs(root, distribution):
    # Compare emitted Kotlin/Java classfiles, not raw reports or Gradle caches.
    # This is corroborating input evidence, not a proof of every AGP R8 input.
    paths = (
        root / "composeApp/build/classes/kotlin",
        root / "androidApp/build/classes/kotlin",
        root / f"androidApp/build/tmp/kotlin-classes/{distribution}BenchmarkRelease",
        root / f"androidApp/build/intermediates/javac/{distribution}BenchmarkRelease",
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


def timed_build_command(distribution="playstore", transformed=False):
    # Match the ordinary benchmark JVM and worker limits. Instrumenting the
    # compiler itself can dominate the measured task; use Gradle task timing.
    return [
        "./gradlew", ":composeApp:clean", ":androidApp:clean", f":androidApp:assemble{distribution.capitalize()}BenchmarkRelease",
        "-Pnuvio.resource.compaction="+("shared" if transformed else "off"),
        f"-Pnuvio.android.distribution={distribution}", "-Pnuvio.ios.distribution=appstore",
        "--no-build-cache", "--configuration-cache", "--no-daemon", "--console=plain",
        "--profile", "--max-workers=2", "--stacktrace",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
    ]


def failure_summary(text):
    lines=text.splitlines();chosen=[x for x in lines if x.lstrip().startswith(('e:','error:','Error:'))][:8]
    start=next((i for i,line in enumerate(lines) if line.strip()=='* What went wrong:'),None)
    if start is not None:chosen+=lines[start+1:start+5]
    result=[]
    for line in chosen:
        if not line.strip() or line.lstrip().startswith('* '):continue
        line=re.sub(r'(?i)\b(?:https?://|file:)[^\s]+','<url>',line)
        line=re.sub(r'(?i)(password|token|secret|authorization|dsn|api[_-]?key)\s*[:=]\s*[^\s]+',r'\1=<redacted>',line)
        line=re.sub(r'(?<![A-Za-z0-9])(?:/[^\s:]+|[A-Za-z]:\\[^\s]+)','<path>',line)
        line=re.sub(r'"(?:\\.|[^"\\])*"','<quoted>',line)
        line=re.sub(r'[A-Za-z0-9_+/=-]{48,}','<opaque>',line)
        result.append(line.strip()[:250])
    return result


def verify_transform_task(root):
    # Cheap actual build-logic and source grammar proof before spending the
    # full cold Kotlin/R8 invocation. No compiler exclusion or generator edit.
    cmd=['./gradlew',':composeApp:compactCommonResourceAccessors','-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore','-Pnuvio.resource.compaction=shared','--configuration-cache','--no-build-cache','--console=plain','--stacktrace','--max-workers=2','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    with tempfile.TemporaryFile() as log:
        r=subprocess.run(cmd,cwd=root,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=420)
        if log.tell()>32*1024**2:raise QualificationError('Compaction task diagnostic exceeds bound')
        log.seek(0);text=log.read().decode('utf-8',errors='replace')
        print(json.dumps({'stage':'actual_supported_compaction_task','gradle_exit':r.returncode,'failure_summary':failure_summary(text) if r.returncode else []},sort_keys=True),flush=True)
        if r.returncode:raise QualificationError('Actual supported compaction task failed')
    verify_actual_transform(root)

def run_trial(root, label, version, key, distribution, transformed=False):
    profile_root = root / "build/reports/profile"
    old_profiles = set(profile_root.glob("profile-*.html"))
    command = timed_build_command(distribution,transformed)
    env = os.environ.copy()
    # Refuse inherited experimental R8 JVM options instead of silently
    # measuring a different compiler configuration.
    if any("com.android.tools.r8." in env.get(name, "") for name in
           ("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "GRADLE_OPTS")):
        raise QualificationError("Unexpected inherited R8 JVM options")
    print(f"Qualifying {label}", flush=True)
    started=time.monotonic()
    with tempfile.TemporaryFile() as log:
        run=subprocess.run(command,cwd=root,env=env,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=1400)
        if log.tell()>64*1024**2:raise QualificationError("Build diagnostic exceeds bound")
        log.seek(0);text=log.read().decode("utf-8",errors="replace")
        print(json.dumps({"label":label,"gradle_exit":run.returncode,"ir_mismatch":"EXPECT_ACTUAL_IR_MISMATCH" in text,"oom":"OutOfMemoryError" in text,"dependency_failure":"Could not resolve" in text,"unresolved_reference":"Unresolved reference" in text,"conflicting_declarations":"Conflicting declarations" in text,"compaction_task_reported": "Compose resource compaction:" in text,"failure_summary":failure_summary(text) if run.returncode else []},sort_keys=True),flush=True)
        if run.returncode:raise QualificationError("Actual minified compatibility build failed")
    new_profiles = set(profile_root.glob("profile-*.html")) - old_profiles
    if len(new_profiles) != 1:
        raise QualificationError("Expected one fresh Gradle profile")
    profile = new_profiles.pop()
    if profile.stat().st_size > 16 * 1024 * 1024:
        raise QualificationError("Gradle profile outside qualification bounds")
    profile_text=profile.read_text(encoding="utf-8")
    task_ms = profile_task_ms(profile_text,f":androidApp:minify{distribution.capitalize()}BenchmarkReleaseWithR8")
    kotlin_task_ms=profile_task_ms(profile_text,":composeApp:compileAndroidMain")
    mapping = root / f"androidApp/build/outputs/mapping/{distribution}BenchmarkRelease/mapping.txt"
    actual_version = mapping_version(mapping)
    if actual_version != version or mapping.stat().st_size < 1000:
        raise QualificationError("Unexpected or empty actual R8 mapping")
    apks = list((root / f"androidApp/build/outputs/apk/{distribution}/benchmarkRelease").glob("*.apk"))
    if len(apks) != 1:
        raise QualificationError("Expected exactly one full benchmark APK")
    apk = apks[0]
    metrics = inspect_apk(apk)
    native = metrics.pop("native")
    facts = verify_apk(apk, root, key)
    classes = class_outputs(root,distribution)
    result = {"label": label, "r8_version": actual_version, "r8_task_ms": task_ms,"kotlin_task_ms":kotlin_task_ms,
              "compaction_task_ms":profile_task_ms(profile_text,":composeApp:compactCommonResourceAccessors") if transformed else 0,
              "build_wall_ms":round((time.monotonic()-started)*1000),"class_output_files": len(classes), "native_files": len(native), **metrics}
    print(json.dumps(result, sort_keys=True), flush=True)
    with zipfile.ZipFile(apk) as archive:
        payload={}
        verified_sentry=False
        for entry in archive.infolist():
            name=entry.filename
            if entry.is_dir() or re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex",name) or name in ("assets/dexopt/baseline.prof","assets/dexopt/baseline.profm") or re.fullmatch(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))",name,re.IGNORECASE):continue
            if name==SENTRY_ASSET:
                payload[name]=hashlib.sha256(verified_sentry_metadata(archive.read(entry),mapping)).hexdigest();verified_sentry=True
            else:
                with archive.open(entry) as stream:payload[name]=hashlib.file_digest(stream,"sha256").hexdigest()
        if not verified_sentry:raise QualificationError("Expected mapping-bound Sentry debug metadata asset")
    return result, classes, native, facts, payload


def verify_actual_transform(root):
    # Compare the Java build logic's actual separate output against the earlier
    # independent Python grammar oracle. Never edit the original generator tree.
    source=root/ORACLE.SOURCE_ROOT/'commonMainResourceAccessors'
    target=root/'composeApp/build/generated/nuvio/compactResourceAccessors'
    originals={p.relative_to(source).as_posix():p for p in source.rglob('*') if p.is_file()}
    copies={p.relative_to(target).as_posix():p for p in target.rglob('*') if p.is_file()}
    if set(originals)!=set(copies) or any(p.is_symlink() for p in [*originals.values(),*copies.values()]):raise QualificationError('Generated source tree changed unexpectedly')
    strings={n:p.read_text() for n,p in originals.items() if re.fullmatch(r'String\d+\.commonMain\.kt',p.name)}
    if len(strings)!=48:raise QualificationError('Unexpected actual generated string inventory')
    encoded,extra,metrics=ORACLE.outline(strings)
    if extra or metrics['item_calls']!=93637 or metrics['encoded_groups']!=4539:raise QualificationError('Actual descriptor workload changed')
    factory,proof=ORACLE.shared_lazy_factory(encoded)
    expected={n:factory[n].encode() if n in factory else p.read_bytes() for n,p in originals.items()}
    changed=[n for n,p in copies.items() if p.read_bytes()!=expected[n]]
    report=root/'composeApp/build/reports/nuvio/resource-compaction.json'
    if not report.is_file() or report.stat().st_size>4096:raise QualificationError('Missing actual compaction task report')
    r=json.loads(report.read_text())
    print(json.dumps({'stage':'supported_transform_cross_language_oracle','output_files':len(copies),'exact_expected_source_files':len(copies)-len(changed),'mismatch_string_files':sum(n in strings for n in changed),'mismatch_other_files':sum(n not in strings for n in changed),**r},sort_keys=True),flush=True)
    if changed or r.get('mode')!='shared' or r.get('changed_files')!=48 or r.get('items')!=93637 or r.get('encoded_groups')!=4539 or r.get('shared_groups')!=4539:
        raise QualificationError('Actual compaction source/cross-language oracle differed')
    return ORACLE.sha_tree(source)


def execute(root,distribution):
    if os.environ.get("GITHUB_ACTIONS")!="true" or distribution!="playstore":raise QualificationError("Actual qualification requires isolated hosted Store distribution")
    props=root/"local.properties"
    if props.exists() or props.is_symlink() or any(name in os.environ for name in ("NUVIO_LOCAL_PROPERTIES_BASE64","LOCAL_PROPERTIES_BASE64")):raise QualificationError("Expected isolated checkout without real runtime properties")
    if subprocess.check_output(["git","status","--porcelain","--untracked-files=no"],cwd=root):raise QualificationError("Expected tracked checkout clean")
    subprocess.run(["python3","scripts/ci/prepare-host-runtime-properties.py"],cwd=root,check=True)
    try:
        key=debug_key()
        verify_transform_task(root)
        candidate,classes1,native1,facts1,payload1=run_trial(root,"supported-shared-compaction-first",BASE_VERSION,key,distribution,transformed=True)
        asset_root=root/'composeApp/build/generated/compose/resourceGenerator/preparedResources'
        asset1=ORACLE.sha_tree(asset_root);original_sources=verify_actual_transform(root)
        base,classes0,native0,facts0,payload0=run_trial(root,"original-generator-second",BASE_VERSION,key,distribution)
        asset0=ORACLE.sha_tree(asset_root)
        def consumer(classes):return {p:h for p,h in classes.items() if p.endswith('.class') and '/nuvio/composeapp/generated/resources/' not in p}
        consumers=consumer(classes0)==consumer(classes1)
        metrics={"distribution":distribution,"outline_proof":OUTLINE_PROOF,"candidate_first":True,"native_libraries_exact":native0==native1,"manifest_and_signer_exact":facts0==facts1,
            "non_code_apk_payload_equal_except_verified_sentry_uuid":payload0==payload1,"unexpected_payload_difference_categories":payload_difference_categories(payload0,payload1),"prepared_assets_exact":asset1==asset0,
            "generator_original_source_exact":ORACLE.sha_tree(root/ORACLE.SOURCE_ROOT/'commonMainResourceAccessors')==original_sources,
            "consumer_class_bytes_exact":consumers,"consumer_classes":len(consumer(classes0)),
            "apk_delta_bytes":candidate["apk_bytes"]-base["apk_bytes"],"dex_delta_bytes":candidate["dex_bytes"]-base["dex_bytes"],"profile_delta_bytes":candidate["profile_bytes"]-base["profile_bytes"],"r8_task_delta_ms":candidate["r8_task_ms"]-base["r8_task_ms"],"kotlin_task_delta_ms":candidate["kotlin_task_ms"]-base["kotlin_task_ms"],"compaction_task_ms":candidate["compaction_task_ms"],"combined_compiler_cost_delta_ms":candidate["kotlin_task_ms"]+candidate["r8_task_ms"]+candidate["compaction_task_ms"]-base["kotlin_task_ms"]-base["r8_task_ms"],"build_wall_delta_ms":candidate["build_wall_ms"]-base["build_wall_ms"],"order_confounded_timings":True}
        print(json.dumps(metrics,sort_keys=True),flush=True)
        if not all(metrics[k] for k in ("native_libraries_exact","manifest_and_signer_exact","non_code_apk_payload_equal_except_verified_sentry_uuid","prepared_assets_exact","generator_original_source_exact","consumer_class_bytes_exact")):raise QualificationError("Actual supported source compaction APK or consumer invariant differed")
    finally:props.unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def test_timed_command_has_no_compiler_instrumentation(self):
        command = timed_build_command("full")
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

    def test_mapping_bound_sentry_uuid_normalization(self):
        import uuid
        digest="a"*64
        expected=str(uuid.UUID(bytes=hashlib.md5(digest.encode(),usedforsecurity=False).digest(),version=3))
        with tempfile.TemporaryDirectory() as d:
            mapping=pathlib.Path(d)/"mapping.txt";mapping.write_text("# pg_map_hash: SHA-256 "+digest+"\nexample.A -> a:\n")
            good=(f"# Generated by sentry-android-gradle-plugin\nio.sentry.ProguardUuids={expected}\nio.sentry.build-tool=gradle\n").encode()
            normalized=verified_sentry_metadata(good,mapping)
            self.assertIn(b"io.sentry.ProguardUuids=<verified-mapping-uuid>",normalized)
            self.assertIn(b"io.sentry.build-tool=gradle",normalized)
            for invalid in (good.replace(expected.encode(),b"00000000-0000-0000-0000-000000000000"),good+good,good.replace(b"io.sentry.build-tool=gradle",b"io.sentry.build-tool=other")):
                with self.assertRaises(QualificationError):verified_sentry_metadata(invalid,mapping)
    def test_safe_failure_summary_redacts_paths_and_values(self):
        reason=failure_summary('e: file:///home/runner/checkout/Foo.kt:9:1 Conflicting declarations: "sensitive_value"\n* What went wrong:\nExecution failed for task ":composeApp:compileAndroidMain".\npassword=secretval\n')
        combined=' '.join(reason)
        self.assertIn('Conflicting declarations',combined)
        self.assertNotIn('/home/runner',combined)
        self.assertNotIn('sensitive_value',combined)
        self.assertNotIn('secretval',combined)
    def test_fixed_store_command(self):
        command=timed_build_command("playstore")
        self.assertIn(":androidApp:assemblePlaystoreBenchmarkRelease",command)
        self.assertIn("-Pnuvio.android.distribution=playstore",command)
        self.assertNotIn("-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources=true",command)
        transformed=timed_build_command("playstore",True)
        self.assertIn("--no-build-cache",transformed)
        self.assertIn("-Pnuvio.resource.compaction=shared",transformed)
        self.assertIn(":composeApp:clean",transformed)
        self.assertNotIn("-x",transformed)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test", action="store_true")
    modes.add_argument("--run", action="store_true")
    parser.add_argument("--distribution", choices=("full","playstore"), default="playstore")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__], exit=True)
    else:
        try:
            execute(pathlib.Path(__file__).resolve().parents[2], args.distribution)
        except (QualificationError, subprocess.SubprocessError, OSError, zipfile.BadZipFile) as exc:
            # Paths and raw compiler records are not a diagnostic deliverable.
            message = str(exc) if isinstance(exc, QualificationError) else "Build or verification command failed"
            parser.exit(1, f"Qualification failed: {message}\n")
