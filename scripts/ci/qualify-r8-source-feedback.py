#!/usr/bin/env python3
"""R8-inspired source outlining: exact settings catalog and cold Android A/B."""
import argparse
import collections
import decimal
import hashlib
import json
import os
import pathlib
import re
import struct
import subprocess
import tempfile
import time
import unittest
import xml.etree.ElementTree as ET
import zipfile

BASE_VERSION = "9.5.29"
R8_TASK = ":androidApp:minifyPlaystoreBenchmarkReleaseWithR8"
SOURCE = pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/SettingsSearch.kt")
TEST = pathlib.Path("composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/SettingsPagesTest.kt")
TEST_NAME = "com.nuvio.app.features.settings.SettingsPagesTest.searchOpensTheMovedControlsAndFiltersUnsupportedBufferOptions"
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



def code_metrics(data):
    """Classfile Code lengths only; never export constants or symbol data."""
    cursor=0
    def take(n):
        nonlocal cursor
        if n<0 or cursor+n>len(data): raise QualificationError("Truncated class file")
        out=data[cursor:cursor+n]; cursor+=n; return out
    def u1(): return take(1)[0]
    def u2(): return struct.unpack(">H",take(2))[0]
    def u4(): return struct.unpack(">I",take(4))[0]
    if take(4)!=b"\xca\xfe\xba\xbe": raise QualificationError("Invalid class file")
    take(4)
    cp_count=u2(); cp={}; idx=1
    while idx<cp_count:
        tag=u1()
        if tag==1: cp[idx]=take(u2())
        elif tag in (3,4): take(4)
        elif tag in (5,6): take(8); idx+=1
        elif tag in (7,8,16,19,20): take(2)
        elif tag in (9,10,11,12,17,18): take(4)
        elif tag==15: take(3)
        else: raise QualificationError("Unsupported classfile constant tag")
        idx+=1
    take(6); take(2*u2())
    def attrs(collect):
        sizes=[]
        for _ in range(u2()):
            name=cp.get(u2()); length=u4(); body=take(length)
            if collect and name==b"Code":
                if length<8: raise QualificationError("Malformed Code attribute")
                n=struct.unpack_from(">I",body,4)[0]
                if n>length-8: raise QualificationError("Invalid code size")
                sizes.append(n)
        return sizes
    for _ in range(u2()): take(6); attrs(False)
    methods=u2(); code=[]
    for _ in range(methods): take(6); code.extend(attrs(True))
    attrs(False)
    if cursor!=len(data): raise QualificationError("Unexpected trailing classfile data")
    return {"methods":methods,"code_bytes":sum(code),"max_method_code_bytes":max(code,default=0)}


def source_metrics(root):
    base=root/"composeApp/build/classes/kotlin/android/main/com/nuvio/app/features/settings"
    paths=[p for p in base.glob("*.class") if p.name.startswith(("SettingsSearchKt","PlaybackSearchRow"))]
    if not paths or len(paths)>1000 or not (base/"SettingsSearchKt.class").is_file():
        raise QualificationError("Settings search compiler output missing")
    result={"classes":len(paths),"class_bytes":0,"methods":0,"code_bytes":0,"max_method_code_bytes":0}
    for path in paths:
        if path.is_symlink() or path.stat().st_size>8*1024*1024:
            raise QualificationError("Unsafe class metric input")
        data=path.read_bytes(); result["class_bytes"]+=len(data); m=code_metrics(data)
        result["methods"]+=m["methods"]; result["code_bytes"]+=m["code_bytes"]
        result["max_method_code_bytes"]=max(result["max_method_code_bytes"],m["max_method_code_bytes"])
    return result


def snapshot_xml(root):
    directory=root/"composeApp/build/test-results/testAndroidHostTest"
    matches=[]
    for path in directory.glob("TEST-*.xml"):
        tree=ET.parse(path)
        for case in tree.iter("testcase"):
            if (case.get("classname")+"."+case.get("name"))==TEST_NAME:
                if case.find("failure") is not None or case.find("error") is not None or case.find("skipped") is not None:
                    raise QualificationError("Focused settings catalog test failed/skipped")
                matches.append(tree)
    if len(matches)!=1: raise QualificationError("Expected one real settings catalog test")
    text="\n".join(x.text or "" for x in matches[0].iter("system-out"))
    values=re.findall(r"(?m)^NUVIO_SETTINGS_SNAPSHOT=(initial|libmpv):([0-9a-f]{64})$",text)
    if len(values)!=2 or {k for k,_ in values}!={"initial","libmpv"}:
        raise QualificationError("Expected both fresh exact catalog fingerprints")
    result={k:{"whole":value,"rows":[]} for k,value in values}
    rows=re.findall(r"(?m)^NUVIO_SETTINGS_ROW=(initial|libmpv):(\d+):"
                    +r":".join([r"([0-9a-f]{64})"]*5)+r"$",text)
    for state,index,*fields in rows:
        if int(index)!=len(result[state]["rows"]):raise QualificationError("Catalog proof row order incomplete")
        result[state]["rows"].append(tuple(fields))
    for state,proof in result.items():
        keys=[row[0] for row in proof["rows"]]
        if len(keys)<30 or len(keys)>2000 or len(set(keys))!=len(keys):
            raise QualificationError("Missing or duplicate catalog row proof")
    return result


