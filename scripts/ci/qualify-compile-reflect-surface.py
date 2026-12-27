#!/usr/bin/env python3
"""Isolated exact Kotlin compiler-library cut; preserve all runtime/R8 inputs."""
import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

BRANCH = "refs/heads/dot/ci-qualify-compile-reflect"
ORACLE_COMMIT = "200d1714261c2708c03229a88c8e386f341c9af6"
ORACLE_BLOB = "c7449c76cac9bedbedf0ce8462e936151beb74fb"
ORACLE_PATH = "scripts/ci/qualify-material-icon-subset.py"
INIT = "scripts/gradle/qualify-compile-reflect.init.gradle"
REFLECT_NAME = "kotlin-reflect-2.4.21.jar"
REFLECT_COORD = "org.jetbrains.kotlin:kotlin-reflect:2.4.21"
REFLECT_SHA = "7c9e8bda3cafa85b65692065acd22578b2843292b4e4baa8361bdc9175746e88"
REFLECT_BYTES = 3808541


class TrialError(RuntimeError):
    pass


def exact_compile_cut(original, candidate):
    hits = [row for row in original if row["name"] == REFLECT_NAME]
    return (len(hits) == 1 and hits[0] == {
        "name": REFLECT_NAME, "sha256": REFLECT_SHA, "bytes": REFLECT_BYTES, "kind": "file",
    } and candidate == [row for row in original if row["name"] != REFLECT_NAME])


def exact_runtime(original, candidate):
    hits = [row for row in original if row["coordinate"] == REFLECT_COORD]
    return (len(hits) == 1 and hits[0] == {
        "coordinate": REFLECT_COORD, "sha256": REFLECT_SHA, "bytes": REFLECT_BYTES,
    } and original == candidate)


