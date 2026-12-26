#!/usr/bin/env python3
"""Isolated Android compiler-cache qualification for stable configuration ABI."""
import argparse
import hashlib
import json
import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest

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