def catalog_difference(old,new):
    result={}
    for state in ("initial","libmpv"):
        a,b=old[state],new[state]
        ar={r[0]:r[1:] for r in a["rows"]};br={r[0]:r[1:] for r in b["rows"]}
        shared=set(ar)&set(br)
        fields=("labels","icon","target","terms")
        changed={k for k in shared if ar[k]!=br[k]}
        result[state]={"exact":a==b,"old_rows":len(ar),"new_rows":len(br),
                       "added_rows":len(set(br)-set(ar)),"removed_rows":len(set(ar)-set(br)),
                       "order_equal":[r[0] for r in a["rows"]]==[r[0] for r in b["rows"]],
                       "fingerprint_equal":a["whole"]==b["whole"],
                       **{name+"_changed":sum(ar[k][i]!=br[k][i] for k in shared)
                          for i,name in enumerate(fields)},
                       "changed_key_digests":sorted(changed)[:8]}
    return result


def noncode_payload(apk):
    with zipfile.ZipFile(apk) as z:
        result={}
        for e in z.infolist():
            if e.is_dir() or re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex",e.filename) or e.filename in (
                "assets/dexopt/baseline.prof","assets/dexopt/baseline.profm") or re.fullmatch(
                r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))",e.filename): continue
            if e.filename in result: raise QualificationError("Duplicate APK entry")
            with z.open(e) as stream: result[e.filename]=hashlib.file_digest(stream,"sha256").hexdigest()
        return result


def build_stage(root,label,stage,tasks):
    profile_root=root/"build/reports/profile"; old=set(profile_root.glob("profile-*.html"))
    command=["./gradlew",*tasks,
             "-Pnuvio.android.distribution=playstore","-Pnuvio.ios.distribution=appstore",
             "--no-build-cache","--configuration-cache","--console=plain","--profile","--max-workers=2","--stacktrace",
             "--init-script","scripts/gradle/host-test-outcome.init.gradle",
             "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
             "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"]
    started=time.monotonic()
    with tempfile.TemporaryFile(mode="w+b") as output:
        run=subprocess.run(command,cwd=root,stdout=output,stderr=subprocess.STDOUT,check=False,timeout=1500)
        elapsed=round((time.monotonic()-started)*1000)
        if output.tell()>64*1024*1024: raise QualificationError("Build log outside bounds")
        output.seek(0);log=output.read().decode("utf-8",errors="replace")
        print(json.dumps({"label":label,"stage":stage,"gradle_exit":run.returncode,"wall_ms":elapsed,
                          "host_outcome_success":"NUVIO_HOST_TASK_OUTCOME=SUCCESS" in log,
                          "compiler_ir_failure":"EXPECT_ACTUAL_IR_MISMATCH" in log,
                          "oom":"OutOfMemoryError" in log},sort_keys=True),flush=True)
        if run.returncode or (stage=="host" and log.count("NUVIO_HOST_TASK_OUTCOME=SUCCESS")!=1):
            raise QualificationError("Real Android settings qualification failed")
    profiles=set(profile_root.glob("profile-*.html"))-old
    if len(profiles)!=1 or next(iter(profiles)).stat().st_size>16*1024*1024:
        raise QualificationError("Missing unique bounded Gradle profile")
    return elapsed,profiles.pop().read_text(encoding="utf-8")


