#!/usr/bin/env python3
"""Synthetic qualification of supported Android Kotlin cache priming after relocation."""
import argparse
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import time
import unittest

TASK = ":composeApp:compileAndroidMain"
PROBE = pathlib.Path("composeApp/src/androidMain/kotlin/com/nuvio/app/qualification/StableCacheProbe.kt")
PROBE_CLASS = "com/nuvio/app/qualification/StableCacheProbeKt.class"
AAR = pathlib.Path("tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar")
AAR_SHA = "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab"


class QualificationError(RuntimeError):
    pass


def digest_tree(directory, minimum_classes=1000):
    if not directory.is_dir() or directory.is_symlink():
        raise QualificationError("Missing or unsafe compiler output")
    hashes = {}
    total = classes = 0
    for path in sorted(directory.rglob("*")):
        if path.is_symlink():
            raise QualificationError("Unexpected compiler output symlink")
        if not path.is_file():
            continue
        total += path.stat().st_size
        if total > 2 * 1024 * 1024 * 1024 or len(hashes) >= 100_000:
            raise QualificationError("Compiler output exceeds qualification bounds")
        classes += int(path.suffix == ".class")
        with path.open("rb") as stream:
            hashes[path.relative_to(directory).as_posix()] = hashlib.file_digest(stream, "sha256").hexdigest()
    if classes < minimum_classes or PROBE_CLASS not in hashes:
        raise QualificationError("Expected actual Android class output and probe missing")
    return hashes


def parse_report(report):
    sections = re.split(r"(?m)(?=^Task '[^']+' (?:finished in|was skipped:))", report)
    matches = [section for section in sections if section.startswith(f"Task '{TASK}' ")]
    if not matches:
        matches = [section.replace("Task ':compileAndroidMain' ", f"Task '{TASK}' ", 1) for section in sections
                   if section.startswith("Task ':compileAndroidMain' ")]
    if len(matches) != 1:
        raise QualificationError("Expected exactly one Android compiler report")
    section = matches[0]
    heading = re.match(r"^Task '" + re.escape(TASK) + r"' finished in ([0-9,]+)\.([0-9]{3}) s(?:\n|$)", section)
    if not heading:
        raise QualificationError("Actual compiler task was not executed")
    iterations = sources = 0
    in_iteration = False
    for line in section.splitlines():
        if line.strip() == "Compile iteration:":
            iterations += 1
            in_iteration = True
        elif in_iteration:
            if line.startswith("    ") and re.search(r"\.(?:kt|java)(?:\s|$)", line):
                sources += 1
            else:
                in_iteration = False
    return {"task_ms": int(heading[1].replace(",", "")) * 1000 + int(heading[2]),
            "iterations": iterations, "sources": sources,
            "fallback": "REBUILD_REASON:" in section or "Non-incremental compilation will be performed" in section}


def read_root_report(directory):
    files = [p for p in directory.rglob("*.txt") if p.is_file() and not p.is_symlink()]
    if len(files) > 16 or sum(p.stat().st_size for p in files) > 16 * 1024 * 1024:
        raise QualificationError("Compiler reports exceed qualification bounds")
    roots = [p for p in files if re.fullmatch(r"Nuvio-build-[0-9-]+\.txt", p.name)]
    if len(roots) != 1:
        raise QualificationError("Expected one Nuvio root compiler report")
    return roots[0].read_text(encoding="utf-8", errors="strict")


