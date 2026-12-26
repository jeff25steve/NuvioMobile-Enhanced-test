#!/usr/bin/env python3
"""Isolated actual minified Store APK trial of a byte-exact Material icon subset."""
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
import time

BASE_VERSION = "9.5.29"
PINNED_AAR_SHA = "07e97e52f35d789ef475d9c687e5ca46cc54f9a0d4af8e1dca92ac25fb21450c"
ICON_CLASS = re.compile(rb"androidx[/.]compose[/.]material[/.]icons[/.](?:automirrored[/.])?(?:filled|rounded|outlined|sharp|twotone)[/.][A-Z_][A-Za-z0-9_]*Kt")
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


# Strict inventory: the upstream library contains individual FooKt classes only.
# Retain its exact non-class entries, Android manifest/resources and Kotlin metadata.
ICON_ENTRY=re.compile(r"androidx/compose/material/icons/(?:automirrored/)?(?:filled|rounded|outlined|sharp|twotone)/[A-Z_][A-Za-z0-9_]*Kt\.class")
IMPORT=re.compile(r"(?m)^\s*import\s+(androidx\.compose\.material\.icons\.(?:automirrored\.)?(?:filled|rounded|outlined|sharp|twotone)\.[A-Z_][A-Za-z0-9_]*)(?:\s+as\s+\w+)?\s*$")

def selected_from_source(root):
    paths=subprocess.check_output(["git","ls-files","-z","composeApp/src","androidApp/src","baselineProfile/src"],cwd=root).split(b"\0")
    selected=set()
    for raw in paths:
        if not raw.endswith(b".kt"):continue
        path=root/os.fsdecode(raw)
        if not path.is_file() or path.is_symlink():raise QualificationError("Missing tracked Kotlin source")
        text=path.read_text(encoding="utf-8")
        if re.search(r"(?m)^\s*import\s+androidx\.compose\.material\.icons\..*\*",text):raise QualificationError("Wildcard icon imports require explicit qualification")
        for name in IMPORT.findall(text):selected.add(name.replace(".","/")+"Kt.class")
    if len(selected)<100:raise QualificationError("Unexpected actual app icon import inventory")
    return selected

def class_references(data):
    return {match.decode().replace(".","/")+".class" for match in ICON_CLASS.findall(data)}

def actual_references(root,classes,mapping):
    refs=set()
    for rel in classes:
        if rel.endswith(".class"):refs.update(class_references((root/rel).read_bytes()))
    # Mapping includes retained top-level icons and original inline origins.
    if mapping.stat().st_size>512*1024**2:raise QualificationError("Mapping exceeds bounded streaming proof budget")
    with mapping.open("rb") as stream:
        while line:=stream.readline(1024**2+1):
            if len(line)>1024**2:raise QualificationError("Mapping line exceeds proof budget")
            refs.update(class_references(line))
    return refs

def inventory(archive):
    entries=archive.infolist()
    names=[i.filename for i in entries]
    if len(names)!=len(set(names)) or any(n.startswith('/') or '..' in n.split('/') or '\\' in n for n in names):
        raise QualificationError("Unexpected duplicate or unsafe dependency ZIP member")
    return {i.filename:i for i in entries}

def subset_aar(source,destination,requested,strict_count=True):
    with zipfile.ZipFile(source) as outer:
        original=inventory(outer)
        if 'classes.jar' not in original:raise QualificationError("Missing icon class archive")
        with zipfile.ZipFile(io.BytesIO(outer.read('classes.jar'))) as jar:
            entries=inventory(jar)
            icons={n for n in entries if n.endswith('.class')}
            if not icons or any(not ICON_ENTRY.fullmatch(n) for n in icons):raise QualificationError("Unexpected non-icon class in pinned library")
            if strict_count and len(icons)!=11105:raise QualificationError("Pinned extended icon inventory changed")
            chosen=icons&requested
            if not chosen or len(chosen)>=len(icons):raise QualificationError("No useful subset of actual icon library")
            buffer=io.BytesIO()
            with zipfile.ZipFile(buffer,'w') as reduced:
                for name,entry in entries.items():
                    if name in icons and name not in chosen:continue
                    reduced.writestr(copy.copy(entry),jar.read(name))
            with zipfile.ZipFile(io.BytesIO(buffer.getvalue())) as reduced:
                retained=inventory(reduced)
                if set(retained)!=(set(entries)-icons)|chosen or any(reduced.read(n)!=jar.read(n) for n in retained):
                    raise QualificationError("Selected classes or metadata not byte-identical")
            facts={"all_icon_classes":len(icons),"selected_icon_classes":len(chosen),"all_icon_class_bytes":sum(entries[n].file_size for n in icons),"selected_icon_class_bytes":sum(entries[n].file_size for n in chosen),"exact_selected_class_bytes":True}
        with zipfile.ZipFile(destination,'w') as reduced:
            for name,entry in original.items():reduced.writestr(copy.copy(entry),buffer.getvalue() if name=='classes.jar' else outer.read(name))
        with zipfile.ZipFile(destination) as reduced:
            if set(inventory(reduced))!=set(original) or any(reduced.read(n)!=outer.read(n) for n in original if n!='classes.jar'):
                raise QualificationError("Non-code AAR entries changed")
    facts.update(original_aar_bytes=source.stat().st_size,selected_aar_bytes=destination.stat().st_size)
    return facts,chosen

