#!/usr/bin/env python3
"""Compare exact clean and affected-source Kotlin outputs for both Android distributions."""
import argparse
import hashlib
import json
import os
import pathlib
import re
import subprocess
import tempfile
import unittest

TASK = ":composeApp:compileAndroidMain"
MAX_REPORT_BYTES = 16 * 1024 * 1024
MAX_OUTPUT_FILES = 100_000
MAX_OUTPUT_BYTES = 2 * 1024 * 1024 * 1024
PLAN = (
    ("default-full", "full", False, True),
    ("default-playstore", "playstore", False, True),
    ("experimental-full-clean", "full", True, True),
    ("experimental-playstore-switch", "playstore", True, False),
    ("experimental-full-switch", "full", True, False),
)


class QualificationError(RuntimeError):
    pass


def digest_tree(directory, minimum_classes=1):
    if not directory.is_dir() or directory.is_symlink():
        raise QualificationError("Kotlin class output directory missing or unsafe")
    result = {}
    total = classes = 0
    for path in sorted(directory.rglob("*")):
        if path.is_symlink():
            raise QualificationError("Unexpected symlink in Kotlin output")
        if not path.is_file():
            continue
        total += path.stat().st_size
        if total > MAX_OUTPUT_BYTES or len(result) >= MAX_OUTPUT_FILES:
            raise QualificationError("Kotlin output exceeds qualification bounds")
        if path.suffix == ".class":
            classes += 1
        with path.open("rb") as stream:
            result[path.relative_to(directory).as_posix()] = hashlib.file_digest(stream, "sha256").hexdigest()
    if classes < minimum_classes:
        raise QualificationError("Expected Kotlin class output is missing")
    return result


def root_compile_report(directory):
    # Gradle included builds also write into the requested report directory.
    # The actual project's root name is Nuvio; buildSrc can contain duplicate
    # parent task records and must not be used as the compiler evidence owner.
    reports = [p for p in directory.rglob("*.txt") if p.is_file() and not p.is_symlink()]
    if len(reports) > 16 or sum(p.stat().st_size for p in reports) > MAX_REPORT_BYTES:
        raise QualificationError("Compiler reports exceed qualification bounds")
    roots = [p for p in reports if re.fullmatch(r"Nuvio-build-[0-9-]+\.txt", p.name)]
    if len(roots) != 1:
        raise QualificationError(f"Expected one Nuvio root report (observed {len(roots)} root and {len(reports)} total)")
    contents = roots[0].read_text(encoding="utf-8", errors="strict")
    # Some Kotlin report versions omit the module prefix for an individual
    # task. The Gradle console has independently verified the exact task.
    exact = len(re.findall(r"(?m)^Task ':composeApp:compileAndroidMain' ", contents))
    short = len(re.findall(r"(?m)^Task ':compileAndroidMain' ", contents))
    if exact == 0 and short == 1:
        contents = re.sub(r"(?m)^Task ':compileAndroidMain' ",
                          "Task ':composeApp:compileAndroidMain' ", contents)
        exact = 1
    if exact != 1:
        raise QualificationError(f"Expected one Android compiler task in root report (observed {exact} exact, {short} shortened)")
    return contents


def parse_compile_report(report):
    sections = re.split(r"(?m)(?=^Task '[^']+' (?:finished in|was skipped:))", report)
    matches = [
        section for section in sections
        if section.startswith(f"Task '{TASK}' ")
    ]
    if len(matches) != 1:
        raise QualificationError("Expected one exact Kotlin compilation report")
    section = matches[0]
    heading = re.match(r"^Task '" + re.escape(TASK) + r"' finished in ([0-9,]+)\.([0-9]{3}) s(?:\n|$)", section)
    if heading is None:
        raise QualificationError("Kotlin task did not report completed compilation")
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
    return {
        "task_ms": int(heading[1].replace(",", "")) * 1000 + int(heading[2]),
        "iterations": iterations,
        "sources": sources,
        "fallback": ("REBUILD_REASON:" in section
                     or "Non-incremental compilation will be performed" in section),
    }


def executed_task(lines):
    target = f"> Task {TASK}"
    statuses = {line.strip() for line in lines if line.strip() == target or line.strip().startswith(target + " ")}
    return statuses == {target}


def class_destination(repo, report):
    class_root = (repo / "composeApp/build/classes/kotlin").resolve()
    if not class_root.is_relative_to(repo.resolve()):
        raise QualificationError("Kotlin class output escapes checkout")
    reported = re.findall(r"outputFiles=\[([^\]\n]+)\]", report)
    if not reported:
        return class_root / "android/main"
    candidates = set()
    for listing in reported:
        for item in listing.split(","):
            candidate = pathlib.Path(item.strip())
            if not candidate.is_absolute():
                continue
            resolved = candidate.resolve()
            if resolved.is_relative_to(class_root) and resolved != class_root:
                candidates.add(resolved)
    if len(candidates) != 1:
        raise QualificationError("Expected one reported Kotlin class output directory")
    return candidates.pop()