def qualify(invoke, edit, emit):
    def run(label, expected):
        status, files, metrics = invoke(label)
        emit({"stage": label, "task_status": status, "output_files": len(files), **metrics})
        if status != expected:
            raise QualificationError(f"{label}: expected {expected}, observed {status}; no reuse claim")
        return files, metrics
    baseline, _ = run("baseline", "EXECUTED")
    primed, prime = run("prime", "FROM-CACHE")
    if baseline != primed:
        raise QualificationError("Relocated cached output differs from initial Android compilation")
    edit()
    edited, incremental = run("edited", "EXECUTED")
    clean, oracle = run("clean", "EXECUTED")
    if edited != clean or baseline[PROBE_CLASS] == clean[PROBE_CLASS]:
        raise QualificationError("Edited output disagrees with clean oracle or probe failed to change")
    savings = oracle["wall_ms"] - prime["wall_ms"] - incremental["wall_ms"]
    total_savings = savings - prime.get("dependency_seed_ms", 0)
    all_setup_savings = total_savings - prime.get("daemon_stop_ms", 0) - prime.get("source_setup_ms", 0)
    result = {"relocated_outputs_exact": True, "edited_outputs_exact": True,
              "invocation_savings_including_dependency_seed_ms": total_savings,
              "invocation_savings_including_all_probe_setup_ms": all_setup_savings,
              "probe_output_changed": True, "incremental_sources": incremental["sources"],
              "incremental_fallback": incremental["fallback"], "invocation_savings_ms": savings,
              "incremental_benefit": not incremental["fallback"] and incremental["iterations"] > 0
                                     and incremental["sources"] > 0 and all_setup_savings > 0}
    emit(result)
    return result


def prepare(root):
    properties = root / "local.properties"
    probe = root / PROBE
    if properties.exists() or properties.is_symlink() or probe.exists() or probe.is_symlink():
        raise QualificationError("Qualification refuses existing property or probe source")
    probe.parent.mkdir(parents=True, mode=0o755, exist_ok=True)
    probe.write_text("package com.nuvio.app.qualification\ninternal fun stableCacheProbe(input: Int): Int = input + 1\n", encoding="utf-8")
    properties.write_text("NUVIO_SUPABASE_URL=https://compiler-prime.example.invalid\n"
                          "NUVIO_SUPABASE_ANON_KEY=synthetic-prime-qualification-only\n"
                          "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n", encoding="utf-8")


def seed_fresh_home(source, target):
    """Only dependency artifacts/metadata and the exact verified distribution.
    No project history, transform/task caches, daemon files or properties.
    """
    if target.exists() or target.is_symlink():
        raise QualificationError("Gradle home must be fresh")
    roots = ("caches/modules-2", "wrapper/dists/gradle-9.9.4-bin")
    total = 0
    count = 0
    for name in roots:
        original = source / name
        if not original.is_dir() or original.is_symlink():
            raise QualificationError("Required dependency seed missing")
        destination = target / name
        destination.mkdir(parents=True, exist_ok=False)
        for path in original.rglob("*"):
            if path.is_symlink():
                raise QualificationError("Unexpected symlink in dependency seed")
            if not path.is_file() or path.name.endswith((".lock", ".lck", ".part")) or path.name == "gc.properties":
                continue
            total += path.stat().st_size
            count += 1
            if count > 100_000 or total > 5 * 1024 * 1024 * 1024:
                raise QualificationError("Dependency seed exceeds qualification bounds")
            copied = destination / path.relative_to(original)
            copied.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, copied)
    return {"dependency_seed_files": count, "dependency_seed_bytes": total}


def expected_timeout(exit_code, log):
    failed = set(re.findall(r"(?m)^> Task (:[^\s]+) FAILED\s*$", log))
    return (exit_code != 0 and failed == {TASK}
            and f"Requesting stop of task '{TASK}' as it has exceeded its configured timeout of 15s." in log)


