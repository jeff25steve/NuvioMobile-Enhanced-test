#!/usr/bin/env python3
"""Isolated Android compiler-cache qualification for stable configuration ABI."""
import argparse
import hashlib
import io
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import tarfile
import unittest
import zipfile

APP_TASK = ":composeApp:compileAndroidMain"
CONFIG_TASK = ":runtimeConfig:compileAndroidMain"
VALUES = {
    "one": ("https://qualification-one.example.invalid", "synthetic-abi-key-one"),
    "two": ("https://qualification-two.example.invalid", "synthetic-abi-key-two"),
}


class QualificationError(RuntimeError):
    pass


def segment(text, first, last):
    if text.count(first) != 1 or text.count(last) != 1:
        raise QualificationError("Original runtime configuration anchors changed")
    start = text.index(first)
    end = text.index(last)
    if start >= end:
        raise QualificationError("Unexpected runtime configuration ordering")
    return text[start:end]


def separate_config(compose, settings):
    if 'include(":runtimeConfig")' in settings:
        raise QualificationError("Runtime configuration module already present")
    generator = segment(compose, "abstract class GenerateRuntimeConfigsTask", "plugins {")
    version_name = segment(compose, "val appVersionConfigFile =", "val iosReleaseDisabledPhases =")
    version_code = segment(compose, "val releaseAppVersionCode =", "val iosDistribution =")
    registration = segment(compose, "val runtimeLocalProperties =", "composeCompiler {")
    dir_line = 'val generatedRuntimeConfigDir = layout.buildDirectory.dir("generated/runtime-config/kotlin")\n'
    shared_source = '''        val commonMain = getByName("commonMain") {
            kotlin.srcDir(generatedRuntimeConfigDir)
        }
'''
    dependency_anchor = "        commonMain.dependencies {\n"
    if (compose.count(dir_line) != 1 or compose.count(shared_source) != 1
            or compose.count(dependency_anchor) != 1 or not generator.count("|    const val ")):
        raise QualificationError("Unexpected runtime configuration source setup")
    # Keep every generated object, property name, type, expression, fallback
    # and version source. Only avoid embedding literals in consumer bytecode.
    nonconstant_generator = generator.replace("|    const val ", "|    val ")
    app = compose
    for block in (generator, version_name, version_code, registration, dir_line):
        if app.count(block) != 1:
            raise QualificationError("Ambiguous runtime configuration block")
        app = app.replace(block, "", 1)
    app = app.replace(shared_source, '        val commonMain = getByName("commonMain")\n', 1)
    app = app.replace(dependency_anchor, dependency_anchor + '            implementation(project(":runtimeConfig"))\n', 1)
    if any(marker in app for marker in ("generateRuntimeConfigs", "generatedRuntimeConfigDir",
                                        "releaseAppVersionName", "releaseAppVersionCode")):
        raise QualificationError("Unexpected generated configuration reference")
    module = """import com.nuvio.build.toKotlinStringLiteral
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.util.Properties

""" + nonconstant_generator + """
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

""" + version_name + version_code + dir_line + """
val requestedGradleTasks = gradle.startParameter.taskNames.map { it.substringAfterLast(':').lowercase() }

""" + registration + """
kotlin {
    android {
        namespace = "com.nuvio.runtimeconfig"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        getByName("commonMain") {
            kotlin.srcDir(generatedRuntimeConfigDir)
        }
    }
}

// This module may contain runtime credentials in a real build. The pilot uses
// only synthetic values and deliberately forbids task-cache writes for this
// module. Consumer tasks use ordinary Gradle exact-input caching.
tasks.configureEach {
    outputs.cacheIf("Runtime configuration is credential-bearing") { false }
}
"""
    return app, settings.rstrip() + '\ninclude(":runtimeConfig")\n', module


def task_status(lines, task):
    target = f"> Task {task}"
    observed = {line.strip() for line in lines if line.strip() == target or line.strip().startswith(target + " ")}
    if observed == {target}:
        return "EXECUTED"
    if observed == {target + " FROM-CACHE"}:
        return "FROM-CACHE"
    return None


