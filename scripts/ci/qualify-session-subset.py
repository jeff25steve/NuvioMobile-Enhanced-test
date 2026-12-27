#!/usr/bin/env python3
"""Actual minified Store APK trial retaining exact Media3 session platform root."""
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
import io
import copy
import importlib.util
import time

BASE_VERSION = "9.5.29"
PINNED_AAR_SHA = "bc7a495f10fb9964ffc76c50b3aea7e65af249d1b667af6713945a8dc181577e"
COMPONENT = "androidx.media3:media3-session:1.11.1"
SESSION_CLASS = "androidx/media3/session/BluetoothValidationActivity.class"
ROOT_SHA = "dcefbf1063d4fcb7380713625368ab0c32b35346fb89c002a1df4d4f804a4b9a"
SURFACE_SPEC=importlib.util.spec_from_file_location("surface",pathlib.Path(__file__).with_name("qualify-compiler-surface.py"))
SURFACE=importlib.util.module_from_spec(SURFACE_SPEC);SURFACE_SPEC.loader.exec_module(SURFACE)
SESSION_PREFIX = b"androidx/media3/session/"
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
        "./gradlew", *([] if transformed else [":composeApp:clean", ":androidApp:clean"]), f":androidApp:assemble{distribution.capitalize()}BenchmarkRelease",
        *(["-x", ":composeApp:generateResourceAccessorsForCommonMain"] if transformed else []),
        f"-Pnuvio.android.distribution={distribution}", "-Pnuvio.ios.distribution=appstore",
        "--no-build-cache", "--configuration-cache", "--no-daemon", "--console=plain",
        "--profile", "--max-workers=2", "--stacktrace",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
    ]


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
        print(json.dumps({"label":label,"gradle_exit":run.returncode,"ir_mismatch":"EXPECT_ACTUAL_IR_MISMATCH" in text,"oom":"OutOfMemoryError" in text,"dependency_failure":"Could not resolve" in text,"unresolved_reference":"Unresolved reference" in text,"duplicate_class":"Duplicate class" in text,"missing_class":"Missing class" in text},sort_keys=True),flush=True)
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
              "class_output_files": len(classes), "native_files": len(native), "build_wall_ms":round((time.monotonic()-started)*1000), **metrics}
    print(json.dumps(result, sort_keys=True), flush=True)
    dex_hashes={}
    with zipfile.ZipFile(apk) as archive:
        payload={}
        verified_sentry=False
        for entry in archive.infolist():
            name=entry.filename
            if re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex",name):
                with archive.open(entry) as stream:dex_hashes[name]=hashlib.file_digest(stream,"sha256").hexdigest()
                continue
            if entry.is_dir() or name in ("assets/dexopt/baseline.prof","assets/dexopt/baseline.profm") or re.fullmatch(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))",name,re.IGNORECASE):continue
            if name==SENTRY_ASSET:
                payload[name]=hashlib.sha256(verified_sentry_metadata(archive.read(entry),mapping)).hexdigest();verified_sentry=True
            else:
                with archive.open(entry) as stream:payload[name]=hashlib.file_digest(stream,"sha256").hexdigest()
        if not verified_sentry:raise QualificationError("Expected mapping-bound Sentry debug metadata asset")
    return result, classes, native, facts, payload,dex_hashes,mapping


