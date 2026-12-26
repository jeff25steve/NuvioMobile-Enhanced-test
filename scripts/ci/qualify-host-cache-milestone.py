#!/usr/bin/env python3
"""Synthetic nonsecret host compilation milestone: exact two-entry local replay."""
import argparse
import collections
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
import xml.etree.ElementTree as ET

TASKS = (":composeApp:compileAndroidMain", ":composeApp:compileAndroidHostTest")
AAR = pathlib.Path("tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar")
AAR_SHA = "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab"


class QualificationError(RuntimeError):
    pass


def cache_keys(log):
    result = {}
    for task in TASKS:
        keys = set(re.findall(r"(?m)^Build cache key for task '" + re.escape(task) + r"' is ([0-9a-f]{32})$", log))
        if len(keys) != 1:
            raise QualificationError("Missing or ambiguous exact compiler cache key")
        result[task] = keys.pop()
    if len(set(result.values())) != len(TASKS):
        raise QualificationError("Compiler keys cannot identify distinct entries")
    return result


def compiler_outcomes(log):
    result = {}
    for task in TASKS:
        states = {m or "EXECUTED" for m in re.findall(
            r"(?m)^> Task " + re.escape(task) + r"(?: ([A-Z-]+))?$", log)}
        if len(states) != 1:
            raise QualificationError("Missing or ambiguous actual compiler task outcome")
        result[task] = states.pop()
    return result


def file_hash(path):
    if not path.is_file() or path.is_symlink():
        raise QualificationError("Expected regular qualification file")
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def copy_entries(source, target, keys):
    if set(keys) != set(TASKS) or len(set(keys.values())) != len(TASKS):
        raise QualificationError("Only the two exact compiler entries are eligible")
    if target.exists() or target.is_symlink() or source.is_symlink():
        raise QualificationError("Expected isolated cache directories")
    target.mkdir()
    total = 0
    for key in keys.values():
        if not re.fullmatch(r"[0-9a-f]{32}", key):
            raise QualificationError("Invalid cache entry identity")
        entry = source / key
        before = file_hash(entry)
        size = entry.stat().st_size
        total += size
        if size <= 0 or total > 512 * 1024 * 1024:
            raise QualificationError("Bounded compiler cache entry size exceeded")
        dest = target / key
        shutil.copy2(entry, dest)
        if file_hash(dest) != before:
            raise QualificationError("Copied task entry changed")
    if {p.name for p in target.iterdir()} != set(keys.values()):
        raise QualificationError("Unexpected transferred task entries")
    return {"entries": len(keys), "bytes": total}


def compiler_outputs(root):
    base = root / "composeApp/build/classes/kotlin/android"
    if not base.is_dir() or base.is_symlink() or not base.resolve().is_relative_to(root.resolve()):
        raise QualificationError("Expected Android compiler classes")
    result = {}
    groups = collections.Counter()
    for path in sorted(base.rglob("*")):
        if path.is_symlink():
            raise QualificationError("Unsafe class manifest entry")
        if path.is_file():
            rel = path.relative_to(base).as_posix()
            result[rel] = file_hash(path)
            groups[rel.split("/", 1)[0]] += 1
    if len(result) < 1000 or not groups["main"] or len(groups) < 2:
        raise QualificationError("Expected main and host-test output trees")
    return result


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



def prepare(checkout):
    subprocess.run(["python3", "scripts/ci/prepare-host-runtime-properties.py"],
                   cwd=checkout, check=True)


def invocation(checkout, home, cache, init, stage, log):
    command = ["./gradlew", TASKS[1] if stage == "compile" else ":composeApp:testAndroidHostTest",
               "-Pnuvio.android.distribution=playstore", "-Pnuvio.ios.distribution=appstore",
               "--configuration-cache", "--build-cache", "--init-script", str(init),
               "--init-script", "scripts/gradle/host-test-outcome.init.gradle",
               "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               "-Dorg.gradle.vfs.watch=false",
               "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
               "--max-workers=2", "--configure-on-demand", "--profile", "--console=plain", "--info"]
    env = os.environ.copy()
    env.update({"GRADLE_USER_HOME": str(home), "QUALIFICATION_TASK_CACHE": str(cache),
                "QUALIFICATION_TASK_CACHE_WRITE": "true" if stage == "compile" else "false"})
    started = time.monotonic()
    with log.open("w") as stream:
        result = subprocess.run(command, cwd=checkout, env=env, stdout=stream, stderr=subprocess.STDOUT,
                                check=False, timeout=1200)
    elapsed = round((time.monotonic() - started) * 1000)
    if log.stat().st_size > 64*1024*1024:
        raise QualificationError("Raw log outside qualification bounds")
    text = log.read_text(encoding="utf-8", errors="replace")
    outcomes = compiler_outcomes(text)
    print(json.dumps({"stage": stage, "invocation_ms": elapsed, "compiler_outcomes": outcomes,
                      "gradle_exit": result.returncode}, sort_keys=True), flush=True)
    return result.returncode, elapsed, text, outcomes


