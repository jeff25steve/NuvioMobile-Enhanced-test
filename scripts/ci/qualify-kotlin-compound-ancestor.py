#!/usr/bin/env python3
"""Research only: qualify 14 exact cumulative source files across nine real ancestor commits."""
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
PROBE = pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/PublicDetails.kt")
BEFORE_COMMIT = "6485a672ca9fc965207a9457d27e146d83a648ca"
OLD_BLOB = "e601f07672ab7007e58aeb577c07dbaafe6b93c6"
CURRENT_BLOB = "476b91f18a5accb47e85234c1fe38e65aed64aeb"
PROBE_CLASS = "com/nuvio/app/features/details/EpisodeAlignment.class"
MULTI_BEFORE_COMMIT = "041f7a6ee6e5163e3644793241aa016e6c63e52c"
MULTI_CLASS = "com/nuvio/app/features/details/OmdbEpisodeRequestBudgetKt.class"
MULTI_FILES = {
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/OmdbEpisodeRatingsService.kt"):
        ("947a005f978d350216de81a25b6408181f173da5", "722bb0889f15df7b575fa358bd95ec2a93f1e00a"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/OmdbEpisodeRequestBudget.kt"):
        (None, "1078d748e577850e599e37509071d9e6bb38da0b"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/SeriesPlaybackResolver.kt"):
        ("78f0d4cada9dbe52b994bb6c7381759325c1d3d6", "85f63f82ef5f7b1bb095ebf7aaa0e113053e077d"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeLibraryPremieres.kt"):
        ("bec8c6d4f60958bd270ea3a4e3fcd0cfd753991f", "66cc418c9b72a8d4e82fb66190c6166e043ad31c"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeSnapshot.kt"):
        ("96ecc363df344506a1d5129611e074d0bed0b5fb", "b01e68895f8c56b487a2eb0293173e72c06d74db"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeHeroMetaRows.kt"):
        ("f70e2f586b7fcd6d6d50d0bea9f216a46dc05fa4", "845f44b0687324bd45f73dee283f0bc503900973"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeHeroSection.kt"):
        ("bd9a5ea725ddd35ed56abf0680641d61d2bb15dd", "09f2076f37e273580b795c8f234b206ff1dbb2e3"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryProviderOrders.kt"):
        ("12004fbf72c6a69221e02525533ee56d80feb1a3", "55df824648251c03d201d180a37b4d91377deb5d"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendar.kt"):
        ("a0fe5cc0dffdebd4f352558d7f48fed9339712fb", "48e2a289da106efad45542758d6c6b577f088669"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendarProgress.kt"):
        ("a103f1d5aac63ad1e9e18f23af422bcff9cd3c85", "dfabcb885548bb8e08b96112a6426324717f367e"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/mdblist/MdbListLibraryProjection.kt"):
        ("e84d2192dbe6f201feb8e2467021634d3e38e1e7", "eb9f2aa9f602428e63f511694ca1392a70e6886e"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/skip/PlayerNextEpisodeRules.kt"):
        ("cbf45d9fc5581477eca952034b03eea64aa9edc3", "29686acc3598be100e3353188140f54aa1664254"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchRepository.kt"):
        ("3f5ebff7f9fa53157e407ac918462fb66e3f1a21", "809d138a378bbd685762015259b2d8d3db564b69"),
    pathlib.Path("composeApp/src/commonMain/kotlin/com/nuvio/app/features/watching/domain/SeriesContinuity.kt"):
        ("61d7871756990098607e30d0525e651d80d52511", "fa9ffff8a28f4f7b21290ce649ef4fb6f2d2132f"),
}
AAR = pathlib.Path("tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar")
AAR_SHA = "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab"


class QualificationError(RuntimeError):
    pass


def digest_tree(directory, minimum_classes=1000, required_class=PROBE_CLASS):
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
    if classes < minimum_classes or (required_class is not None and required_class not in hashes):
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


def qualify(invoke, edit, emit, expected_class=PROBE_CLASS, added=False):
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
    if incremental["fallback"] or incremental["iterations"] < 1 or incremental["sources"] < 1:
        raise QualificationError("No useful verified incremental work; do not spend a cold oracle")
    clean, oracle = run("clean", "EXECUTED")
    if (edited != clean or expected_class not in clean or
            baseline.get(expected_class) == clean[expected_class] or
            (added and expected_class in baseline)):
        raise QualificationError("Edited output disagrees with clean oracle or historical source edit did not change expected class")
    savings = oracle["wall_ms"] - prime["wall_ms"] - incremental["wall_ms"]
    total_savings = savings - prime.get("dependency_seed_ms", 0)
    all_setup_savings = total_savings - prime.get("daemon_stop_ms", 0) - prime.get("source_setup_ms", 0)
    result = {"relocated_outputs_exact": True, "edited_outputs_exact": True,
              "invocation_savings_including_dependency_seed_ms": total_savings,
              "invocation_savings_including_all_probe_setup_ms": all_setup_savings,
              "historical_source_output_changed": True, "incremental_sources": incremental["sources"],
              "incremental_fallback": incremental["fallback"], "invocation_savings_ms": savings,
              "incremental_benefit": not incremental["fallback"] and incremental["iterations"] > 0
                                     and incremental["sources"] > 0 and all_setup_savings > 0}
    emit(result)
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



def verified_source(content, expected_blob):
    actual = hashlib.sha1(b"blob " + str(len(content)).encode() + b"\0" + content).hexdigest()
    if actual != expected_blob:
        raise QualificationError("Historical source identity mismatch")
    return content


def beta_catalog(data):
    stable=b'kotlin = "2.5.0"'
    beta=b'kotlin = "2.5.20-Beta1"'
    if data.count(stable)!=1 or beta in data:
        raise QualificationError("Unexpected Kotlin version identity")
    return data.replace(stable,beta)


def prepare(checkout, fixtures, old_sources, current_sources):
    properties = checkout / "local.properties"
    if properties.exists() or properties.is_symlink():
        raise QualificationError("Qualification refuses existing property file")
    for path, (old_blob, current_blob) in fixtures.items():
        source = checkout / path
        if source.is_symlink():
            raise QualificationError("Unsafe historical source")
        verified_source(source.read_bytes(), current_blob)
        if old_blob is None:
            source.unlink()
        else:
            source.write_bytes(verified_source(old_sources[path], old_blob))
    catalog=checkout / "gradle/libs.versions.toml"
    if catalog.is_symlink():raise QualificationError("Unsafe version catalog")
    catalog.write_bytes(beta_catalog(catalog.read_bytes()))
    # Same nonsecret configuration for both worktrees; no live discovery.
    with properties.open("x", encoding="utf-8") as stream:
        stream.write("NUVIO_SUPABASE_URL=https://compiler-prime.example.invalid\n"
                     "NUVIO_SUPABASE_ANON_KEY=synthetic-prime-qualification-only\n"
                     "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n")


def execute(root, distribution, workload):
    if distribution not in ("full", "playstore") or workload not in ("private", "multi"):
        raise QualificationError("Unknown fixed-distribution qualification")
    if os.environ.get("GITHUB_ACTIONS") != "true" or any(name in os.environ for name in (
            "NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "NUVIO_SUPABASE_ANON_KEY",
            "NUVIO_SUPABASE_URL", "TMDB_API_KEY", "SENTRY_DSN")):
        raise QualificationError("Qualification requires isolated Actions checkout and no real properties")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root):
        raise QualificationError("Qualification requires clean tracked checkout")
    if (root / "local.properties").exists() or (root / "local.properties").is_symlink():
        raise QualificationError("Refusing existing runtime properties")
    catalog=root / "gradle/libs.versions.toml"
    original_catalog=catalog.read_bytes()
    beta_catalog(original_catalog)
    before = MULTI_BEFORE_COMMIT if workload == "multi" else BEFORE_COMMIT
    fixtures = MULTI_FILES if workload == "multi" else {PROBE: (OLD_BLOB, CURRENT_BLOB)}
    expected_class = MULTI_CLASS if workload == "multi" else PROBE_CLASS
    current_sources = {path: verified_source((root / path).read_bytes(), versions[1])
                       for path, versions in fixtures.items()}
    old_sources = {}
    for path, (old_blob, _) in fixtures.items():
        if old_blob is None:
            # Prove this is a genuine source addition, not an arbitrary deletion.
            existing = subprocess.check_output(["git", "ls-tree", before, str(path)], cwd=root)
            if existing.strip():
                raise QualificationError("Expected historical source absence")
        else:
            old_sources[path] = verified_source(subprocess.check_output(
                ["git", "show", f"{before}:{path.as_posix()}"], cwd=root), old_blob)
    print(json.dumps({"distribution": distribution, "workload": workload,
                      "historical_sources": len(fixtures)}, sort_keys=True), flush=True)
    aar = root / AAR
    if not aar.is_file() or aar.is_symlink():
        raise QualificationError("Missing qualified Media3 artifact")
    with aar.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != AAR_SHA:
            raise QualificationError("Media3 artifact checksum mismatch")
    with tempfile.TemporaryDirectory(prefix="nuvio-fixed-ic-") as temporary:
        work = pathlib.Path(temporary)
        relocated = work / "relocated-checkout"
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
            prepare(root, fixtures, old_sources, current_sources)
            prepare(relocated, fixtures, old_sources, current_sources)
            source_setup_ms = round((time.monotonic() - prepare_started) * 1000)

            def invoke(label):
                checkout = root if label == "baseline" else relocated
                reports = work / f"reports-{label}"
                reports.mkdir()
                seed_metrics = {}
                if label == "prime":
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
                            "NUVIO_QUALIFICATION_GUARD": "true" if label == "prime" else "false"})
                command = ["./gradlew", "--init-script", str(init_script)]
                if label == "clean":
                    command.append(":composeApp:clean")
                # One fixed distribution throughout. Only the clean exact
                # reference uses the production-default (nonexperimental) scheme.
                experimental = "false" if label == "clean" else "true"
                command.extend([
                    TASK, f"-Pnuvio.android.distribution={distribution}", "-Pnuvio.ios.distribution=appstore",
                    f"-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources={experimental}",
                    "-Pkotlin.kmp.separateCompilation=false",
                    "-Pkotlin.build.report.output=file", f"-Pkotlin.build.report.file.output_dir={reports}",
                    "--no-build-cache" if label == "clean" else "--build-cache", "--configuration-cache",
                    "--console=plain", "--max-workers=2", "--stacktrace", "--configure-on-demand",
                    "-Dorg.gradle.vfs.watch=false",
                    "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                    "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                ])
                print(f"Qualifying {label}", flush=True)
                started = time.monotonic()
                statuses = set()
                guard_seen = False
                ir_mismatch = False
                # No raw properties, source paths or reports are published.
                with subprocess.Popen(command, cwd=checkout, env=env, stdout=subprocess.PIPE,
                                      stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1) as process:
                    for line in process.stdout:
                        guard_seen |= line.strip() == "QUALIFICATION_PRIME_TIMEOUT_SECONDS=15"
                        ir_mismatch |= "EXPECT_ACTUAL_IR_MISMATCH" in line
                        target_task = f"> Task {TASK}"
                        if line.strip() == target_task or line.strip().startswith(target_task + " "):
                            statuses.add(line.strip())
                    if process.wait():
                        raise QualificationError(f"{label}: Gradle compilation failed; "
                                                 f"IR mismatch={ir_mismatch}")
                elapsed = round((time.monotonic() - started) * 1000)
                target_task = f"> Task {TASK}"
                status = ("EXECUTED" if statuses == {target_task} else "FROM-CACHE"
                          if statuses == {target_task + " FROM-CACHE"} else "OTHER")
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
                required = None if workload == "multi" and label in ("baseline", "prime") else expected_class
                return status, digest_tree(output, required_class=required), metrics

            def edit():
                for path, (old_blob, new_blob) in fixtures.items():
                    source = relocated / path
                    if old_blob is None:
                        if source.exists() or source.is_symlink():
                            raise QualificationError("Unexpected historical new-file presence")
                    else:
                        verified_source(source.read_bytes(), old_blob)
                    source.write_bytes(current_sources[path])
                    verified_source(source.read_bytes(), new_blob)

            qualify(invoke, edit, lambda record: print(json.dumps(record, sort_keys=True), flush=True),
                    expected_class=expected_class, added=workload == "multi")
        finally:
            if fresh_home.is_dir():
                subprocess.run(["./gradlew", "--gradle-user-home", str(fresh_home), "--stop"],
                               cwd=root, check=False)
            catalog.write_bytes(original_catalog)
            for path, content in current_sources.items():
                (root / path).write_bytes(content)
            (root / "local.properties").unlink(missing_ok=True)
            subprocess.run(["git", "worktree", "remove", "--force", str(relocated)], cwd=root, check=True)


class Tests(unittest.TestCase):
    def test_exact_beta_version_anchor(self):
        self.assertEqual(beta_catalog(b'kotlin = "2.5.0"'),b'kotlin = "2.5.20-Beta1"')
        with self.assertRaises(QualificationError):beta_catalog(b'kotlin = "2.4.0"')

    def test_exact_oracle_qualifies_added_class_only_when_absent_in_predecessor(self):
        new = "com/example/NewClass.class"
        old = {"old.class": "same"}
        changed = {**old, new: "new"}
        runs = {
            "baseline": ("EXECUTED", old, {"wall_ms": 200000}),
            "prime": ("FROM-CACHE", old, {"wall_ms": 5000}),
            "edited": ("EXECUTED", changed, {"wall_ms": 10000, "iterations": 1, "sources": 3, "fallback": False}),
            "clean": ("EXECUTED", changed, {"wall_ms": 200000}),
        }
        result = qualify(lambda label: runs[label], lambda: None, lambda _: None, expected_class=new, added=True)
        self.assertTrue(result["incremental_benefit"])
        runs["baseline"] = ("EXECUTED", changed, {"wall_ms": 200000})
        runs["prime"] = ("FROM-CACHE", changed, {"wall_ms": 5000})
        with self.assertRaises(QualificationError):
            qualify(lambda label: runs[label], lambda: None, lambda _: None, expected_class=new, added=True)

    def test_exact_historical_source_identity(self):
        old = b"old compiler input"
        current = b"changed compiler input"
        h = lambda b: hashlib.sha1(b"blob " + str(len(b)).encode() + b"\0" + b).hexdigest()
        self.assertEqual(verified_source(old, h(old)), old)
        with self.assertRaises(QualificationError):
            verified_source(current, h(old))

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
        with self.assertRaises(QualificationError):
            qualify(lambda label: stages[label], lambda: None, lambda _: None)
        stages["edited"][2]["fallback"] = False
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
    parser.add_argument("--distribution", choices=("full", "playstore"), default="full")
    parser.add_argument("--workload", choices=("private", "multi"), default="private")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__])
    else:
        try:
            execute(pathlib.Path(__file__).resolve().parents[2], args.distribution, args.workload)
        except (QualificationError, OSError, subprocess.SubprocessError) as exc:
            parser.exit(1, "Qualification failed: " + (str(exc) if isinstance(exc, QualificationError) else "qualification command failed") + "\n")