def resolve_graph(root):
    with tempfile.TemporaryDirectory() as d:
        output=pathlib.Path(d)/'artifacts.json';env=os.environ.copy();env['NUVIO_SESSION_GRAPH_FILE']=str(output)
        cmd=['./gradlew',':androidApp:nuvioResolveSessionGraph','-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore','--init-script','scripts/gradle/qualify-session-input.init.gradle','--no-configuration-cache','--no-build-cache','--console=plain','--max-workers=2','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
        with tempfile.TemporaryFile() as log:
            r=subprocess.run(cmd,cwd=root,env=env,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=420)
            if log.tell()>32*1024**2:raise QualificationError('Artifact resolution diagnostics exceeded bound')
            log.seek(0);text=log.read().decode('utf-8',errors='replace')
            print(json.dumps({'stage':'resolved_actual_session_graph','gradle_exit':r.returncode,'dependency_failure':'Could not resolve' in text},sort_keys=True),flush=True)
            if r.returncode:raise QualificationError('Actual artifact graph resolution failed')
        if not output.is_file() or output.stat().st_size>2*1024**2:raise QualificationError('Missing resolved dependency graph')
        rows=json.loads(output.read_text())
    rows,_=SURFACE.distinct_rows(rows)
    if not 1<=len(rows)<=500:raise QualificationError('Unexpected resolved graph inventory')
    artifacts={};session=None;inbound=collections.Counter();total=0
    for row in rows:
        p=pathlib.Path(row['path']);coord=row['coordinate']
        if not p.is_file() or p.is_symlink() or p.stat().st_size>256*1024**2 or p.suffix not in ('.jar','.aar'):raise QualificationError('Unexpected resolved artifact')
        with p.open('rb') as binary:digest=hashlib.file_digest(binary,'sha256').hexdigest()
        artifacts.setdefault(coord,set()).add(digest)
        if coord==COMPONENT:
            if digest!=PINNED_AAR_SHA or session is not None:raise QualificationError('Unexpected actual Media3 session archive')
            session=p
        else:
            stats,refs=SURFACE.scan_artifact(p);total+=stats.get('class_bytes',0);inbound.update(refs)
    for p in (root/'composeApp/libs').glob('*.aar'):
        if p.name=='qualification-media3-session-root.aar':continue # own exact protected candidate root, not an external reference
        stats,refs=SURFACE.scan_artifact(p);inbound.update(refs);total+=stats.get('class_bytes',0)
    if total>2*1024**3:raise QualificationError('Dependency surface exceeded proof bound')
    if inbound['session'] or inbound['session_xml']:raise QualificationError('Actual external reference to session package found')
    return artifacts,session


def subset_session(source,target,strict=True):
    if strict:proof=SURFACE.session_root(source)
    with zipfile.ZipFile(source) as a:
        entries=SURFACE.inventory(a)
        with zipfile.ZipFile(io.BytesIO(a.read('classes.jar'))) as jar:
            original=SURFACE.inventory(jar);classes={n for n in original if n.endswith('.class')}
            if SESSION_CLASS not in classes or any(not n.startswith('androidx/media3/session/') for n in classes):raise QualificationError('Unexpected session class inventory')
            root=jar.read(SESSION_CLASS)
            if strict and hashlib.sha256(root).hexdigest()!=ROOT_SHA:raise QualificationError('Unexpected compatibility root bytes')
            buf=io.BytesIO()
            with zipfile.ZipFile(buf,'w') as new:
                for name,entry in original.items():
                    if name in classes and name!=SESSION_CLASS:continue
                    new.writestr(copy.copy(entry),jar.read(name))
            with zipfile.ZipFile(io.BytesIO(buf.getvalue())) as reduced:
                if set(SURFACE.inventory(reduced))!=(set(original)-classes)|{SESSION_CLASS} or any(reduced.read(n)!=jar.read(n) for n in reduced.namelist()):raise QualificationError('Compatibility root or metadata differs')
            facts={'all_session_classes':len(classes),'all_session_class_bytes':sum(original[n].file_size for n in classes),'retained_classes':1,'retained_class_bytes':len(root),'class_bytes_exact':True}
        with zipfile.ZipFile(target,'w') as new:
            for name,entry in entries.items():new.writestr(copy.copy(entry),buf.getvalue() if name=='classes.jar' else a.read(name))
        with zipfile.ZipFile(target) as reduced:
            if set(SURFACE.inventory(reduced))!=set(entries) or any(reduced.read(n)!=a.read(n) for n in entries if n!='classes.jar'):raise QualificationError('Session manifest or non-code AAR entry differs')
    return facts


def app_session_references(root,classes):
    refs=0
    for p in classes:
        if p.endswith('.class'):
            data=(root/p).read_bytes()
            if SESSION_PREFIX in data or SESSION_PREFIX.replace(b'/',b'.') in data:refs+=1
    return refs


def execute(root,distribution):
    if os.environ.get('GITHUB_ACTIONS')!='true' or distribution!='playstore':raise QualificationError('Expected isolated Store qualification')
    props=root/'local.properties';build=root/'composeApp/build.gradle.kts';subset=root/'composeApp/libs/qualification-media3-session-root.aar'
    if props.exists() or props.is_symlink() or subset.exists() or any(name in os.environ for name in ('NUVIO_LOCAL_PROPERTIES_BASE64','LOCAL_PROPERTIES_BASE64')):raise QualificationError('Unexpected runtime or qualification inputs')
    if subprocess.check_output(['git','status','--porcelain','--untracked-files=no'],cwd=root):raise QualificationError('Expected clean tracked checkout')
    raw=build.read_text();dep='implementation(libs.androidx.media3.session)'
    if raw.count(dep)!=1:raise QualificationError('Unexpected original Media3 dependency wiring')
    if SURFACE.source_references(root).get('session',0):raise QualificationError('Actual app source package reference present')
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        baseline_graph,source=resolve_graph(root)
        if source is None or COMPONENT not in baseline_graph:raise QualificationError('Missing actual session component')
        proof=subset_session(source,subset)
        print(json.dumps({'stage':'exact_session_root_cut',**proof,'all_noncode_aar_entries_exact':True},sort_keys=True),flush=True)
        # The actual first graph comparison showed that the removed module
        # selected androidx.media:media:1.7.0 over Cast's 1.6.0. Preserve the
        # exact original version explicitly rather than downgrade it.
        build.write_text(raw.replace(dep,'implementation(files("libs/qualification-media3-session-root.aar"))\n                implementation("androidx.media:media:1.7.0")'))
        candidate_graph,unexpected=resolve_graph(root)
        expected=dict(baseline_graph);expected.pop(COMPONENT)
        if unexpected is not None or candidate_graph!=expected:
            removed=set(expected)-set(candidate_graph);added=set(candidate_graph)-set(expected)
            print(json.dumps({'stage':'actual_dependency_graph_delta','removed_components':sorted(removed),'added_components':sorted(added),'changed_exact_artifact_hashes_count':sum(expected[k]!=candidate_graph[k] for k in set(expected)&set(candidate_graph))},sort_keys=True),flush=True)
            raise QualificationError('Removing session changed additional resolved component identities; preserve them explicitly before trial')
        key=debug_key()
        candidate,classes1,native1,facts1,payload1,dex1,mapping1=run_trial(root,'exact-session-root-first',BASE_VERSION,key,distribution)
        if app_session_references(root,classes1):raise QualificationError('Compiled consumer unexpectedly references session package')
        build.write_text(raw);subset.unlink(missing_ok=True)
        base,classes0,native0,facts0,payload0,dex0,mapping0=run_trial(root,'full-session-original-second',BASE_VERSION,key,distribution)
        if app_session_references(root,classes0):raise QualificationError('Original compiled consumer unexpectedly references session package')
        metrics={'distribution':distribution,'candidate_first':True,'exact_other_module_artifacts':True,'consumer_class_bytes_exact':{p:h for p,h in classes0.items() if p.endswith('.class')}=={p:h for p,h in classes1.items() if p.endswith('.class')},'manifest_and_signer_exact':facts0==facts1,'native_libraries_exact':native0==native1,'non_code_apk_payload_equal_except_verified_sentry_uuid':payload0==payload1,'unexpected_payload_difference_categories':payload_difference_categories(payload0,payload1),'dex_delta_bytes':candidate['dex_bytes']-base['dex_bytes'],'apk_delta_bytes':candidate['apk_bytes']-base['apk_bytes'],'r8_task_delta_ms':candidate['r8_task_ms']-base['r8_task_ms'],'kotlin_task_delta_ms':candidate['kotlin_task_ms']-base['kotlin_task_ms'],'wall_delta_ms':candidate['build_wall_ms']-base['build_wall_ms'],'order_confounded_timings':True,'production_change':False}
        print(json.dumps(metrics,sort_keys=True),flush=True)
        if not all(metrics[k] for k in ('consumer_class_bytes_exact','manifest_and_signer_exact','native_libraries_exact','non_code_apk_payload_equal_except_verified_sentry_uuid')):raise QualificationError('Actual session root APK or consumer invariant differed')
    finally:build.write_text(raw);subset.unlink(missing_ok=True);props.unlink(missing_ok=True)

class Tests(unittest.TestCase):
    def test_exact_root_and_all_noncode_entries_retained(self):
        with tempfile.TemporaryDirectory() as d:
            source=pathlib.Path(d)/'original.aar';dest=pathlib.Path(d)/'subset.aar';buf=io.BytesIO()
            with zipfile.ZipFile(buf,'w') as j:
                j.writestr(SESSION_CLASS,b'root');j.writestr('androidx/media3/session/Unused.class',b'unused')
            with zipfile.ZipFile(source,'w') as a:a.writestr('classes.jar',buf.getvalue());a.writestr('AndroidManifest.xml',b'protected');a.writestr('res/values/strings.xml',b'existing')
            result=subset_session(source,dest,False);self.assertEqual(result['retained_class_bytes'],4)
            with zipfile.ZipFile(dest) as a:
                self.assertEqual(a.read('AndroidManifest.xml'),b'protected');self.assertEqual(a.read('res/values/strings.xml'),b'existing')
                with zipfile.ZipFile(io.BytesIO(a.read('classes.jar'))) as j:self.assertEqual(j.namelist(),[SESSION_CLASS]);self.assertEqual(j.read(SESSION_CLASS),b'root')
    def test_unexpected_class_reference_detected(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);(root/'A.class').write_bytes(b'androidx/media3/session/SomeClass')
            self.assertEqual(app_session_references(root,{'A.class':'x'}),1)
    def test_rejects_missing_root(self):
        with tempfile.TemporaryDirectory() as d:
            source=pathlib.Path(d)/'a.aar';buf=io.BytesIO()
            with zipfile.ZipFile(buf,'w') as j:j.writestr('androidx/media3/session/Unused.class',b'unused')
            with zipfile.ZipFile(source,'w') as a:a.writestr('classes.jar',buf.getvalue())
            with self.assertRaises(QualificationError):subset_session(source,pathlib.Path(d)/'out.aar',False)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);mode=parser.add_mutually_exclusive_group(required=True);mode.add_argument('--self-test',action='store_true');mode.add_argument('--run',action='store_true');parser.add_argument('--distribution',choices=('playstore',),default='playstore');args=parser.parse_args()
    if args.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2],args.distribution)
        except (QualificationError,SURFACE.ProofError,subprocess.SubprocessError,OSError,zipfile.BadZipFile) as exc:parser.exit(1,'Qualification failed: '+(str(exc) if isinstance(exc,(QualificationError,SURFACE.ProofError)) else 'Build or verification command failed')+'\n')