def qualify(invoke, emit):
    baselines = {}
    for label, distribution, experimental, clean in PLAN:
        files, metrics = invoke(label, distribution, experimental, clean)
        if not experimental:
            baselines[distribution] = files
        reference = baselines[distribution]
        missing = len(reference.keys() - files.keys())
        extra = len(files.keys() - reference.keys())
        changed = sum(files[key] != reference[key] for key in files.keys() & reference.keys())
        exact = not (missing or extra or changed)
        emit({"label": label, "distribution": distribution, "experimental": experimental,
              "clean": clean, "output_files": len(files), "exact_match": exact,
              "missing": missing, "extra": extra, "changed": changed, **metrics})
        if len(baselines) == 2 and baselines["full"] == baselines["playstore"]:
            raise QualificationError("Clean distribution outputs unexpectedly identical")
        if not exact:
            raise QualificationError("Experimental Kotlin output differs from clean reference")
        if experimental and not clean and (
            metrics["fallback"] or metrics["iterations"] < 1 or metrics["sources"] < 1
        ):
            raise QualificationError("Switch did not demonstrate affected-source compilation")


def execute(root):
    # This pilot deliberately compiles synthetic configuration, never the
    # credentials used by ordinary APK builds. Do not overwrite an existing file.
    properties = root / "local.properties"
    if properties.exists() or properties.is_symlink() or any(
        name in os.environ for name in ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64")
    ):
        raise QualificationError("Qualification requires an isolated checkout without runtime properties")
    if not os.environ.get("GITHUB_ACTIONS") == "true":
        raise QualificationError("Actual qualification runs only in its isolated Actions job")
    with properties.open("x", encoding="utf-8") as stream:
        stream.write("NUVIO_SUPABASE_URL=https://example.invalid\n"
                     "NUVIO_SUPABASE_ANON_KEY=qualification-not-a-secret\n"
                     "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n")
    try:
        # Keep raw compiler reports in runner temp and read only allowed fields.
        with tempfile.TemporaryDirectory(prefix="nuvio-kotlin-qualification-") as report_root:
            def invoke(label, distribution, experimental, clean):
                report_dir = pathlib.Path(report_root) / label
                report_dir.mkdir()
                command = ["./gradlew"]
                if clean:
                    command.append(":composeApp:clean")
                command.extend([
                    TASK, f"-Pnuvio.android.distribution={distribution}",
                    "-Pnuvio.ios.distribution=appstore",
                    f"-Pkotlin.jvm.enableIncrementalCompilationOfCommonSources={str(experimental).lower()}",
                    "-Pkotlin.build.report.output=file",
                    f"-Pkotlin.build.report.file.output_dir={report_dir}",
                    "--no-build-cache", "--configuration-cache", "--console=plain",
                    "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                    "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
                    "--max-workers=2", "--stacktrace",
                ])
                print(f"Qualifying {label}", flush=True)
                # Synthetic inputs only; ordinary Gradle output is visible for
                # diagnosing source/compiler failures. Raw reports are not exported.
                status_lines = set()
                with subprocess.Popen(command, cwd=root, stdout=subprocess.PIPE,
                                      stderr=subprocess.STDOUT, text=True, errors="replace",
                                      bufsize=1) as process:
                    for line in process.stdout:
                        print(line, end="", flush=True)
                        if line.startswith(f"> Task {TASK}"):
                            status_lines.add(line.strip())
                    code = process.wait()
                if code:
                    raise QualificationError(f"{label}: Gradle compilation failed")
                if not executed_task(status_lines):
                    raise QualificationError("Actual Kotlin task execution was not observed")
                report = root_compile_report(report_dir)
                metrics = parse_compile_report(report)
                # Read only the pinned compiler's declared output, never its
                # cacheable/local-state directories or any generated config.
                destination = class_destination(root, report)
                return digest_tree(destination, minimum_classes=1000), metrics
            qualify(invoke, lambda row: print(json.dumps(row, sort_keys=True), flush=True))
    finally:
        properties.unlink()