def task_cache_identity(root):
    if not root.is_dir() or root.is_symlink():
        raise QualificationError("Missing or unsafe isolated task cache")
    result = {}
    total = 0
    for path in root.rglob("*"):
        if path.is_symlink():
            raise QualificationError("Unexpected isolated task-cache symlink")
        if not path.is_file() or path.name.endswith(".lock") or path.name == "gc.properties":
            continue
        if not re.fullmatch(r"[0-9a-f]{32,64}", path.name):
            raise QualificationError("Unexpected isolated task-cache file")
        total += path.stat().st_size
        if len(result) >= 100_000 or total > 5 * 1024 * 1024 * 1024:
            raise QualificationError("Isolated task cache exceeds qualification bounds")
        with path.open("rb") as stream:
            result[path.relative_to(root).as_posix()] = hashlib.file_digest(stream, "sha256").hexdigest()
    if not result:
        raise QualificationError("No baseline task cache entries to protect")
    return result


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in (
            "NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64")):
        raise QualificationError("Qualification requires isolated Actions checkout and no real properties")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Qualification requires clean tracked checkout")
    if any(path.exists() or path.is_symlink() for path in (root / "local.properties", root / PROBE)):
        raise QualificationError("Refusing existing runtime properties or probe")
    aar = root / AAR
    if not aar.is_file() or aar.is_symlink():
        raise QualificationError("Missing qualified Media3 artifact")
    with aar.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != AAR_SHA:
            raise QualificationError("Media3 artifact checksum mismatch")
    with tempfile.TemporaryDirectory(prefix="nuvio-kotlin-prime-") as temporary:
        work = pathlib.Path(temporary)
        relocated = work / "relocated-checkout"
        missing = work / "missing-checkout"
        original_home = pathlib.Path(os.environ.get("GRADLE_USER_HOME", str(pathlib.Path.home() / ".gradle")))
        fresh_home = work / "fresh-gradle-home"
        isolated_cache = work / "baseline-task-cache"
        init_script = work / "qualification-cache.gradle"
        init_script.write_text(
            "gradle.settingsEvaluated { settings ->\n"
            "    if (settings.buildCache.remote != null) throw new GradleException('Remote cache not allowed in qualification')\n"
            "    settings.buildCache.local {\n"
            "        directory = new File(System.getenv('NUVIO_QUALIFICATION_CACHE'))\n"
            "        push = System.getenv('NUVIO_QUALIFICATION_CACHE_WRITE') == 'true'\n"
            "    }\n"
            "}\n"
            "gradle.beforeProject { p ->\n"
            "    if (p.path == ':composeApp') p.tasks.configureEach { t ->\n"
            "        if (t.name == 'compileAndroidMain' && System.getenv('NUVIO_QUALIFICATION_GUARD') == 'true') {\n"
            "            t.timeout.set(java.time.Duration.ofSeconds(15))\n"
            "            println('QUALIFICATION_PRIME_TIMEOUT_SECONDS=15')\n"
            "        }\n"
            "    }\n"
            "}\n", encoding="utf-8")
        prepare_started = time.monotonic()
        subprocess.run(["git", "worktree", "add", "--detach", str(relocated), "HEAD"], cwd=root, check=True)
        try:
            target = relocated / AAR
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists() or target.is_symlink():
                raise QualificationError("Unexpected existing Media3 artifact in fresh checkout")
            shutil.copyfile(aar, target)
            prepare(root)
            prepare(relocated)
            source_setup_ms = round((time.monotonic() - prepare_started) * 1000)

            def invoke(label):
                checkout = root if label == "baseline" else missing if label == "missing" else relocated
                reports = work / f"reports-{label}"
                reports.mkdir()
                seed_metrics = {}
                if label == "prime":
                    # Stop the baseline Gradle daemon so the relocated build
                    # cannot reuse its project execution state. Seed only
                    # documented dependency caches and the pinned distribution.
                    stop_started = time.monotonic()
                    subprocess.run(["./gradlew", "--stop"], cwd=root, check=True)
                    stop_ms = round((time.monotonic() - stop_started) * 1000)
                    seed_started = time.monotonic()
                    seed_metrics = seed_fresh_home(original_home, fresh_home)
                    seed_metrics["dependency_seed_ms"] = round((time.monotonic() - seed_started) * 1000)
                    seed_metrics["daemon_stop_ms"] = stop_ms
                home = original_home if label == "baseline" else fresh_home
                env = os.environ.copy()
                env.update({"GRADLE_USER_HOME": str(home),
                            "NUVIO_QUALIFICATION_CACHE": str(isolated_cache),
                            "NUVIO_QUALIFICATION_CACHE_WRITE": "true" if label == "baseline" else "false",
                            "NUVIO_QUALIFICATION_GUARD": "true" if label in ("prime", "missing") else "false"})
                command = ["./gradlew", "--init-script", str(init_script)]
                if label == "clean":
                    command.append(":composeApp:clean")
                command.extend([
                    TASK, "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
                    "-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources=false",
                    "-Pkotlin.build.report.output=file", f"-Pkotlin.build.report.file.output_dir={reports}",
                    "--no-build-cache" if label == "clean" else "--build-cache", "--configuration-cache",
                    "--console=plain", "--max-workers=2", "--stacktrace",
                    "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                    "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                ])
                print(f"Qualifying {label}", flush=True)
                started = time.monotonic()
                if label == "missing":
                    # Separate disposable worktree with an unseen synthetic
                    # input. A timeout is a negative probe, never a successful
                    # validation or state eligible for reuse.
                    before = task_cache_identity(isolated_cache)
                    log_path = work / "missing.log"
                    with log_path.open("w", encoding="utf-8") as log:
                        failed = subprocess.run(command, cwd=checkout, env=env, stdout=log,
                                                stderr=subprocess.STDOUT, text=True, timeout=180, check=False)
                    if log_path.stat().st_size > 16 * 1024 * 1024:
                        raise QualificationError("Bounded miss output exceeds qualification bounds")
                    log_text = log_path.read_text(encoding="utf-8", errors="replace")
                    elapsed = round((time.monotonic() - started) * 1000)
                    same_cache = task_cache_identity(isolated_cache) == before
                    timed_out = expected_timeout(failed.returncode, log_text)
                    print(json.dumps({"stage": "missing", "wall_ms": elapsed,
                                      "exact_compiler_task_timeout": timed_out,
                                      "task_cache_unchanged": same_cache,
                                      "timeout_configured": "QUALIFICATION_PRIME_TIMEOUT_SECONDS=15" in log_text},
                                     sort_keys=True), flush=True)
                    if not (timed_out and same_cache and "QUALIFICATION_PRIME_TIMEOUT_SECONDS=15" in log_text):
                        raise QualificationError("Unseen-input prime did not stop safely on the exact compiler timeout")
                    return elapsed
                statuses = set()
                guard_seen = False
                with subprocess.Popen(command, cwd=checkout, env=env, stdout=subprocess.PIPE,
                                      stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1) as process:
                    for line in process.stdout:
                        print(line, end="", flush=True)
                        guard_seen |= line.strip() == "QUALIFICATION_PRIME_TIMEOUT_SECONDS=15"
                        target = f"> Task {TASK}"
                        if line.strip() == target or line.strip().startswith(target + " "):
                            statuses.add(line.strip())
                    if process.wait():
                        raise QualificationError(f"{label}: Gradle compilation failed")
                elapsed = round((time.monotonic() - started) * 1000)
                target = f"> Task {TASK}"
                status = ("EXECUTED" if statuses == {target} else "FROM-CACHE" if statuses == {target + " FROM-CACHE"}
                          else "OTHER")
                metrics = {"wall_ms": elapsed, **seed_metrics}
                if label == "prime":
                    metrics["source_setup_ms"] = source_setup_ms
                    metrics["timeout_configured"] = guard_seen
                    if not guard_seen:
                        raise QualificationError("Expected bounded prime task timeout configuration")
                if status == "EXECUTED":
                    metrics.update(parse_report(read_root_report(reports)))
                output = checkout / "composeApp/build/classes/kotlin/android/main"
                if not output.resolve().is_relative_to(checkout.resolve()):
                    raise QualificationError("Compiler output escapes qualification checkout")
                return status, digest_tree(output), metrics

            def edit():
                path = relocated / PROBE
                before = path.read_text(encoding="utf-8")
                if before.count("input + 1") != 1:
                    raise QualificationError("Unexpected probe source")
                path.write_text(before.replace("input + 1", "input + 2"), encoding="utf-8")

            result = qualify(invoke, edit, lambda record: print(json.dumps(record, sort_keys=True), flush=True))
            miss_started = time.monotonic()
            subprocess.run(["git", "worktree", "add", "--detach", str(missing), "HEAD"], cwd=root, check=True)
            try:
                dependency = missing / AAR
                dependency.parent.mkdir(parents=True, exist_ok=True)
                if dependency.exists() or dependency.is_symlink():
                    raise QualificationError("Unexpected Media3 artifact in miss checkout")
                shutil.copyfile(aar, dependency)
                prepare(missing)
                probe = missing / PROBE
                probe.write_text(probe.read_text(encoding="utf-8").replace("input + 1", "input + 99"), encoding="utf-8")
                miss_probe_ms = invoke("missing")
            finally:
                # A failed prime's entire project state is discarded, never
                # copied into or used to validate the real edited checkout.
                subprocess.run(["git", "worktree", "remove", "--force", str(missing)], cwd=root, check=True)
            miss_total_ms = round((time.monotonic() - miss_started) * 1000)
            savings = result["invocation_savings_including_all_probe_setup_ms"]
            break_even = round(100 * miss_total_ms / (miss_total_ms + savings), 1) if savings > 0 else None
            print(json.dumps({"bounded_miss_qualified": True, "miss_probe_ms": miss_probe_ms,
                              "miss_total_ms": miss_total_ms, "observed_hit_savings_ms": savings,
                              "break_even_hit_rate_percent": break_even}, sort_keys=True), flush=True)
        finally:
            if fresh_home.is_dir():
                subprocess.run(["./gradlew", "--gradle-user-home", str(fresh_home), "--stop"],
                               cwd=root, check=False)
            # Nothing from the synthetic checkout or its local cache is uploaded.
            (root / PROBE).unlink(missing_ok=True)
            (root / "local.properties").unlink(missing_ok=True)
            subprocess.run(["git", "worktree", "remove", "--force", str(relocated)], cwd=root, check=True)


