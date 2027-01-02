import contextlib
import hashlib
import io
import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import zipfile

import run


class PublicReceiptTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.log = self.root / "log"
        self.tasks = "".join(run.PREFIX_TASK + name + "\n" for name in sorted(run.REQUIRED_TASKS))

    def tearDown(self):
        self.temp.cleanup()

    def test_exact_graph_and_21_classes(self):
        self.log.write_text(self.tasks + "".join(
            run.PREFIX_CLASS + role + " " + name + " " + hashlib.sha256(name.encode()).hexdigest() + "\n"
            for role, expected in run.EXPECTED_CLASSES.items() for name in sorted(expected)
        ))
        tasks, classes = run.read_graph(self.log)
        self.assertEqual(tasks, run.REQUIRED_TASKS)
        self.assertEqual(sum(map(len, classes.values())), 21)

    def test_disallowed_project_task_and_duplicates_fail(self):
        for task in (
            ":distribution-full:compileAndroidMain", ":distribution-store:compileAndroidMain", ":composeApp:compileAndroidMain",
            ":androidApp:assembleFullDebug", ":distribution-contracts:testAndroidHostTest",
            ":distribution-store:bundleAndroidMainAar", next(iter(run.REQUIRED_TASKS)),
        ):
            self.log.write_text(self.tasks + run.PREFIX_TASK + task + "\n")
            with self.assertRaises(run.Hold):
                run.read_graph(self.log)

    def test_missing_graph_and_unexpected_class_fail(self):
        self.log.write_text("")
        with self.assertRaises(run.Hold):
            run.read_graph(self.log)
        self.log.write_text(self.tasks + run.PREFIX_CLASS +
                            "contracts com/nuvio/app/features/plugins/StoredPluginsState.class " + "a" * 64 + "\n")
        with self.assertRaises(run.Hold):
            run.read_graph(self.log)

    def test_safe_diagnostic_categories_and_source_position(self):
        self.log.write_text(
            "e: file:///home/runner/work/Nuvio/distribution-contracts/build.gradle.kts:5:11 Unresolved reference 'contractOutput'\n"
            "org.jetbrains.kotlin.gradle.tasks.CompilationErrorException: Compilation error\n"
            "NUVIO_PUBLIC_CAUSE_HASH=" + run.sha(b"org.jetbrains.kotlin.gradle.tasks.CompilationErrorException") + "\n"
            "NUVIO_PUBLIC_CAUSE_CODE=18\n"
            "Compose Runtime is not on the classpath\n"
            "unrelated secret-like text not permitted in diagnostics\n"
        )
        with contextlib.redirect_stdout(io.StringIO()) as out:
            result = run.diagnostic_receipt(self.log, True)
        self.assertTrue({10, 11, 18} <= {entry[0] for entry in result["codes"]})
        self.assertEqual(result["positions"][0][:4], [1, 5, 11, 11])
        self.assertEqual(result["positions"][0][4], run.sha(b"contractOutput"))
        self.assertNotIn("secret-like", repr(result))
        self.assertNotIn("/home/runner", out.getvalue())
        self.assertNotIn("secret-like", out.getvalue())
        self.assertNotIn("contractOutput", out.getvalue())
        self.assertNotIn("org.jetbrains.kotlin.gradle.tasks.CompilationErrorException", out.getvalue())
        self.assertIn(run.sha(b"org.jetbrains.kotlin.gradle.tasks.CompilationErrorException"), result["causeHashes"])

    def test_unclassified_and_guard_markers(self):
        self.log.write_text("NUVIO_PUBLIC_GUARD=3\nNUVIO_PUBLIC_REJECTED_HASH=" + run.sha(b":distribution-store:unexpectedTask") + "\n")
        with contextlib.redirect_stdout(io.StringIO()):
            result = run.diagnostic_receipt(self.log, True)
        self.assertEqual(result["guardCodes"], [3])
        self.assertNotIn("unexpectedTask", repr(result))
        self.assertEqual(result["rejectedHashes"], [run.sha(b":distribution-store:unexpectedTask")])
        self.log.write_text("unclassified failure")
        self.assertEqual(run.diagnostic_receipt(self.log, True)["codes"], [[99, 1]])

    def test_selector_inventory_header_only_and_missing(self):
        # Synthetic class header tests verifier bounds, not actual JVM validity.
        jar = self.root / "selector.jar"
        with zipfile.ZipFile(jar, "w", compression=zipfile.ZIP_STORED) as out:
            out.writestr(run.SELECTOR, b"\xca\xfe\xba\xbe\x00\x00\x00\x37")
        self.assertEqual(run.verify_selector(jar), run.sha(jar.read_bytes()))
        with zipfile.ZipFile(jar, "a") as out:
            out.writestr("unexpected.class", b"x")
        with self.assertRaises(run.Hold):
            run.verify_selector(jar)
        with self.assertRaises(run.Hold):
            run.verify_selector(self.root / "missing.jar")
        symlink = self.root / "symlink.jar"
        with zipfile.ZipFile(symlink, "w") as out:
            info = zipfile.ZipInfo(run.SELECTOR)
            info.create_system = 3
            info.external_attr = (0o120777 << 16)
            out.writestr(info, b"\xca\xfe\xba\xbe\x00\x00\x00\x37")
        with self.assertRaises(run.Hold):
            run.verify_selector(symlink)

    def test_dry_output_absence_and_module_hash(self):
        previous = Path.cwd()
        try:
            os.chdir(self.root)
            run.verify_dry_output_absent()
            build = self.root / "distribution-contracts/build"
            build.mkdir(parents=True)
            run.verify_dry_output_absent()
            (build / "unexpected.class").write_bytes(b"synthetic")
            with self.assertRaises(run.Hold):
                run.verify_dry_output_absent()
            (build / "unexpected.class").unlink()
            (build / "link").symlink_to(self.root / "unrelated")
            with self.assertRaises(run.Hold):
                run.verify_dry_output_absent()
        finally:
            os.chdir(previous)
        self.log.write_text(run.PREFIX_MODULE + "a" * 64 + "\n")
        self.assertEqual(run.read_module_hashes(self.log), ["a" * 64])
        self.log.write_text(self.log.read_text() * 2)
        with self.assertRaises(run.Hold):
            run.read_module_hashes(self.log)

    def test_bounded_receipt(self):
        run.write_receipt(self.root, {"status": 0, "sourceTree": run.SOURCE_TREE})
        target = self.root / "plugin-contract-public-receipt.json"
        self.assertTrue(target.is_file())
        with self.assertRaises(run.Hold):
            run.write_receipt(self.root, {"unexpected": "x" * run.MAX_RECEIPT})
        target.unlink()
        target.symlink_to(self.root / "unrelated")
        with self.assertRaises(run.Hold):
            run.write_receipt(self.root, {"status": 1})