def host_results(root, log):
    reports = root / "composeApp/build/test-results/testAndroidHostTest"
    subprocess.run(["python3", "scripts/tests/check-host-test-baseline.py", str(reports), str(log)],
                   cwd=root, check=True)
    outcomes = {}
    for xml in reports.glob("*.xml"):
        for case in ET.parse(xml).iter("testcase"):
            identity = (case.get("classname"), case.get("name"))
            value = ("skip" if case.find("skipped") is not None else "fail" if case.find("failure") is not None
                     else "error" if case.find("error") is not None else "pass")
            if identity in outcomes:
                raise QualificationError("Duplicate host test case")
            outcomes[identity] = value
    if len(outcomes) < 5681:
        raise QualificationError("Incomplete host case evidence")
    counts = collections.Counter(outcomes.values())
    return {"host_test_cases": len(outcomes), "host_pass": counts["pass"], "host_known_fail": counts["fail"],
            "host_skip": counts["skip"], "host_error": counts["error"]}


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise QualificationError("Qualification requires isolated Actions checkout")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Qualification requires clean tracked checkout")
    if (root/"local.properties").exists() or (root/"local.properties").is_symlink():
        raise QualificationError("Refusing existing runtime properties")
    aar = root / AAR
    if file_hash(aar) != AAR_SHA:
        raise QualificationError("Pinned Media3 input identity mismatch")
    with tempfile.TemporaryDirectory(prefix="nuvio-host-milestone-") as tmp:
        work = pathlib.Path(tmp)
        relocated = work / "relocated"
        producer_cache, consumer_cache = work/"producer-cache", work/"consumer-cache"
        producer_cache.mkdir()
        original_home = pathlib.Path(os.environ.get("GRADLE_USER_HOME", str(pathlib.Path.home()/".gradle")))
        fresh_home = work/"fresh-home"
        init = work/"local-task-cache.gradle"
        init.write_text(
            "gradle.settingsEvaluated { settings ->\n"
            "    if (settings.buildCache.remote != null) throw new GradleException('Remote cache not allowed')\n"
            "    settings.buildCache.local {\n"
            "        directory = new File(System.getenv('QUALIFICATION_TASK_CACHE'))\n"
            "        push = System.getenv('QUALIFICATION_TASK_CACHE_WRITE') == 'true'\n"
            "    }\n"
            "}\n")
        subprocess.run(["git", "worktree", "add", "--detach", str(relocated), "HEAD"], cwd=root, check=True)
        try:
            target = relocated/AAR
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists() or target.is_symlink():
                raise QualificationError("Unexpected relocated Media3 artifact")
            shutil.copyfile(aar, target)
            prepare(root)
            prepare(relocated)
            if file_hash(root/"local.properties") != file_hash(relocated/"local.properties"):
                raise QualificationError("Synthetic host fixtures differ")
            code, compile_ms, log, outcomes = invocation(root, original_home, producer_cache, init,
                                                        "compile", work/"compile.log")
            if code or any(value != "EXECUTED" for value in outcomes.values()):
                raise QualificationError("Cold compiler milestone did not execute both tasks")
            keys = cache_keys(log)
            original_outputs = compiler_outputs(root)
            started = time.monotonic()
            subprocess.run(["./gradlew", "--stop"], cwd=root, check=True, stdout=subprocess.DEVNULL)
            seed_stats = seed_fresh_home(original_home, fresh_home)
            # Install the same checked-in mirror policy, not inherited user-home state.
            (fresh_home / "init.d").mkdir()
            mirror = relocated / ".github/gradle/maven-central-mirror.init.gradle"
            if not mirror.is_file() or mirror.is_symlink():
                raise QualificationError("Missing trusted mirror policy")
            shutil.copyfile(mirror, fresh_home / "init.d/maven-central-mirror.init.gradle")
            copied = copy_entries(producer_cache, consumer_cache, keys)
            setup_ms = round((time.monotonic() - started)*1000)
            print(json.dumps({"relocation_setup_ms": setup_ms, **seed_stats, **copied}, sort_keys=True), flush=True)
            # Preserve owning buildSrc tests, run before actual host suite; no
            # application dependency or fresh host validation is replaced.
            env = dict(os.environ, GRADLE_USER_HOME=str(fresh_home))
            buildsrc_started = time.monotonic()
            with (work/"buildsrc.log").open("w") as stream:
                subprocess.run(["./gradlew", "-p", "buildSrc", "test", "--no-build-cache",
                                "-Dorg.gradle.jvmargs=-Xmx3g -Xms512m -XX:MaxMetaspaceSize=768m -XX:+UseParallelGC",
                                "--console=plain", "--max-workers=2"], cwd=relocated, env=env,
                               stdout=stream, stderr=subprocess.STDOUT, check=True, timeout=600)
            buildsrc_ms = round((time.monotonic()-buildsrc_started)*1000)
            code, host_ms, replay, outcomes = invocation(relocated, fresh_home, consumer_cache, init,
                                                        "host", work/"host.log")
            if any(value != "FROM-CACHE" for value in outcomes.values()):
                raise QualificationError("Both exact compiler entries were not restored")
            if compiler_outputs(relocated) != original_outputs:
                raise QualificationError("Relocated host class outputs differ")
            counts = host_results(relocated, work/"host.log")
            print(json.dumps({"compile_ms": compile_ms, "relocated_host_invocation_ms": host_ms,
                              "buildsrc_ms": buildsrc_ms, "relocation_setup_ms": setup_ms,
                              "exact_class_outputs": len(original_outputs), "class_outputs_equal": True,
                              "fresh_host_validation": True, **counts}, sort_keys=True), flush=True)
            # No local cache or raw reports are exported across runners. This is
            # an isolated proof of entry-level relocation, not a production gate.
        finally:
            if fresh_home.is_dir():
                subprocess.run(["./gradlew", "--gradle-user-home", str(fresh_home), "--stop"],
                               cwd=root, check=False, stdout=subprocess.DEVNULL)
            (root/"local.properties").unlink(missing_ok=True)
            subprocess.run(["git", "worktree", "remove", "--force", str(relocated)], cwd=root, check=True)