class Tests(unittest.TestCase):
    def test_bounded_miss_requires_exact_task_timeout_not_arbitrary_failure_or_hit(self):
        message = f"Requesting stop of task '{TASK}' as it has exceeded its configured timeout of 15s."
        log = f"> Task {TASK} FAILED\n{message}\n"
        self.assertTrue(expected_timeout(1, log))
        for status, text in ((0, log), (1, f"> Task {TASK} FAILED"), (1, log + "> Task :other FAILED"),
                             (1, log.replace("15s", "30s"))):
            self.assertFalse(expected_timeout(status, text))

    def test_read_only_cache_fingerprint_detects_changes(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            entry = root / ("a" * 32)
            entry.write_bytes(b"synthetic-output")
            first = task_cache_identity(root)
            (root / "gc.properties").write_text("ignored metadata")
            self.assertEqual(first, task_cache_identity(root))
            entry.write_bytes(b"modified")
            self.assertNotEqual(first, task_cache_identity(root))

    def test_seed_only_dependencies_and_pinned_wrapper_into_fresh_home(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            old, new = root / "old", root / "new"
            fixtures = ("caches/modules-2/files-2.1/dependency.jar",
                        "caches/modules-2/modules-2.lock",
                        "caches/modules-2/gc.properties",
                        "wrapper/dists/gradle-9.9.4-bin/hash/distribution.zip",
                        "wrapper/dists/gradle-9.9.4-bin/hash/distribution.zip.lck",
                        "wrapper/dists/gradle-9.9.4-bin/hash/distribution.zip.ok",
                        "wrapper/dists/gradle-9.9.3-bin/unrelated.zip",
                        "caches/build-cache-1/old-task", "caches/9.9.4/transforms/old",
                        "daemon/old.pid", "gradle.properties")
            for name in fixtures:
                file = old / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_bytes(name.encode())
            seed_fresh_home(old, new)
            self.assertEqual({p.relative_to(new).as_posix() for p in new.rglob("*") if p.is_file()},
                             {fixtures[0], fixtures[3], fixtures[5]})
            with self.assertRaises(QualificationError):
                seed_fresh_home(old, new)

    def test_exact_cache_priming_then_affected_source_and_clean_oracle(self):
        baseline = {PROBE_CLASS: "old", "other.class": "same"}
        changed = {PROBE_CLASS: "new", "other.class": "same"}
        stages = {
            "baseline": ("EXECUTED", baseline, {"task_ms": 200_000, "wall_ms": 210_000}),
            "prime": ("FROM-CACHE", baseline, {"wall_ms": 5_000}),
            "edited": ("EXECUTED", changed, {"task_ms": 9000, "wall_ms": 14_000, "iterations": 1, "sources": 1, "fallback": False}),
            "clean": ("EXECUTED", changed, {"task_ms": 210_000, "wall_ms": 220_000}),
        }
        calls, edits = [], []
        result = qualify(lambda label: (calls.append(label), stages[label])[1], lambda: edits.append(True), lambda _: None)
        self.assertEqual(calls, ["baseline", "prime", "edited", "clean"])
        self.assertEqual(edits, [True])
        self.assertTrue(result["incremental_benefit"])
        self.assertTrue(result["edited_outputs_exact"])
        self.assertEqual(result["invocation_savings_ms"], 201_000)
        stages["prime"][2]["dependency_seed_ms"] = 202_000
        self.assertFalse(qualify(lambda label: stages[label], lambda: None, lambda _: None)["incremental_benefit"])
        stages["prime"][2].pop("dependency_seed_ms")
        stages["edited"][2]["fallback"] = True
        self.assertFalse(qualify(lambda label: stages[label], lambda: None, lambda _: None)["incremental_benefit"])
        stages["clean"] = ("EXECUTED", baseline, {"wall_ms": 220_000})
        with self.assertRaises(QualificationError):
            qualify(lambda label: stages[label], lambda: None, lambda _: None)
        stages["prime"] = ("EXECUTED", baseline, {"wall_ms": 210_000})
        with self.assertRaises(QualificationError):
            qualify(lambda label: stages[label], lambda: None, lambda _: None)

    def test_parse_report_only_safe_timing_and_source_counts(self):
        report = "Task ':composeApp:compileAndroidMain' finished in 12.345 s\nCompile iteration:\n    /work/Probe.kt\n    /work/Other.kt\nOther information\n"
        self.assertEqual(parse_report(report), {"task_ms": 12345, "iterations": 1, "sources": 2, "fallback": False})
        self.assertTrue(parse_report(report + "Non-incremental compilation will be performed\n")["fallback"])
        with self.assertRaises(QualificationError):
            parse_report("Task ':composeApp:compileAndroidMain' was skipped: FROM-CACHE\n")

    def test_class_tree_requires_probe_and_tracks_all_bytes(self):
        with tempfile.TemporaryDirectory() as t:
            path = pathlib.Path(t)
            (path / PROBE_CLASS).parent.mkdir(parents=True)
            (path / PROBE_CLASS).write_bytes(b"old")
            first = digest_tree(path, minimum_classes=1)
            (path / PROBE_CLASS).write_bytes(b"new")
            self.assertNotEqual(first, digest_tree(path, minimum_classes=1))
            (path / PROBE_CLASS).unlink()
            with self.assertRaises(QualificationError):
                digest_tree(path, minimum_classes=1)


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
        except (QualificationError, OSError, subprocess.SubprocessError) as exc:
            parser.exit(1, "Qualification failed: " + (str(exc) if isinstance(exc, QualificationError) else "qualification command failed") + "\n")