def snapshot(root, minimum_classes):
    directory = root / "build/classes/kotlin/android/main"
    if not directory.is_dir() or directory.is_symlink() or not directory.resolve().is_relative_to(root.resolve()):
        raise QualificationError("Expected Android class output missing")
    result, seen = {}, set()
    total = classes = 0
    values = {label: [value.encode("ascii") for value in pair] for label, pair in VALUES.items()}
    for path in sorted(directory.rglob("*")):
        if path.is_symlink():
            raise QualificationError("Unexpected class output symlink")
        if not path.is_file():
            continue
        size = path.stat().st_size
        total += size
        if size > 64 * 1024 * 1024 or total > 2 * 1024 * 1024 * 1024 or len(result) >= 100_000:
            raise QualificationError("Class output exceeds qualification bounds")
        data = path.read_bytes()
        result[path.relative_to(directory).as_posix()] = hashlib.sha256(data).hexdigest()
        if path.suffix == ".class":
            classes += 1
        for label, pair in values.items():
            for i, value in enumerate(pair):
                if value in data:
                    seen.add((label, i))
    if classes < minimum_classes:
        raise QualificationError("Expected Android compilation outputs missing")
    return result, seen


# Synthetic-only audit: never open an unrelated restored archive. These are
# Gradle's ordinary local task-output cache and versioned artifact-transform
# workspaces, not a scan of arbitrary user files or of real credentials.
CACHE_ENTRY = re.compile(r"[0-9a-f]{32,64}")
CACHE_FILE_LIMIT = 256 * 1024 * 1024
CACHE_TOTAL_LIMIT = 8 * 1024 * 1024 * 1024
CACHE_PATH_LIMIT = 200_000


def cache_snapshot(home):
    caches = home / "caches"
    result = {}
    roots = [(p, "cache") for p in caches.glob("build-cache-*")]
    roots += [(p, "transform") for p in caches.glob("*/transforms")]
    for directory, kind in roots:
        if directory.is_symlink() or not directory.is_dir():
            raise QualificationError("Unexpected cache directory")
        for path in directory.rglob("*"):
            if path.is_symlink():
                raise QualificationError("Unexpected symlink in qualification cache")
            if not path.is_file():
                continue
            if path.name.endswith(".lock") or path.name == "gc.properties":
                continue
            if kind == "cache" and not CACHE_ENTRY.fullmatch(path.name):
                raise QualificationError("Unrecognized task-cache entry")
            info = path.stat()
            result[path.relative_to(home)] = (kind, info.st_size, info.st_mtime_ns, info.st_ino)
            if len(result) > CACHE_PATH_LIMIT:
                raise QualificationError("Qualification cache inventory exceeds bounds")
    return result