class Tests(unittest.TestCase):
    def test_exact_two_compiler_cache_keys(self):
        log = "\n".join(f"Build cache key for task '{task}' is {char*32}" for task, char in zip(TASKS, "ab"))
        self.assertEqual(cache_keys(log), {TASKS[0]: "a"*32, TASKS[1]: "b"*32})
        for invalid in ("", log.splitlines()[0], log + f"\nBuild cache key for task '{TASKS[0]}' is {'c'*32}"):
            with self.assertRaises(QualificationError):
                cache_keys(invalid)

    def test_copy_only_the_two_qualified_entries(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            old, new = root/"old", root/"new"
            old.mkdir()
            for char in "abc":
                (old/(char*32)).write_bytes(char.encode())
            keys = {TASKS[0]: "a"*32, TASKS[1]: "b"*32}
            self.assertEqual(copy_entries(old,new,keys)["entries"], 2)
            self.assertEqual({p.name for p in new.iterdir()}, {"a"*32,"b"*32})
            self.assertEqual((new/("a"*32)).read_bytes(), b"a")
            (old/("a"*32)).unlink()
            (old/("a"*32)).symlink_to(old/("b"*32))
            with self.assertRaises(QualificationError):
                copy_entries(old,root/"bad",keys)

    def test_compiler_outcomes_are_explicit_and_unambiguous(self):
        log = "\n".join("> Task "+task+" FROM-CACHE" for task in TASKS)
        self.assertEqual(compiler_outcomes(log), {task:"FROM-CACHE" for task in TASKS})
        for invalid in ("", log+"\n> Task "+TASKS[0]+" FAILED"):
            with self.assertRaises(QualificationError):
                compiler_outcomes(invalid)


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
        except (QualificationError, OSError, subprocess.SubprocessError) as error:
            parser.exit(1, "Qualification failed: " + (str(error) if isinstance(error, QualificationError)
                                                       else "qualification command failed") + "\n")
