#!/usr/bin/env python3
"""Compare fresh JDK 27 compiler processes on real Store benchmark inputs.

Run only in the isolated qualification workflow. Never publish JVM command
lines, logs, build reports, executable caches, APKs or their contents.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import subprocess
import tempfile
import time
import uuid
import zipfile

FLAG = "-XX:CompileThresholdScaling=3.0"
KOTLIN = ":composeApp:compileAndroidMain"
R8 = ":androidApp:minifyPlaystoreBenchmarkReleaseWithR8"
APP_CLASSES = "androidApp/build/intermediates/built_in_kotlinc/playstoreBenchmarkRelease"
SOURCE = Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/PublicDetails.kt")
BEFORE = "652470e61e135f327929ff90c823442daa68f442f79d1659d0cb960cc89b3fd6"
AFTER = "4c2e6c70bd2edf9b2ca147ab49f59370f633bf6cff4e9ef1c7135c8d5923b632"
TICKS = os.sysconf("SC_CLK_TCK")


def check_replay(log):
    if "Using AOT-linked classes: true" not in log:
        raise ValueError("JDK 27 did not link the training archive")


def command(scaled, marker, cache=None):
    if scaled and cache:
        raise ValueError("Do not mix JIT threshold and AOT trials")
    replay = (f" -XX:AOTMode=on -XX:AOTCache={cache}"
              f" -Xlog:aot=info:file={cache}.log") if cache else ""
    extra = " " + marker + (" " + FLAG if scaled else "")
    return [
        "./gradlew", ":composeApp:clean", ":androidApp:clean",
        ":androidApp:assemblePlaystoreBenchmarkRelease",
        "-Pnuvio.android.distribution=playstore", "-Pnuvio.ios.distribution=appstore",
        "--no-build-cache", "--no-daemon", "--configuration-cache",
        "--init-script", "scripts/gradle/qualify-cold-jvm.init.gradle",
        "--console=plain", "--max-workers=2", "-Dorg.gradle.vfs.watch=false",
        "-Pkotlin.daemon.useFallbackStrategy=false",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC" + extra,
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC" + extra + replay,
    ]


def stat_fields(row):
    head, rest = row.rsplit(")", 1)
    fields = rest.split()
    # Linux proc_pid_stat(5) fields 2, 14+15, 22. comm may contain spaces and ')'.
    return head.split("(", 1)[1], int(fields[11]) + int(fields[12]), int(fields[19])


def check_jvm(args, role, scaled, cache):
    flags = [a for a in args if a.startswith(b"-XX:CompileThresholdScaling=")]
    if flags != ([FLAG.encode()] if scaled else []):
        raise ValueError("Unexpected compiler JVM threshold")
    aot = sorted(a for a in args if a.startswith((b"-XX:AOTMode=", b"-XX:AOTCache=")))
    expected = [f"-XX:AOTCache={cache}".encode(), b"-XX:AOTMode=on"] if cache and role == KOTLIN else []
    if aot != expected:
        raise ValueError("Unexpected compiler JVM archive")


def sample(processes, scaled, marker, cache):
    for proc in Path("/proc").glob("[0-9]*"):
        try:
            if (proc / "comm").read_text().strip() != "java":
                continue
            args = (proc / "cmdline").read_bytes().split(b"\0")
            if marker.encode() not in args:
                continue
            if b"org.gradle.launcher.daemon.bootstrap.GradleDaemon" in args:
                role = R8
            elif (b"org.jetbrains.kotlin.daemon.KotlinCompileDaemon" in args
                  and any(b"kotlin-compiler-embeddable-2.5.0.jar" in a for a in args)):
                role = KOTLIN
            else:
                continue
            _, cpu, birth = stat_fields((proc / "stat").read_text())
        except OSError:
            continue
        key = (role, proc.name, birth)
        if key not in processes:
            check_jvm(args, role, scaled, cache)
            processes[key] = ({}, [])
        threads, points = processes[key]
        for task in (proc / "task").glob("*/stat"):
            try:
                name, ticks, started = stat_fields(task.read_text())
            except OSError:
                continue
            # Keep the last observation of exited threads. Linux truncates names.
            if name.startswith(("C1 Comp", "C2 Comp")):
                threads[task.parent.name, started] = ticks
        points.append((time.time_ns() // 1_000_000, cpu, sum(threads.values())))


def interval(log, task):
    pattern = rf"^COLD_JVM {re.escape(task)} (\d+) (\d+) (\w+)$"
    ((start, end, status),) = re.findall(pattern, log, re.MULTILINE)
    if status != "EXECUTED" or int(start) >= int(end):
        raise ValueError("Expected one fresh executed task")
    return int(start), int(end)


def delta(points, start, end):
    selected = [p for p in points if start <= p[0] <= end]
    if len(selected) < 2:
        raise ValueError("Missing CPU samples")
    first, last = selected[0], selected[-1]
    cpu, jit = last[1] - first[1], last[2] - first[2]
    if first[0] - start > 10000 or end - last[0] > 10000 or not 0 < jit <= cpu:
        raise ValueError("Invalid phase CPU coverage")
    return cpu, jit


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").digest()


def classes(root):
    outputs = (APP_CLASSES, "composeApp/build/classes/kotlin", "androidApp/build/classes/kotlin",
               "androidApp/build/tmp/kotlin-classes/playstoreBenchmarkRelease",
               "androidApp/build/intermediates/javac/playstoreBenchmarkRelease")
    return {p.relative_to(root): digest(p) for base in outputs
            for p in (root / base).rglob("*") if p.is_file()}


def payload(path):
    entries = {}
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            if entry.filename in entries:
                raise ValueError("Duplicate APK entry")
            with archive.open(entry) as stream:
                entries[entry.filename] = (entry.compress_type, hashlib.file_digest(stream, "sha256").digest())
    return entries


def oracle():
    outputs = Path("androidApp/build/outputs")
    mapping = outputs / "mapping/playstoreBenchmarkRelease/mapping.txt"
    with mapping.open("rb") as stream:
        if not {b"# compiler: R8", b"# compiler_version: 9.5.29"}.issubset(stream.read(1024).splitlines()):
            raise ValueError("Expected the pinned R8 optimizer")
    (apk,) = (outputs / "apk/playstore/benchmarkRelease").glob("*.apk")
    subprocess.run(["python3", "scripts/ci/verify-sentry-environment.py",
                    "--benchmark-app", "benchmark", "--apk", apk], check=True)
    subprocess.run(["sh", "tools/media3/verify-apk-16k.sh", apk], check=True)
    signer = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0/apksigner"
    verify = [signer, "verify", "--print-certs", apk]
    result = subprocess.run(verify, capture_output=True)
    if result.returncode:
        # Match the bundle's unsigned-only recovery. Never replace a bad signature.
        subprocess.run(["sh", "scripts/is-unsigned-apk-verification-output.sh"],
                       input=result.stdout + result.stderr, check=True)
        debug = Path(os.environ.get("ANDROID_USER_HOME", Path.home() / ".android")) / "debug.keystore"
        subprocess.run([signer, "sign", "--ks", debug, "--ks-key-alias", "AndroidDebugKey",
                        "--ks-pass", "pass:android", "--key-pass", "pass:android", apk], check=True)
        subprocess.run(["sh", "tools/media3/verify-apk-16k.sh", apk], check=True)
    certs = subprocess.check_output(verify, text=True)
    (cert,) = re.findall(r"certificate SHA-256 digest: ([0-9a-fA-F:]+)", certs)
    files = classes(Path.cwd())
    entries = payload(apk)
    if (sum(p.parts[0] == "composeApp" for p in files) < 10000
            or not any(p.is_relative_to(APP_CLASSES) and p.suffix == ".class" for p in files)
            or "classes.dex" not in entries or "assets/dexopt/baseline.prof" not in entries
            or {p.split("/")[1] for p in entries if p.startswith("lib/")} != {"arm64-v8a"}):
        raise ValueError("Incomplete compiler or benchmark outputs")
    print(json.dumps({"class_files": len(files), "apk_entries": len(entries),
                      "apk_bytes": apk.stat().st_size}), flush=True)
    return {"classes": files, "mapping": digest(mapping), "signer": cert, "payload": entries}


def build(scaled, cache=None):
    reports = Path("build/reports/kotlin-build")
    old = set(reports.glob("*.txt"))
    # HotSpot preserves this per-run marker in both command lines. Gradle can
    # consume arbitrary -D properties before launching the daemon.
    marker = f"-XX:ErrorFile={os.environ['RUNNER_TEMP']}/hs_err_%p_{uuid.uuid4().hex}.log"
    processes = {}
    print("Starting", "AOT" if cache else "scaled" if scaled else "default", flush=True)
    start = time.monotonic()
    with tempfile.TemporaryFile() as output:
        with subprocess.Popen(command(scaled, marker, cache), stdout=output, stderr=subprocess.STDOUT) as proc:
            while proc.poll() is None:
                sample(processes, scaled, marker, cache)
                time.sleep(0.5)
        wall = round(time.monotonic() - start, 2)
        output.seek(0)
        log = output.read(64 * 1024**2).decode(errors="replace")
        if proc.returncode:
            print(json.dumps({"exit": proc.returncode, "oom": "OutOfMemoryError" in log,
                              "resolution": "Could not resolve" in log,
                              "daemon": "Kotlin daemon" in log}))
            raise RuntimeError("Gradle build failed")
    if cache:
        check_replay(Path(f"{cache}.log").read_text())
    metrics = {"scaled": scaled, "aot": bool(cache), "build_s": wall}
    for task in (KOTLIN, R8):
        begin, end = interval(log, task)
        (points,) = [rows for (role, _, _), (_, rows) in processes.items() if role == task]
        # A new Kotlin daemon is launched *inside* the task after worker setup.
        # Its counters start from zero. The Gradle process hosting R8 is older.
        if task == KOTLIN and points[0][0] >= begin:
            points = [(begin, 0, 0), *points]
        cpu, jit = delta(points, begin, end)
        metrics[task] = {"elapsed_ms": end - begin, "cpu_s": cpu / TICKS, "jit_cpu_s": jit / TICKS}
    parse = runpy.run_path("scripts/ci/summarize-kotlin-compile-metrics.py")["parse_report"]
    (main,) = [row for report in set(reports.glob("*.txt")) - old
               for row in parse(report.read_text()) if row["task"] == KOTLIN]
    if main["status"] != "FINISHED" or "Compiler code analysis" not in main["phase_ms"]:
        raise ValueError("Missing compiler phase evidence")
    metrics["kotlin_ms"] = main["phase_ms"]
    print(json.dumps(metrics, sort_keys=True), flush=True)
    return oracle()


def training_classpath(marker):
    # The 2.4.21 buildSrc daemon is a different compiler. Never use its profile.
    for proc in Path("/proc").glob("[0-9]*"):
        try:
            if (proc / "comm").read_text().strip() != "java":
                continue
            args = (proc / "cmdline").read_bytes().split(b"\0")
        except OSError:
            continue
        if marker.encode() in args and b"org.jetbrains.kotlin.daemon.KotlinCompileDaemon" in args:
            cp = os.fsdecode(args[args.index(b"-cp") + 1])
            if "kotlin-compiler-embeddable-2.5.0.jar" not in cp:
                raise ValueError("Unexpected Kotlin daemon in training run")
            return proc, cp
    return None


def training_command(cmd, config):
    return [*cmd[:-1], cmd[-1] + f" -XX:AOTMode=record -XX:AOTConfiguration={config}"]


def train(cmd, output, cache):
    # Record the pre-edit compiler only. An isolated temporary directory on this
    # runner owns the executable archive for its entire life. No cache transport.
    config = cache.with_suffix(".config")
    marker = f"-XX:AOTConfiguration={config}"
    cmd = training_command(cmd, config)
    daemon = None
    with subprocess.Popen(cmd, stdout=output, stderr=subprocess.STDOUT) as build_process:
        while build_process.poll() is None:
            daemon = daemon or training_classpath(marker)
            time.sleep(0.5)
    if build_process.returncode or daemon is None:
        raise ValueError("Expected successful Kotlin 2.5.0 training")
    proc, cp = daemon
    started = time.monotonic()
    while proc.exists():
        try:
            if not (proc / "cmdline").read_bytes():
                break
        except FileNotFoundError:
            break
        if time.monotonic() - started > 120:
            raise TimeoutError("Training JVM did not exit")
        time.sleep(0.5)
    if not config.stat().st_size:
        raise ValueError("Missing Kotlin training data")
    subprocess.run(["java", "-Xmx6g", "-Xms1g", "-XX:+UseParallelGC", "-ea",
                    "--add-exports", "java.base/sun.nio.ch=ALL-UNNAMED", "-XX:AOTMode=create",
                    marker, f"-XX:AOTCache={cache}", "-cp", cp], check=True,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print(json.dumps({"archive_bytes": cache.stat().st_size,
                      "flush_and_create_s": round(time.monotonic() - started, 2)}), flush=True)


def prepare_edit(cache):
    # Replay the real merged #556 change. Compile the exact preimage once, then
    # force clean builds of the postimage in fresh VMs, with no task-cache hits.
    preparation = time.monotonic()
    previous = Path(os.environ["RUNNER_TEMP"]) / "PublicDetails.before"
    if SOURCE.is_symlink() or digest(SOURCE).hex() != AFTER or digest(previous).hex() != BEFORE:
        raise ValueError("Unexpected #556 source pair")
    current = SOURCE.read_bytes()
    try:
        SOURCE.write_bytes(previous.read_bytes())
        cmd = command(False, "-Dnuvio.cold.trial=before")
        cmd[2:4] = [KOTLIN]
        with tempfile.TemporaryFile() as output:
            if cache:
                # Prepare buildSrc once without supplying application AOT options.
                subprocess.run([cmd[0], "help", *cmd[3:]], stdout=output,
                               stderr=subprocess.STDOUT, check=True)
                train(cmd, output, cache)
            else:
                subprocess.run(cmd, stdout=output, stderr=subprocess.STDOUT, check=True)
            output.seek(0)
            start, end = interval(output.read().decode(errors="replace"), KOTLIN)
        print(json.dumps({"pre_edit_kotlin_ms": end - start,
                          "preparation_s": round(time.monotonic() - preparation, 2)}), flush=True)
        return classes(Path.cwd())
    finally:
        SOURCE.write_bytes(current)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("first", choices=["default", "candidate"])
    parser.add_argument("--experiment", required=True, choices=["threshold", "aot"])
    args = parser.parse_args()
    if os.getenv("GITHUB_ACTIONS") != "true" or Path("local.properties").exists():
        raise SystemExit("Require a fresh synthetic CI checkout")
    subprocess.run(["python3", "scripts/ci/prepare-host-runtime-properties.py"], check=True)
    with tempfile.TemporaryDirectory(dir=os.environ["RUNNER_TEMP"]) as folder:
        cache = Path(folder) / "kotlin.aot" if args.experiment == "aot" else None
        before = prepare_edit(cache)
        first = args.first == "candidate"
        a, b = [build(candidate and cache is None, cache if candidate else None)
                for candidate in (first, not first)]
    changed = {p for p in before.keys() | a["classes"].keys()
               if p.parts[0] == "composeApp" and p.suffix == ".class"
               and before.get(p) != a["classes"].get(p)}
    if not changed or not before or digest(SOURCE).hex() != AFTER:
        raise ValueError("Missing real source-change evidence")
    print(json.dumps({"changed_classes": len(changed)}))
    for part in a:
        if a[part] != b[part]:
            raise ValueError("Clean oracle mismatch in " + part)
    print("PASS exact clean classes, mapping, signer and APK entries")


if __name__ == "__main__":
    main()