def payload_identity(apk):
    """Compare every packaged entry except verified signing wrappers."""
    with zipfile.ZipFile(apk) as z:
        entries = z.infolist()
        names = {e.filename for e in entries}
        if len(entries) != len(names) or len(entries) > 100_000:
            raise TrialError("Duplicate or excessive APK entries")
        if not {"classes.dex", "AndroidManifest.xml", "resources.arsc",
                "assets/dexopt/baseline.prof"} <= names:
            raise TrialError("Missing essential APK payload/profile")
        payload = {}
        total = 0
        for e in entries:
            if e.is_dir() or re.fullmatch(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", e.filename, re.I):
                continue
            total += e.file_size
            if total > 2 * 1024**3 or e.file_size > 256 * 1024**2:
                raise TrialError("APK payload exceeds bounds")
            if e.filename == "assets/dexopt/baseline.prof" and not 0 < e.file_size < 1572864:
                raise TrialError("Invalid baseline profile size")
            with z.open(e) as fp:
                payload[e.filename] = [hashlib.file_digest(fp, "sha256").hexdigest(), e.compress_type, e.file_size]
        return payload


def digest(path):
    if not path.is_file() or path.is_symlink() or not 0 < path.stat().st_size < 512 * 1024**2:
        raise TrialError("Invalid exact comparison file")
    with path.open("rb") as fp:
        return hashlib.file_digest(fp, "sha256").hexdigest()


def read_oracle(root, temp):
    data = subprocess.check_output(["git", "show", f"{ORACLE_COMMIT}:{ORACLE_PATH}"], cwd=root)
    if len(data) > 128*1024 or hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest() != ORACLE_BLOB:
        raise TrialError("Pinned prior APK oracle identity changed")
    path = temp / "oracle.py"
    path.write_bytes(data)
    spec = importlib.util.spec_from_file_location("oracle", path)
    oracle = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(oracle)
    return oracle


def inventory(root, temp, mode):
    path = temp / f"{mode}.json"
    env = dict(os.environ, NUVIO_REFLECT_MODE=mode, NUVIO_REFLECT_INVENTORY=str(path))
    command = ["./gradlew", ":composeApp:nuvioReflectCompileInventory", ":androidApp:nuvioReflectRuntimeInventory",
               "--init-script", INIT, "-Pnuvio.android.distribution=playstore", "-Pnuvio.ios.distribution=appstore",
               "--no-build-cache", "--no-configuration-cache", "--console=plain", "--max-workers=2",
               "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"]
    with tempfile.TemporaryFile() as log:
        proc = subprocess.run(command, cwd=root, env=env, stdout=log, stderr=subprocess.STDOUT, timeout=600)
        if log.tell() > 64*1024**2:
            raise TrialError("Inventory diagnostics exceed bound")
        log.seek(0)
        data = log.read().decode(errors="replace")
    print(json.dumps({"stage":"actual_compiler_inventory", "mode":mode, "exit":proc.returncode,
                      "dependency_failure":"Could not resolve" in data,
                      "task_missing":"not found in project" in data,
                      "candidate_match_failure":"Expected exact pinned reflect" in data}), flush=True)
    if proc.returncode:
        raise TrialError("Compiler/runtime inventory failed")
    out = {}
    for kind in ("compile", "runtime"):
        p = Path(str(path) + "." + kind)
        if not p.is_file() or p.is_symlink() or p.stat().st_size > 4*1024**2:
            raise TrialError("Missing bounded actual compiler/runtime inventory")
        rows = json.loads(p.read_text())
        if not isinstance(rows, list) or not 0 < len(rows) < 2000:
            raise TrialError("Unexpected empty or oversized inventory")
        expected = {"name","sha256","bytes","kind"} if kind == "compile" else {"coordinate","sha256","bytes"}
        for row in rows:
            if not isinstance(row, dict) or set(row) != expected or not re.fullmatch(r"[0-9a-f]{64}", row["sha256"]) or not isinstance(row["bytes"], int) or row["bytes"] < 0:
                raise TrialError("Invalid actual inventory row")
        out[kind] = rows
    return out


def execute(root, candidate_first):
    props = root / "local.properties"
    if (os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("GITHUB_EVENT_NAME") != "push"
            or os.environ.get("GITHUB_REF") != BRANCH or props.exists() or props.is_symlink()
            or any(name in os.environ for name in ("NUVIO_LOCAL_PROPERTIES_BASE64","LOCAL_PROPERTIES_BASE64","NUVIO_REFLECT_MODE","NUVIO_REFLECT_INVENTORY"))):
        raise TrialError("Expected isolated synthetic research checkout")
    subprocess.run(["python3", "scripts/ci/prepare-host-runtime-properties.py"], cwd=root, check=True)
    try:
        with tempfile.TemporaryDirectory() as d:
            temp = Path(d)
            oracle = read_oracle(root, temp)
            baseline = inventory(root, temp, "baseline")
            pinned_present = sum(row["name"] == REFLECT_NAME for row in baseline["compile"])
            if pinned_present != 1:
                print(json.dumps({"stage":"compiler_reflect_absent_or_ambiguous","matches":pinned_present,"production_change":False}), flush=True)
                raise TrialError("Pinned reflect is not one actual compiler input; no expensive trial")
            candidate = inventory(root,temp,"candidate")
            exact_cut = exact_compile_cut(baseline["compile"],candidate["compile"])
            runtime = exact_runtime(baseline["runtime"],candidate["runtime"])
            print(json.dumps({"stage":"compiler_runtime_surface_proof","compiler_entries_before":len(baseline["compile"]),
                              "compiler_entries_after":len(candidate["compile"]),"exact_compiler_cut":exact_cut,
                              "exact_runtime_artifacts":runtime,"pinned_removed_bytes":REFLECT_BYTES}),flush=True)
            if not exact_cut or not runtime:
                raise TrialError("Expected only exact reflect compiler cut and unchanged runtime graph")
            command = oracle.timed_build_command
            # The init-script experiment only; both timed builds use identical flags.
            # No configuration-cache claims are made for the research instrumentation.
            def trial_command(distribution="playstore",transformed=False):
                args = command(distribution,transformed)
                args = ["--no-configuration-cache" if a == "--configuration-cache" else a for a in args]
                return [*args,"--init-script",INIT]
            oracle.timed_build_command = trial_command
            key = oracle.debug_key()
            results = {}
            order = ("candidate","baseline") if candidate_first else ("baseline","candidate")
            for mode in order:
                os.environ["NUVIO_REFLECT_MODE"] = mode
                try:
                    metrics, classes, native, facts, _, dex, mapping = oracle.run_trial(root, mode,oracle.BASE_VERSION,key,"playstore")
                finally:
                    os.environ.pop("NUVIO_REFLECT_MODE",None)
                apk, = (root/"androidApp/build/outputs/apk/playstore/benchmarkRelease").glob("*.apk")
                results[mode] = (metrics,classes,native,facts,dex,digest(mapping),payload_identity(apk))
            original, cut = results["baseline"],results["candidate"]
            exact = original[1:] == cut[1:]
            print(json.dumps({"stage":"exact_compile_reflect_apk_oracle","candidate_first":candidate_first,"exact":exact,
                              "consumer_classes_exact":original[1]==cut[1],"native_exact":original[2]==cut[2],
                              "manifest_signer_exact":original[3]==cut[3],"dex_exact":original[4]==cut[4],
                              "raw_mapping_exact":original[5]==cut[5],"complete_payload_exact":original[6]==cut[6],
                              "kotlin_delta_ms":cut[0]["kotlin_task_ms"]-original[0]["kotlin_task_ms"],
                              "r8_delta_ms":cut[0]["r8_task_ms"]-original[0]["r8_task_ms"],
                              "wall_delta_ms":cut[0]["build_wall_ms"]-original[0]["build_wall_ms"],
                              "production_change":False}),flush=True)
            if not exact:
                raise TrialError("Strict APK/class/profile equivalence failed")
    finally:
        props.unlink(missing_ok=True)


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--order", choices=("candidate-first","baseline-first"), required=True)
    args = p.parse_args()
    try:
        execute(Path(__file__).resolve().parents[2],args.order=="candidate-first")
    except (RuntimeError, ValueError, OSError, subprocess.SubprocessError) as e:
        p.exit(1, "Compile reflect qualification failed: " + (str(e) if isinstance(e, TrialError) else "command failed") + "\n")