class QualificationTests(unittest.TestCase):
    def test_digest_includes_content_relative_names_metadata_and_rejects_empty_tree(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            (root / "pkg").mkdir()
            (root / "pkg/Example.class").write_bytes(b"synthetic class")
            (root / "META-INF").mkdir()
            (root / "META-INF/main.kotlin_module").write_bytes(b"synthetic metadata")
            before = digest_tree(root)
            self.assertEqual(set(before), {"pkg/Example.class", "META-INF/main.kotlin_module"})
            (root / "pkg/Example.class").write_bytes(b"changed")
            self.assertNotEqual(before, digest_tree(root))
            (root / "pkg/Example.class").unlink()
            with self.assertRaises(QualificationError):
                digest_tree(root)

    def test_root_report_selection_ignores_duplicate_included_build_reports(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            header = "Task ':composeApp:compileAndroidMain' finished in 10.828 s\n"
            (root / "buildSrc-build-2026-12-26-08-01-01-0.txt").write_text(header)
            (root / "Nuvio-build-2026-12-26-08-01-01-0.txt").write_text(header + "root")
            self.assertEqual(root_compile_report(root), header + "root")
            root_report = root / "Nuvio-build-2026-12-26-08-01-01-0.txt"
            root_report.write_text(header.replace(":composeApp:compileAndroidMain", ":compileAndroidMain"))
            self.assertEqual(root_compile_report(root), header)
            (root / "Nuvio-build-2026-12-26-08-01-02-0.txt").write_text(header)
            with self.assertRaises(QualificationError):
                root_compile_report(root)

    def test_digest_rejects_symlink(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            (root / "real.class").write_bytes(b"synthetic")
            (root / "link.class").symlink_to(root / "real.class")
            with self.assertRaises(QualificationError):
                digest_tree(root)

    def test_parse_only_exact_task_and_safe_counts(self):
        raw = (
            "Task ':composeApp:compileAndroidMain' finished in 10.828 s\n"
            "Compilation log for task ':composeApp:compileAndroidMain':\n"
            "  Compile iteration:\n"
            "    src/store/OnlyStore.kt <- was modified since last time\n"
            "    src/commonMain/Platform.kt\n"
            "  PRIVATE_CANARY should not appear\n"
            "Task ':other:compileAndroidMain' finished in 9.000 s\n"
            "  REBUILD_REASON: irrelevant\n"
        )
        self.assertEqual(parse_compile_report(raw), {
            "task_ms": 10828, "iterations": 1, "sources": 2, "fallback": False,
        })

    def test_reports_fallback_without_exporting_its_text(self):
        raw = (
            "Task ':composeApp:compileAndroidMain' finished in 8.309 s\n"
            "  REBUILD_REASON: Incremental compilation might be incorrect (KT-62686)\n"
        )
        self.assertEqual(parse_compile_report(raw)["fallback"], True)
        with self.assertRaises(QualificationError):
            parse_compile_report("Task ':composeApp:compileAndroidMain' was skipped: FROM-CACHE\n")

    def test_clean_baselines_then_switches_match_and_do_not_leak_variant_classes(self):
        invocations = []
        rows = []

        def fake(label, distribution, experimental, clean):
            invocations.append((label, distribution, experimental, clean))
            return {
                "shared.class": "same",
                distribution + ".class": distribution,
            }, {"task_ms": 1000, "iterations": int(experimental and not clean),
                "sources": int(experimental and not clean), "fallback": clean}

        qualify(fake, rows.append)
        self.assertEqual(invocations, [
            ("default-full", "full", False, True),
            ("default-playstore", "playstore", False, True),
            ("experimental-full-clean", "full", True, True),
            ("experimental-playstore-switch", "playstore", True, False),
            ("experimental-full-switch", "full", True, False),
        ])
        self.assertEqual(len(rows), 5)
        self.assertTrue(all(row["exact_match"] for row in rows[2:]))

    def test_task_evidence_requires_a_real_gradle_task_not_cache_or_skip(self):
        self.assertTrue(executed_task([f"> Task {TASK}"]))
        for status in ("FROM-CACHE", "UP-TO-DATE", "NO-SOURCE", "SKIPPED", "FAILED"):
            with self.subTest(status=status):
                self.assertFalse(executed_task([f"> Task {TASK}", f"> Task {TASK} {status}"]))
        self.assertFalse(executed_task(["unrelated task"]))

    def test_destination_is_confined_to_reported_class_output_not_incremental_state(self):
        with tempfile.TemporaryDirectory() as t:
            repo = pathlib.Path(t)
            classes = repo / "composeApp/build/classes/kotlin/android/main"
            classes.mkdir(parents=True)
            local_state = repo / "composeApp/build/kotlin/compileAndroidMain/local-state"
            local_state.mkdir(parents=True)
            report = f"Options for KOTLIN DAEMON: outputFiles=[{classes}, {local_state}]"
            self.assertEqual(class_destination(repo, report), classes)
            with self.assertRaises(QualificationError):
                class_destination(repo, f"outputFiles=[{repo / 'outside/classes'}]")
            self.assertEqual(class_destination(repo, "no outputFiles field"), classes)

    def test_exact_hashes_do_not_hide_wrong_variant_or_nonincremental_fallback(self):
        for failure in ("leak", "fallback"):
            def fake(label, distribution, experimental, clean):
                files = {"same.class": "same", distribution + ".class": distribution}
                if label == "experimental-playstore-switch" and failure == "leak":
                    files["full.class"] = "full"
                return files, {"task_ms": 1000, "iterations": int(not clean),
                               "sources": int(not clean), "fallback": clean or failure == "fallback"}
            with self.subTest(failure=failure), self.assertRaises(QualificationError):
                qualify(fake, lambda row: None)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--self-test", action="store_true")
    mode.add_argument("--run", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__], exit=True)
    else:
        try:
            execute(pathlib.Path(__file__).resolve().parents[2])
        except QualificationError as exc:
            parser.exit(1, f"Qualification failed: {exc}\n")