def audit_changed_cache(home, before):
    after = cache_snapshot(home)
    needles = tuple(value.encode("ascii") for pair in VALUES.values() for value in pair)
    report = {"cache_entries": 0, "transform_files": 0, "members": 0, "bytes": 0}

    def bounded_read(stream, size):
        if size > CACHE_FILE_LIMIT or report["bytes"] + size > CACHE_TOTAL_LIMIT:
            raise QualificationError("Qualification cache audit exceeds byte bounds")
        data = stream.read(size + 1)
        if len(data) != size:
            raise QualificationError("Qualification cache entry changed during audit")
        report["bytes"] += len(data)
        return data

    def inspect(data, depth=0):
        report["members"] += 1
        if report["members"] > CACHE_PATH_LIMIT:
            raise QualificationError("Qualification cache audit exceeds member bounds")
        if any(needle in data for needle in needles):
            raise QualificationError("New cache output contains synthetic configuration")
        if data.startswith(b"PK\x03\x04"):
            if depth >= 3:
                raise QualificationError("Qualification archive exceeds nesting bounds")
            with zipfile.ZipFile(io.BytesIO(data)) as archive:
                for member in archive.infolist():
                    if member.is_dir():
                        continue
                    with archive.open(member) as stream:
                        inspect(bounded_read(stream, member.file_size), depth + 1)

    for relative, identity in after.items():
        if before.get(relative) == identity:
            continue
        kind, size, _, _ = identity
        path = home / relative
        try:
            if kind == "cache":
                report["cache_entries"] += 1
                if size > CACHE_FILE_LIMIT:
                    raise QualificationError("Qualification task-cache archive exceeds bounds")
                with tarfile.open(path, "r:*") as archive:
                    for entry in archive:
                        if entry.isdir():
                            continue
                        if not entry.isfile():
                            raise QualificationError("Unexpected task-cache archive member")
                        with archive.extractfile(entry) as stream:
                            inspect(bounded_read(stream, entry.size))
            else:
                report["transform_files"] += 1
                with path.open("rb") as stream:
                    inspect(bounded_read(stream, size))
        except (tarfile.TarError, zipfile.BadZipFile, OSError, RuntimeError) as exc:
            if isinstance(exc, QualificationError):
                raise
            raise QualificationError("New qualification cache entry is unreadable") from None
    if not report["cache_entries"] or not report["members"]:
        raise QualificationError("Qualification observed no newly written task-cache archives")
    return report


def write_properties(path, label):
    url, key = VALUES[label]
    path.write_text(f"NUVIO_SUPABASE_URL={url}\nNUVIO_SUPABASE_ANON_KEY={key}\n"
                    "NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n", encoding="utf-8")


def invoke(root, rotate):
    command = ["./gradlew"]
    if rotate:
        command.append(":composeApp:clean")
    command.extend([
        APP_TASK, "-Pnuvio.android.distribution=full", "-Pnuvio.ios.distribution=appstore",
        "--build-cache", "--configuration-cache", "--console=plain", "--max-workers=2",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "--stacktrace",
    ])
    observed = set()
    with subprocess.Popen(command, cwd=root, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            if line.startswith(f"> Task {APP_TASK}") or line.startswith(f"> Task {CONFIG_TASK}"):
                observed.add(line.strip())
        if process.wait():
            raise QualificationError("Synthetic Android compilation failed")
    return task_status(observed, APP_TASK), task_status(observed, CONFIG_TASK)


def verify_getters(root):
    # Execute only pure generated configuration getters, not app startup or
    # providers. No backend requests, no real credential values.
    with tempfile.TemporaryDirectory(prefix="nuvio-abi-probe-") as t:
        probe = pathlib.Path(t) / "Probe.java"
        probe.write_text("""class Probe {
  public static void main(String[] args) throws Exception {
    Class<?> c = Class.forName("com.nuvio.app.core.network.SupabaseConfig");
    Object config = c.getField("INSTANCE").get(null);
    if (!args[0].equals(c.getMethod("getURL").invoke(config))
        || !args[1].equals(c.getMethod("getANON_KEY").invoke(config))) System.exit(1);
    System.out.println("PASS: generated getters return rotated synthetic values");
  }
}
""", encoding="utf-8")
        subprocess.run(["java", "-cp", str(root / "runtimeConfig/build/classes/kotlin/android/main"),
                        str(probe), *VALUES["two"]], cwd=root, check=True)


def execute(root):
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise QualificationError("Qualification requires an isolated Actions checkout")
    compose_path = root / "composeApp/build.gradle.kts"
    settings_path = root / "settings.gradle.kts"
    properties = root / "local.properties"
    module = root / "runtimeConfig"
    if (properties.exists() or properties.is_symlink() or module.exists() or module.is_symlink()
            or compose_path.is_symlink() or settings_path.is_symlink()
            or any(name in os.environ for name in ("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64"))):
        raise QualificationError("Qualification refuses existing runtime configuration or module")
    clean = subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=root)
    if clean:
        raise QualificationError("Qualification checkout must be clean")
    compose_before, settings_before = compose_path.read_bytes(), settings_path.read_bytes()
    app, settings, build = separate_config(compose_before.decode(), settings_before.decode())
    home = pathlib.Path(os.environ.get("GRADLE_USER_HOME", pathlib.Path.home() / ".gradle")).resolve()
    cache_before = cache_snapshot(home)
    module.mkdir()
    try:
        # Temporary experiment, not a production move. Restore tracked files
        # and remove the synthetic module even on a compiler failure.
        compose_path.write_text(app, encoding="utf-8")
        settings_path.write_text(settings, encoding="utf-8")
        (module / "build.gradle.kts").write_text(build, encoding="utf-8")
        with properties.open("x", encoding="utf-8"):
            pass
        write_properties(properties, "one")
        first = invoke(root, rotate=False)
        if first != ("EXECUTED", "EXECUTED"):
            raise QualificationError("Expected actual initial consumer and config compilation")
        consumer_before, app_canaries = snapshot(root / "composeApp", 1000)
        config_before, config_canaries = snapshot(module, 11)
        if app_canaries or config_canaries != {("one", 0), ("one", 1)}:
            raise QualificationError("Synthetic config must be confined to its module")
        write_properties(properties, "two")
        second = invoke(root, rotate=True)
        consumer_after, app_canaries = snapshot(root / "composeApp", 1000)
        config_after, config_canaries = snapshot(module, 11)
        exact = consumer_before == consumer_after
        confined = not app_canaries and config_canaries == {("two", 0), ("two", 1)}
        rotated = config_before != config_after
        print(json.dumps({"consumer_status_after_rotation": second[0],
                          "config_status_after_rotation": second[1],
                          "consumer_files": len(consumer_after),
                          "consumer_outputs_exact": exact, "config_changed": rotated,
                          "synthetic_values_confined": confined}, sort_keys=True), flush=True)
        if second != ("FROM-CACHE", "EXECUTED") or not (exact and confined and rotated):
            raise QualificationError("Stable config ABI did not establish exact consumer cache reuse")
        verify_getters(root)
        # Audit after both executions while all synthetic output is still
        # present. Do not write, export or inspect old restored cache entries.
        cache_report = audit_changed_cache(home, cache_before)
        print(json.dumps({"new_cache_audit": cache_report, "synthetic_canary_hits": 0}, sort_keys=True), flush=True)
    finally:
        compose_path.write_bytes(compose_before)
        settings_path.write_bytes(settings_before)
        if properties.exists():
            properties.unlink()
        shutil.rmtree(module)