def resolve_icon_graph(root):
    # Use the actual Gradle artifact view, not an assumed Gradle cache layout.
    # Exact official component and archive hash were verified by #621.
    with tempfile.TemporaryDirectory() as d:
        output=pathlib.Path(d)/'resolved.json';env=os.environ.copy();env['NUVIO_ICON_INPUT_FILE']=str(output)
        cmd=['./gradlew',':androidApp:nuvioResolveMaterialIconInput','-Pnuvio.android.distribution=playstore','-Pnuvio.ios.distribution=appstore','--init-script','scripts/gradle/qualify-material-icon-input.init.gradle','--no-configuration-cache','--no-build-cache','--console=plain','--max-workers=2','-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
        with tempfile.TemporaryFile() as log:
            r=subprocess.run(cmd,cwd=root,env=env,stdout=log,stderr=subprocess.STDOUT,check=False,timeout=420)
            if log.tell()>32*1024**2:raise QualificationError('Artifact resolution diagnostics exceeded bound')
            log.seek(0);text=log.read().decode('utf-8',errors='replace')
            print(json.dumps({'stage':'resolved_actual_icon_graph','gradle_exit':r.returncode,'dependency_failure':'Could not resolve' in text},sort_keys=True),flush=True)
            if r.returncode:raise QualificationError('Actual artifact graph resolution failed')
        if not output.is_file() or output.stat().st_size>2*1024**2:raise QualificationError('Missing actual local resolved artifact graph')
        rows=json.loads(output.read_text())
    if not isinstance(rows,list) or not 1<=len(rows)<=500:raise QualificationError('Unexpected resolved graph inventory')
    paths=set();exact=set();refs=set()
    for row in rows:
        if not isinstance(row,dict) or set(row)!={'coordinate','path'}:raise QualificationError('Malformed actual artifact graph')
        p=pathlib.Path(row['path']);coordinate=row['coordinate']
        if not p.is_absolute() or not p.is_file() or p.is_symlink():raise QualificationError('Unexpected resolved artifact')
        if coordinate=='androidx.compose.material:material-icons-extended-android:1.7.6':
            if hashlib.sha256(p.read_bytes()).hexdigest()!=PINNED_AAR_SHA:raise QualificationError('Resolved icon input SHA mismatch')
            exact.add(p);continue
        paths.add(p)
    if len(exact)!=1:raise QualificationError('Expected exactly one actual resolved icon AAR')
    # Preserve icon references from the actual dependencies as well as tracked
    # application imports. This is conservative, not proof of reflection closure.
    paths.update((root/'composeApp/libs').glob('*.aar'))
    scanned=0
    def jar_refs(z):
        nonlocal scanned
        for name,entry in inventory(z).items():
            if name.endswith('.class'):
                scanned+=entry.file_size
                if entry.file_size>32*1024**2 or scanned>2*1024**3:raise QualificationError('Dependency reference scan exceeded bounds')
                refs.update(class_references(z.read(entry)))
    for p in paths:
        if not p.is_file() or p.is_symlink() or p.stat().st_size>256*1024**2:raise QualificationError('Invalid reference-scan artifact')
        with zipfile.ZipFile(p) as z:
            if p.suffix=='.jar':jar_refs(z)
            elif p.suffix=='.aar':
                for name,entry in inventory(z).items():
                    if name=='classes.jar' or re.fullmatch(r'libs/[^/]+\.jar',name):
                        if entry.file_size>128*1024**2:raise QualificationError('Nested reference-scan JAR exceeds bound')
                        with zipfile.ZipFile(io.BytesIO(z.read(entry))) as j:jar_refs(j)
            else:raise QualificationError('Unknown resolved artifact format')
    print(json.dumps({'stage':'actual_resolved_icon_input','component':'androidx.compose.material:material-icons-extended-android:1.7.6','archive_sha256':PINNED_AAR_SHA,'external_reference_count':len(refs),'scanned_class_bytes':scanned},sort_keys=True),flush=True)
    return next(iter(exact)),refs

def execute(root,distribution):
    if os.environ.get("GITHUB_ACTIONS")!="true" or distribution!="playstore":raise QualificationError("Expected isolated Store qualification")
    props=root/'local.properties'; original_build=root/'composeApp/build.gradle.kts'; subset=root/'composeApp/libs/qualification-material-icons-subset.aar'
    if props.exists() or props.is_symlink() or subset.exists() or any(name in os.environ for name in ('NUVIO_LOCAL_PROPERTIES_BASE64','LOCAL_PROPERTIES_BASE64')):raise QualificationError("Unexpected runtime or qualification inputs")
    if subprocess.check_output(['git','status','--porcelain','--untracked-files=no'],cwd=root):raise QualificationError("Expected clean tracked checkout")
    raw=original_build.read_text(); dep='implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")'; marker='implementation(libs.compose.uiToolingPreview)'
    if raw.count(dep)!=1 or raw.count(marker)<2:raise QualificationError("Unexpected original dependency wiring")
    subprocess.run(['python3','scripts/ci/prepare-host-runtime-properties.py'],cwd=root,check=True)
    try:
        key=debug_key(); requested=selected_from_source(root)
        upstream,external=resolve_icon_graph(root);requested.update(external)
        proof,chosen=subset_aar(upstream,subset,requested)
        print(json.dumps({"stage":"actual_icon_graph_cut","source_and_dependency_reference_count":len(requested),"external_icon_references":len(external),**proof},sort_keys=True),flush=True)
        # Android-only research. The pinned core dependency is exactly the one
        # already selected transitively. No shared cache is edited or written.
        changed=raw.replace(dep,'implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")').replace(marker,marker+'\n                implementation(files("libs/qualification-material-icons-subset.aar"))',1)
        original_build.write_text(changed)
        candidate,classes1,native1,facts1,payload1,dex1,mapping1=run_trial(root,'exact-material-icon-class-subset-first',BASE_VERSION,key,distribution)
        refs1=actual_references(root,classes1,mapping1)
        original_build.write_text(raw);subset.unlink(missing_ok=True)
        base,classes0,native0,facts0,payload0,dex0,mapping0=run_trial(root,'original-material-icons-extended-second',BASE_VERSION,key,distribution)
        refs=actual_references(root,classes0,mapping0)
        # Do not silently drop an original class reference that was actually in
        # the extended dependency. Verify exact full baseline class inventory.
        with zipfile.ZipFile(upstream) as a,zipfile.ZipFile(io.BytesIO(a.read('classes.jar'))) as jar:
            original_icon_classes={n for n in jar.namelist() if n.endswith('.class')}
        if not (refs&original_icon_classes).issubset(chosen):raise QualificationError('Original compiled/mapped icon reference excluded from candidate')
        found={n for n in refs1 if n in chosen}
        metrics={"distribution":distribution,"selected_icon_classes":len(chosen),"all_original_compiled_and_mapping_icon_references_preserved":refs==refs1,"candidate_selected_icon_refs":len(found),"native_libraries_exact":native0==native1,"manifest_and_signer_exact":facts0==facts1,"non_code_apk_payload_equal_except_verified_sentry_uuid":payload0==payload1,"unexpected_payload_difference_categories":payload_difference_categories(payload0,payload1),"consumer_class_bytes_exact":{p:h for p,h in classes0.items() if p.endswith('.class')}=={p:h for p,h in classes1.items() if p.endswith('.class')},"dex_exact":dex0==dex1,"apk_delta_bytes":candidate['apk_bytes']-base['apk_bytes'],"dex_delta_bytes":candidate['dex_bytes']-base['dex_bytes'],"kotlin_task_delta_ms":candidate['kotlin_task_ms']-base['kotlin_task_ms'],"r8_task_delta_ms":candidate['r8_task_ms']-base['r8_task_ms'],"wall_delta_ms":candidate['build_wall_ms']-base['build_wall_ms'],"order_confounded_timings":True,"candidate_first":True,"production_change":False}
        print(json.dumps(metrics,sort_keys=True),flush=True)
        if not all(metrics[k] for k in ('all_original_compiled_and_mapping_icon_references_preserved','native_libraries_exact','manifest_and_signer_exact','non_code_apk_payload_equal_except_verified_sentry_uuid','consumer_class_bytes_exact')):
            raise QualificationError("Actual icon subset APK or consumer invariant differed")
    finally:
        original_build.write_text(raw);subset.unlink(missing_ok=True);props.unlink(missing_ok=True)


class Tests(unittest.TestCase):
    def test_exact_subset_preserves_other_members(self):
        a='androidx/compose/material/icons/filled/AaKt.class';b='androidx/compose/material/icons/rounded/BbKt.class'
        self.assertEqual(class_references(b'Landroidx/compose/material/icons/filled/AaKt; androidx.compose.material.icons.rounded.BbKt'),{a,b})
        with tempfile.TemporaryDirectory() as t:
            source=pathlib.Path(t)/'original.aar';dest=pathlib.Path(t)/'subset.aar';buf=io.BytesIO()
            with zipfile.ZipFile(buf,'w') as z:
                z.writestr(a,b'class-a');z.writestr(b,b'class-b');z.writestr('META-INF/icons.kotlin_module',b'metadata')
            with zipfile.ZipFile(source,'w') as z:
                z.writestr('classes.jar',buf.getvalue());z.writestr('AndroidManifest.xml',b'manifest')
            metrics,selected=subset_aar(source,dest,{a},strict_count=False)
            self.assertEqual(selected,{a});self.assertEqual(metrics['selected_icon_class_bytes'],7)
            with zipfile.ZipFile(dest) as z:
                self.assertEqual(z.read('AndroidManifest.xml'),b'manifest')
                with zipfile.ZipFile(io.BytesIO(z.read('classes.jar'))) as j:
                    self.assertEqual(j.read(a),b'class-a');self.assertEqual(j.read('META-INF/icons.kotlin_module'),b'metadata');self.assertNotIn(b,j.namelist())
    def test_profile_requires_actual_execution(self):
        row='<td>:androidApp:minifyFullBenchmarkReleaseWithR8</td><td class="numeric">348.540s</td><td></td>'
        self.assertEqual(profile_task_ms(row),348540)
        with self.assertRaises(QualificationError):profile_task_ms(row.replace('<td></td>','<td>FROM-CACHE</td>'))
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
    def test_stream_mapping_keeps_bound_and_exact_icon_reference(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);mapping=root/'mapping.txt'
            mapping.write_text('androidx.compose.material.icons.filled.AaKt -> a:\n')
            self.assertEqual(actual_references(root,{},mapping),{'androidx/compose/material/icons/filled/AaKt.class'})
            mapping.write_bytes(b'a'*(1024**2+1))
            with self.assertRaises(QualificationError):actual_references(root,{},mapping)
    def test_import_shape(self):
        self.assertEqual(IMPORT.findall('import androidx.compose.material.icons.automirrored.rounded.OpenInNew as IconOpen\nimport androidx.compose.material.icons.filled.Add\n'),['androidx.compose.material.icons.automirrored.rounded.OpenInNew','androidx.compose.material.icons.filled.Add'])
    def test_rejects_bad_zip_inventory(self):
        with tempfile.TemporaryDirectory() as t:
            buf=io.BytesIO()
            with zipfile.ZipFile(buf,'w') as z:z.writestr('../outside',b'no')
            with zipfile.ZipFile(buf) as z:
                with self.assertRaises(QualificationError):inventory(z)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);mode=parser.add_mutually_exclusive_group(required=True);mode.add_argument('--self-test',action='store_true');mode.add_argument('--run',action='store_true');parser.add_argument('--distribution',choices=('playstore',),default='playstore');args=parser.parse_args()
    if args.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2],args.distribution)
        except (QualificationError,subprocess.SubprocessError,OSError,zipfile.BadZipFile) as exc:parser.exit(1,'Qualification failed: '+(str(exc) if isinstance(exc,QualificationError) else 'Build or verification command failed')+'\n')