class AdmissionTests(unittest.TestCase):
    def test_exact_source_mask_and_sole_parent_with_local_git_fixture(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "repo"
            root.mkdir()
            runner = Path(tmp) / "runner"
            runner.mkdir()
            def git(*args):
                return subprocess.check_output(["git", "-C", str(root), *args], text=True,
                                               stderr=subprocess.DEVNULL).strip()
            git("init", "--quiet")
            git("config", "user.name", "Public fixture")
            git("config", "user.email", "public-fixture@example.invalid")
            (root / "base.txt").write_text("base")
            git("add", "base.txt")
            git("commit", "--quiet", "-m", "base")
            parent = git("rev-parse", "HEAD")
            (root / "base.txt").write_text("candidate")
            git("add", "base.txt")
            source_tree = git("write-tree")
            for name in run.RESEARCH_FILES:
                p = root / name
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text("synthetic research file")
            git("add", *run.RESEARCH_FILES)
            git("commit", "--quiet", "-m", "research")
            head = git("rev-parse", "HEAD")
            env = {
                "PATH": os.environ["PATH"], "GITHUB_ACTIONS": "true", "GITHUB_EVENT_NAME": "push",
                "GITHUB_REPOSITORY": run.REPO, "GITHUB_REF": run.REF, "RUNNER_OS": "Linux",
                "RUNNER_ARCH": "X64", "GITHUB_WORKSPACE": str(root), "GITHUB_SHA": head,
                "RUNNER_TEMP": str(runner), "GITHUB_RUN_ID": "123", "GITHUB_RUN_ATTEMPT": "1",
            }
            previous = Path.cwd()
            try:
                os.chdir(root)
                with patch.dict(os.environ, env, clear=True), patch.object(run, "PARENT", parent), patch.object(run, "SOURCE_TREE", source_tree), patch.object(run, "current_public_parent", return_value=parent):
                    _, receipt = run.admit()
                    self.assertEqual(receipt["sourceTree"], source_tree)
                    self.assertEqual(receipt["testedCommit"], head)
                    self.assertEqual(receipt["status"], 0)
                    self.assertEqual(git("status", "--porcelain"), "")
                    (root / "untracked.kt").write_text("synthetic")
                    with self.assertRaises(run.Hold):
                        run.admit()
                    (root / "untracked.kt").unlink()
                    # Even ignored untracked material must not enter this source proof.
                    (root / ".git/info/exclude").write_text("ignored.kt\n")
                    (root / "ignored.kt").write_text("synthetic")
                    with self.assertRaises(run.Hold):
                        run.admit()
                    (root / "ignored.kt").unlink()
                    with patch.object(run, "current_public_parent", return_value="b" * 40):
                        with self.assertRaises(run.Hold):
                            run.admit()
                    (root / "local.properties").write_text("synthetic=false")
                    with self.assertRaises(run.Hold):
                        run.admit()
                    (root / "local.properties").unlink()
                    with patch.object(run, "PARENT", "a" * 40):
                        with self.assertRaises(run.Hold):
                            run.admit()
                    with patch.object(run, "SOURCE_TREE", "b" * 40):
                        with self.assertRaises(run.Hold):
                            run.admit()
                    with patch.dict(os.environ, {"NUVIO_SUPABASE_ANON_KEY": "synthetic"}):
                        with self.assertRaises(run.Hold):
                            run.admit()
            finally:
                os.chdir(previous)


class SterileEnvironmentTests(unittest.TestCase):
    def test_only_positive_tool_paths_and_own_cache_dirs_cross_boundary(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "checkout"
            root.mkdir()
            mirror = root / ".github/gradle/maven-central-mirror.init.gradle"
            mirror.parent.mkdir(parents=True)
            mirror.write_text("public synthetic mirror")
            runner = Path(tmp) / "runner"
            runner.mkdir()
            java = Path(tmp) / "jdk-27.0.1+100000004"
            sdk = Path(tmp) / "sdk"
            for path in (java / "bin/java", java / "bin/javap", sdk / "platforms/android-37.1/android.jar",
                         sdk / "build-tools/36.0.0/aapt2"):
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(b"fixture")
            ambient = {
                "JAVA_HOME": str(java), "ANDROID_HOME": str(sdk), "ANDROID_SDK_ROOT": str(sdk),
                "PATH": "/untrusted", "HOME": "/untrusted", "JAVA_TOOL_OPTIONS": "-Dsecret=not-passed",
                "HTTPS_PROXY": "not-passed", "GRADLE_OPTS": "not-passed", "OTHER": "not-passed",
            }
            previous = Path.cwd()
            try:
                os.chdir(root)
                with patch.dict(os.environ, ambient, clear=True):
                    env, logs = run.sterile_environment(runner)
                for key in ("HTTPS_PROXY", "GRADLE_OPTS", "OTHER"):
                    self.assertNotIn(key, env)
                self.assertEqual(env["PATH"], str(java / "bin") + ":/usr/bin:/bin")
                self.assertEqual(env["JAVA_HOME"], str(java))
                self.assertEqual(env["ANDROID_HOME"], str(sdk))
                self.assertEqual(env["GITHUB_ACTIONS"], "true")
                self.assertNotIn("not-passed", repr(env))
                for key in ("HOME", "GRADLE_USER_HOME", "ANDROID_USER_HOME", "TMPDIR", "NUVIO_PUBLIC_PROJECT_CACHE_DIR"):
                    self.assertEqual(Path(env[key]).parent, runner)
                    self.assertTrue(Path(env[key]).is_dir())
                self.assertIn("-Duser.home=" + env["HOME"], env["JAVA_TOOL_OPTIONS"])
                self.assertTrue((Path(env["GRADLE_USER_HOME"]) / "init.d/maven-central-mirror.init.gradle").is_file())
                self.assertEqual(logs.parent, runner)
                with patch.dict(os.environ, ambient, clear=True):
                    with self.assertRaises(run.Hold):
                        run.sterile_environment(runner)
            finally:
                os.chdir(previous)

    def test_current_parent_public_read_uses_no_ambient_git_credentials(self):
        with tempfile.TemporaryDirectory() as tmp:
            with patch("run.subprocess.check_output", return_value="a" * 40 + "\trefs/heads/main-build-testing\n") as call:
                self.assertEqual(run.current_public_parent(Path(tmp)), "a" * 40)
            args, kwargs = call.call_args
            self.assertIn("https://github.com/" + run.REPO + ".git", args[0])
            self.assertIn("credential.helper=", args[0])
            self.assertEqual(kwargs["env"]["GIT_CONFIG_GLOBAL"], "/dev/null")
            self.assertEqual(kwargs["env"]["GIT_TERMINAL_PROMPT"], "0")
            self.assertNotIn("GITHUB_TOKEN", kwargs["env"])
            with patch("run.subprocess.check_output", return_value="not an exact ref"):
                with self.assertRaises(run.Hold):
                    run.current_public_parent(Path(tmp))


if __name__ == "__main__":
    unittest.main()