class Tests(unittest.TestCase):
    def test_move_exact_generator_and_nonconstant_values_without_touching_other_logic(self):
        repo = pathlib.Path(__file__).resolve().parents[2]
        compose = (repo / "composeApp/build.gradle.kts").read_text()
        settings = (repo / "settings.gradle.kts").read_text()
        app, root, module = separate_config(compose, settings)
        self.assertIn('include(":runtimeConfig")', root)
        self.assertIn('implementation(project(":runtimeConfig"))', app)
        self.assertNotIn("abstract class GenerateRuntimeConfigsTask", app)
        self.assertNotIn("generatedRuntimeConfigDir", app)
        self.assertNotIn("releaseAppVersionName", app)
        self.assertIn("iosReleaseDisabledPhases", app)
        self.assertIn("androidDistributionSourceDir", app)
        self.assertIn("abstract class GenerateRuntimeConfigsTask", module)
        self.assertIn("namespace = \"com.nuvio.runtimeconfig\"", module)
        self.assertIn("iosArm64()", module)
        self.assertIn("iosSimulatorArm64()", module)
        self.assertIn("outputs.cacheIf", module)
        self.assertEqual(module.count("|    val "), compose.count("|    const val "))
        self.assertEqual(module.count("|object "), compose.count("|object "))
        self.assertNotIn("|    const val ", module)

    def test_unrecognized_or_already_modified_script_refuses_to_patch(self):
        repo = pathlib.Path(__file__).resolve().parents[2]
        compose = (repo / "composeApp/build.gradle.kts").read_text()
        settings = (repo / "settings.gradle.kts").read_text()
        for source, root in ((compose.replace("abstract class GenerateRuntimeConfigsTask", "changed"), settings),
                             (compose, settings + '\ninclude(":runtimeConfig")\n')):
            with self.assertRaises(QualificationError):
                separate_config(source, root)

    def test_snapshot_discriminates_synthetic_values_and_exact_class_content(self):
        with tempfile.TemporaryDirectory() as t:
            root = pathlib.Path(t)
            classes = root / "build/classes/kotlin/android/main"
            classes.mkdir(parents=True)
            out = classes / "Example.class"
            out.write_bytes(b"synthetic " + VALUES["one"][0].encode("ascii"))
            first, seen = snapshot(root, 1)
            self.assertEqual(seen, {("one", 0)})
            out.write_bytes(b"synthetic " + VALUES["two"][1].encode("ascii"))
            second, seen = snapshot(root, 1)
            self.assertNotEqual(first, second)
            self.assertEqual(seen, {("two", 1)})
            with self.assertRaises(QualificationError):
                snapshot(root, 1000)

    def test_cache_audit_reads_only_new_entries_and_detects_nested_canaries(self):
        import io
        import tarfile
        import zipfile
        with tempfile.TemporaryDirectory() as t:
            home = pathlib.Path(t)
            cache = home / "caches/build-cache-1"
            transforms = home / "caches/9.9.4/transforms/fixture/transformed"
            cache.mkdir(parents=True)
            transforms.mkdir(parents=True)
            # Never read unrelated restored entries, even if they contain a canary.
            (cache / ("a" * 32)).write_bytes(VALUES["one"][0].encode())
            before = cache_snapshot(home)
            data = io.BytesIO()
            with zipfile.ZipFile(data, "w", zipfile.ZIP_DEFLATED) as z:
                z.writestr("Value.class", VALUES["two"][1].encode())
            with tarfile.open(cache / ("b" * 32), "w:gz") as archive:
                entry = tarfile.TarInfo("fixture.jar")
                entry.size = len(data.getvalue())
                archive.addfile(entry, io.BytesIO(data.getvalue()))
            (transforms / "value.jar").write_bytes(data.getvalue())
            with self.assertRaisesRegex(QualificationError, "synthetic configuration"):
                audit_changed_cache(home, before)
            (cache / ("b" * 32)).unlink()
            (transforms / "value.jar").unlink()
            with tarfile.open(cache / ("c" * 32), "w:gz") as archive:
                entry = tarfile.TarInfo("ordinary.class")
                entry.size = 4
                archive.addfile(entry, io.BytesIO(b"safe"))
            (transforms / "ordinary.class").write_bytes(b"safe")
            report = audit_changed_cache(home, before)
            self.assertEqual(report["cache_entries"], 1)
            self.assertEqual(report["transform_files"], 1)
            self.assertGreaterEqual(report["members"], 2)

    def test_cache_audit_fails_closed_for_unreadable_task_entry(self):
        with tempfile.TemporaryDirectory() as t:
            home = pathlib.Path(t)
            cache = home / "caches/build-cache-1"
            cache.mkdir(parents=True)
            before = cache_snapshot(home)
            (cache / ("d" * 32)).write_bytes(b"not an archive")
            with self.assertRaisesRegex(QualificationError, "unreadable"):
                audit_changed_cache(home, before)

    def test_requires_exact_observed_task_status(self):
        task = ":composeApp:compileAndroidMain"
        self.assertEqual(task_status([f"> Task {task}"], task), "EXECUTED")
        self.assertEqual(task_status([f"> Task {task} FROM-CACHE"], task), "FROM-CACHE")
        self.assertIsNone(task_status([f"> Task {task}", f"> Task {task} FAILED"], task))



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
        except (QualificationError, OSError, subprocess.CalledProcessError) as exc:
            detail = str(exc) if isinstance(exc, QualificationError) else "Qualification command failed"
            parser.exit(1, f"Qualification failed: {detail}\n")