def run_trial(root,label,key,host_only=False):
    # Explicit sequential phases avoid competing test JVMs and R8 for memory.
    host_ms,host_profile=build_stage(root,label,"host",[
        ":composeApp:clean",":androidApp:clean",":composeApp:testAndroidHostTest","--tests",TEST_NAME])
    snapshot=snapshot_xml(root)
    metrics={"kotlin_task_ms":profile_task_ms(host_profile,":composeApp:compileAndroidMain"),
             "host_ms":host_ms,**source_metrics(root)}
    if host_only:
        print(json.dumps({"label":label,**metrics},sort_keys=True),flush=True)
        return metrics,snapshot
    r8_ms,apk_profile=build_stage(root,label,"apk",[":androidApp:assemblePlaystoreBenchmarkRelease"])
    rows=re.findall(r':composeApp:compileAndroidMain</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>',apk_profile)
    if len(rows)!=1 or rows[0][1].strip()!="UP-TO-DATE":
        raise QualificationError("APK phase did not reuse the owning host compiler output")
    metrics.update({"r8_task_ms":profile_task_ms(apk_profile),"apk_ms":r8_ms,"wall_ms":host_ms+r8_ms})
    mapping=root/"androidApp/build/outputs/mapping/playstoreBenchmarkRelease/mapping.txt"
    if mapping_version(mapping)!=BASE_VERSION: raise QualificationError("Unexpected R8 compiler")
    apks=list((root/"androidApp/build/outputs/apk/playstore/benchmarkRelease").glob("*.apk"))
    if len(apks)!=1: raise QualificationError("Expected one Store benchmark APK")
    apk=apks[0]
    apk_metrics=inspect_apk(apk); natives=apk_metrics.pop("native"); facts=verify_apk(apk,root,key)
    metrics.update(apk_metrics); print(json.dumps({"label":label,**metrics},sort_keys=True),flush=True)
    return metrics,snapshot,noncode_payload(apk),natives,facts


def source_contract(old,new):
    a=old.count("stringResource("); b=new.count("stringResource(")
    refs=lambda text:collections.Counter(re.findall(r"Res.string.[A-Za-z0-9_]+",text))
    if refs(old)!=refs(new) or a-b<300:
        raise QualificationError("Resource identities changed or outlining too small")
    return {"resource_call_sites_before":a,"resource_call_sites_after":b,
            "exact_resource_reference_multiset":True}


PATCH_IDENTITIES={
    "r8-source-feedback-settings.patch": (SOURCE,
        "a27dd001ed6946d66730c76e4b4e28097e8ce7815d64b7c2167562db1a85cb23",
        "9422505bc88ff41ecaf55e7358d9d15e6041eb4beaa4cb364b2f08042666ea29"),
    "r8-source-feedback-settings-test.patch": (TEST,
        "9cc99150882227118c399808255a907323ff7110c1f9936ad7be8ed1537f74be",
        "46a2a7f956b39825b97520095455d2a69180b434951636709f6d13126f4820de")
}

def apply_patch(root,name,reverse=False):
    path,old,new=PATCH_IDENTITIES[name]
    if reverse:old,new=new,old
    source=root/path
    if source.is_symlink() or hashlib.sha256(source.read_bytes()).hexdigest()!=old:
        raise QualificationError("Unexpected exact source input identity")
    command=["git","apply"]
    if reverse:command.append("-R")
    subprocess.run(command+["--check",str(root/"scripts/ci"/name)],cwd=root,check=True)
    subprocess.run(command+[str(root/"scripts/ci"/name)],cwd=root,check=True)
    if hashlib.sha256(source.read_bytes()).hexdigest()!=new:
        raise QualificationError("Unexpected exact patched source identity")


