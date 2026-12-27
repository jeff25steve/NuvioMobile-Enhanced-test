import importlib.util
import tempfile
import unittest
import zipfile
from pathlib import Path

spec = importlib.util.spec_from_file_location("trial", Path(__file__).with_name("qualify-cold-jvm.py"))
trial = importlib.util.module_from_spec(spec)
spec.loader.exec_module(trial)


class Qualification(unittest.TestCase):
    def test_only_threshold_changes(self):
        normal, scaled = trial.command(False, "-Dprobe=1"), trial.command(True, "-Dprobe=1")
        self.assertEqual(normal, [arg.removesuffix(" " + trial.FLAG) for arg in scaled])
        self.assertEqual(2, sum(arg.endswith(trial.FLAG) for arg in scaled))
        for arg in ("--no-daemon", "--no-build-cache", ":composeApp:clean", ":androidApp:clean",
                    ":androidApp:assemblePlaystoreBenchmarkRelease", "-Pkotlin.daemon.useFallbackStrategy=false"):
            self.assertIn(arg, normal)

    def test_aot_is_kotlin_only_and_replay_is_mandatory(self):
        cache = Path("/isolated/training.aot")
        normal, replay = trial.command(False, "-Dprobe=1"), trial.command(False, "-Dprobe=1", cache)
        self.assertEqual(normal[:-1], replay[:-1])
        self.assertTrue(replay[-1].startswith("-Pkotlin.daemon.jvmargs="))
        self.assertIn("-XX:AOTMode=on", replay[-1])
        self.assertIn(f"-XX:AOTCache={cache}", replay[-1])
        self.assertNotIn("-XX:AOTMode=auto", replay[-1])
        with self.assertRaises(ValueError):
            trial.command(True, "-Dprobe=1", cache)

    def test_training_is_isolated_and_replay_belongs_to_kotlin(self):
        cache = Path("/isolated/training.aot")
        normal = trial.command(False, "-Dprobe=1")
        record = trial.training_command(normal, cache.with_suffix(".config"))
        self.assertEqual(normal[:-1], record[:-1])
        self.assertTrue(record[-1].endswith(" -XX:AOTMode=record -XX:AOTConfiguration=/isolated/training.config"))
        flags = [b"-XX:AOTMode=on", b"-XX:AOTCache=/isolated/training.aot"]
        trial.check_jvm(flags, trial.KOTLIN, False, cache)
        trial.check_jvm([], trial.R8, False, cache)
        for args, role in (([], trial.KOTLIN), (flags, trial.R8),
                           (flags[:1] + [b"-XX:AOTCache=other"], trial.KOTLIN)):
            with self.assertRaises(ValueError):
                trial.check_jvm(args, role, False, cache)

    def test_require_linked_archive(self):
        for log in ("", "Using AOT-linked classes: false", "Opened AOT cache"):
            with self.assertRaises(ValueError):
                trial.check_replay(log)
        trial.check_replay("[info][aot] Using AOT-linked classes: true (static archive: has aot-linked classes)")

    def test_thread_names_and_ticks(self):
        for name in ("C1 Comp..hread0", "C2 CompilerThread0", "a ) name"):
            row = f"78 ({name}) S " + "0 " * 10 + "32 9 " + "0 " * 6 + "456 0"
            self.assertEqual((name, 41, 456), trial.stat_fields(row))

    def test_cpu_uses_phase_delta_not_jvm_lifetime(self):
        points = [(100, 305, 125), (500, 385, 135), (1500, 545, 155)]
        self.assertEqual((160, 20), trial.delta(points, 500, 1500))
        for samples in ([], points[:1], [(500, 1, 0), (1500, 0, 0)]):
            with self.assertRaises(ValueError):
                trial.delta(samples, 500, 1500)

    def test_cached_missing_and_repeated_events_rejected(self):
        event = "COLD_JVM :composeApp:compileAndroidMain 100 200 EXECUTED\n"
        self.assertEqual((100, 200), trial.interval(event, trial.KOTLIN))
        for bad in ("", event + event, event.replace("EXECUTED", "CACHED"), event.replace("200", "50")):
            with self.assertRaises(ValueError):
                trial.interval(bad, trial.KOTLIN)

    def test_all_output_names_and_bytes_matter(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp)
            out = path / "composeApp/build/classes/kotlin/android/main"
            out.mkdir(parents=True)
            file = out / "A.class"
            file.write_bytes(b"before")
            original = trial.classes(path)
            file.write_bytes(b"after")
            self.assertNotEqual(original, trial.classes(path))
            file.write_bytes(b"before")
            file.rename(out / "B.class")
            self.assertNotEqual(original, trial.classes(path))
            activity = (path / "androidApp/build/intermediates/built_in_kotlinc/playstoreBenchmarkRelease"
                        / "compilePlaystoreBenchmarkReleaseKotlin/classes/Activity.class")
            activity.parent.mkdir(parents=True)
            activity.write_bytes(b"old")
            before = trial.classes(path)
            activity.write_bytes(b"new")
            self.assertNotEqual(before, trial.classes(path))
            apk = path / "app.apk"
            def payload(value):
                with zipfile.ZipFile(apk, "w") as archive:
                    archive.writestr("classes.dex", b"dex")
                    archive.writestr("assets/sentry-debug-meta.properties", value)
                return trial.payload(apk)
            self.assertNotEqual(payload(b"x"), payload(b"y"))


if __name__ == "__main__":
    unittest.main()