def execute(root,host_only):
    if os.environ.get("GITHUB_ACTIONS")!="true" or (root/"local.properties").exists() or (root/"local.properties").is_symlink():
        raise QualificationError("Requires fresh isolated synthetic Actions checkout")
    if subprocess.check_output(["git","status","--porcelain","--untracked-files=no"],cwd=root):
        raise QualificationError("Tracked checkout not clean")
    old=(root/SOURCE).read_text()
    subprocess.run(["python3","scripts/ci/prepare-host-runtime-properties.py"],cwd=root,check=True)
    key=None if host_only else debug_key()
    test_patch="r8-source-feedback-settings-test.patch"; source_patch="r8-source-feedback-settings.patch"
    apply_patch(root,test_patch)
    candidate=False
    try:
        # Validate the exact source transformation before expensive Android work.
        apply_patch(root,source_patch); candidate=True
        print(json.dumps(source_contract(old,(root/SOURCE).read_text()),sort_keys=True),flush=True)
        apply_patch(root,source_patch,True);candidate=False
        # Reverse order relative to the first full A/B. The expensive APK
        # phases are parked until the catalog identity uncertainty is resolved.
        apply_patch(root,source_patch);candidate=True
        changed=run_trial(root,"outlined",key,host_only)
        apply_patch(root,source_patch,True);candidate=False
        baseline=run_trial(root,"original",key,host_only)
        differences=catalog_difference(baseline[1],changed[1])
        print(json.dumps({"catalog_differences":differences},sort_keys=True),flush=True)
        if not all(item["exact"] for item in differences.values()):
            raise QualificationError("Catalog snapshot or ordered row components differ")
        if host_only:
            print(json.dumps({"exact_catalog_snapshots":True,"apk_replay_parked":True,
                              "delta":{k:changed[0][k]-baseline[0][k] for k in baseline[0]}},sort_keys=True),flush=True)
            return
        flags={"noncode_payload_equal":baseline[2]==changed[2],"native_equal":baseline[3]==changed[3],
               "manifest_and_signer_equal":baseline[4]==changed[4]}
        if not flags["noncode_payload_equal"]:
            changed_entries=set(baseline[2])^set(changed[2]) | {k for k in set(baseline[2])&set(changed[2]) if baseline[2][k]!=changed[2][k]}
            categories=collections.Counter(("meta_inf" if k.startswith("META-INF/") else
                    "resource" if k=="resources.arsc" or k.startswith("res/") else
                    "manifest" if k=="AndroidManifest.xml" else "assets" if k.startswith("assets/")
                    else "other") for k in changed_entries)
            flags["noncode_changed_categories"]=dict(categories)
        print(json.dumps(flags,sort_keys=True),flush=True)
        if not all(flags[k] for k in ("noncode_payload_equal","native_equal","manifest_and_signer_equal")):
            raise QualificationError("Changed noncode APK content, native bytes or signing facts")
        print(json.dumps({"exact_catalog_snapshots":True,"unchanged_noncode_payload":True,
                          "unchanged_native_and_signer":True,
                          "delta":{k:changed[0][k]-baseline[0][k] for k in baseline[0]}},sort_keys=True),flush=True)

    finally:
        if candidate:apply_patch(root,source_patch,True)
        apply_patch(root,test_patch,True)
        (root/"local.properties").unlink(missing_ok=True)


class Tests(unittest.TestCase):
    def test_catalog_difference_reports_only_changed_groups(self):
        old={"initial":{"whole":"a","rows":[("key1","labels","icon","target","terms")]},
             "libmpv":{"whole":"b","rows":[("key2","labels","icon","target","terms")]}}
        new={"initial":{"whole":"different","rows":[("key1","changed","icon","target","terms")]},
             "libmpv":old["libmpv"]}
        result=catalog_difference(old,new)
        self.assertEqual(result["initial"]["labels_changed"],1)
        self.assertEqual(result["initial"]["target_changed"],0)
        self.assertFalse(result["initial"]["exact"])
        self.assertTrue(result["libmpv"]["exact"])

    def test_source_reference_contract(self):
        old="stringResource(Res.string.a)\n"*400
        new="Res.string.a\n"*400
        self.assertTrue(source_contract(old,new)["exact_resource_reference_multiset"])
        with self.assertRaises(QualificationError):source_contract(old,new.replace("Res.string.a","Res.string.b",1))
        with self.assertRaises(QualificationError):source_contract(old,old)

    def test_classfile_parser_rejects_bad_input(self):
        for bad in (b"",b"\xca\xfe\xba\xbe"):
            with self.assertRaises(QualificationError):code_metrics(bad)

    def test_resource_patch_exact_local_change(self):
        root=pathlib.Path(__file__).resolve().parents[2]
        original=(root/SOURCE).read_text()
        # A local worktree fixture applies only the exact pinned file diff.
        with tempfile.TemporaryDirectory() as tmp:
            work=pathlib.Path(tmp);path=work/SOURCE;path.parent.mkdir(parents=True);path.write_text(original)
            subprocess.run(["git","apply",str(root/"scripts/ci/r8-source-feedback-settings.patch")],cwd=work,check=True)
            result=source_contract(original,path.read_text())
            self.assertGreaterEqual(result["resource_call_sites_before"]-result["resource_call_sites_after"],300)

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    modes=parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test",action="store_true")
    modes.add_argument("--run",action="store_true")
    parser.add_argument("--host-only",action="store_true")
    args=parser.parse_args()
    if args.self_test: unittest.main(argv=[__file__])
    else:
        try: execute(pathlib.Path(__file__).resolve().parents[2],args.host_only)
        except (QualificationError,OSError,subprocess.SubprocessError,ValueError) as e:
            parser.exit(1,"Qualification failed: "+(str(e) if isinstance(e,QualificationError) else "command failed")+"\n")
