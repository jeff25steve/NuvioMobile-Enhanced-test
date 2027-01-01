"""End-to-end driver exercise without an Android device. No synthetic data enters device gates."""
import json
import hashlib
import sys
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from test_benchmark import report
from evidence import CLASS, TEST
import runner


def log(token):
    return f"""INSTRUMENTATION_STATUS: stream=NUVIO_JOURNEY {token} 800 1400
INSTRUMENTATION_RESULT: stream=
Time: 9.73

OK (1 test)

INSTRUMENTATION_CODE: -1"""


class AdbFixture:
    def __init__(self):
        self.apks = {}
        self.installed = {}
        self.turns = []
        self.saver = "0"
        self.effect = 0
        self.root_file = ""
        self.bad_install = False
        self.fail_instrument = False
        self.remote = {}
        self.dirs = set()
        self.removed = []
        self.installs = []
        self.excess_bytes = False
        self.other_package = False

    def __call__(self, *args, **kwargs):
        if args[0] == "push":
            self.apks[args[2]] = runner.digest(args[1])
            return ""
        if args[:2] == ("exec-out", "cat"):
            data = self.remote[args[2]]
            assert kwargs["max_output"] == len(data)
            with kwargs["output_file"].open("xb") as target:
                target.write(data)
            return ""
        assert args[0] == "shell", args
        args = args[1:]
        if args[:2] == ("am", "instrument"):
            self.assert_install()
            assert CLASS in args
            token = args[args.index("androidx.benchmark.output.payload.turn") + 1]
            remote = args[args.index("additionalTestOutputDir") + 1]
            self.turns.append(token)
            info = report(token)
            if token.endswith("-B"):
                metric = info["benchmarks"][0]["metrics"]["timeToFullDisplayMs"]
                value = 600 + self.effect
                metric.update(minimum=value, maximum=value, median=value, runs=[value])
            self.remote[remote + f"/{TEST}-benchmarkData.json"] = json.dumps(info).encode()
            self.remote[remote + "/home.perfetto-trace"] = token.encode()
            if self.fail_instrument:
                raise runner.CommandFailure("adb", (f"INSTRUMENTATION_STATUS: stream=NUVIO_JOURNEY {token} 800 1400\n"
                                                    "private user text must not be copied").encode())
            return log(token)
        if args[:2] == ("pm", "install"):
            assert "-r" in args and "-d" not in args and args[args.index("--user")+1] == "0"
            self.installs.append(args[-1])
            self.installed[TEST if args[-1].endswith("test.apk") else runner.APP] = self.apks[args[-1]]
            return "Success"
        if args[:2] == ("pm", "path"):
            assert args[2:4] == ("--user", "0")
            return f"package:/data/app/{args[-1]}/base.apk"
        if args == ("am", "get-current-user"):
            return "0"
        if args == ("pm", "list", "users"):
            return "Users:\n UserInfo{0:Owner:13} running" + ("\n UserInfo{10:Work:30}" if self.other_package else "")
        if args[:4] == ("pm", "list", "packages", "--user"):
            return f"package:{runner.APP}" if self.other_package and args[-1] == runner.APP else ""
        if args[0] == "sha256sum":
            path = args[1]
            if path in self.apks:
                sha = self.apks[path]
            elif path in self.remote:
                sha = hashlib.sha256(self.remote[path]).hexdigest()
            else:
                sha = "a" * 64 if self.bad_install else self.installed[path.split("/")[-2]]
            return sha + "  " + path
        if args[0] == "stat":
            return str(runner.MAX_TRACE_BYTES + 1 if self.excess_bytes else len(self.remote[args[-1]]))
        if args[0] == "df":
            return "Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/test 999999999 1 999999998 1% /data"
        if args[0] == "find":
            root = args[1]
            if root == runner.MEDIA:
                entries = [d for d in self.dirs if d.startswith(root + "/")]
                if self.root_file:
                    entries.append(root + "/" + self.root_file)
            else:
                entries = [f for f in self.remote if f.startswith(root + "/")]
            return "\n".join(sorted(entries))
        if args[0] == "mkdir":
            self.dirs.add(args[-1])
            return ""
        if args[0] == "rm":
            path = args[-1]
            assert path.startswith("/data/local/tmp/nuvio-") or path.startswith(runner.MEDIA + "/")
            self.removed.append(path)
            self.dirs.discard(path)
            self.remote = {k:v for k,v in self.remote.items() if not k.startswith(path + "/")}
            return ""
        return {"settings get global low_power": self.saver, "dumpsys thermalservice": "Thermal Status: 0",
                "getprop ro.build.version.sdk": "35", "getprop ro.hardware": "qcom",
                "getprop ro.kernel.qemu": "0", "getprop ro.product.cpu.abi": "arm64-v8a",
                "getprop ro.build.fingerprint": "f", "getprop sys.boot_completed": "1"}[" ".join(args)]

    def assert_install(self):
        assert self.installed.keys() == {TEST, runner.APP}


class Driver(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.out = self.root / "experiment"
        self.files = {k: self.root / (k + ".apk") for k in ("A", "B", "test")}
        for k, path in self.files.items():
            path.write_text(k)
        self.phone = AdbFixture()
        self.hashes = {k: runner.digest(p) for k, p in self.files.items()}
        self.phone.installed[runner.APP] = self.hashes["A"]

    def run_capture(self):
        return runner.capture(self.phone, self.files, self.hashes, self.out, seed=819)

    def test_round_trip_and_mutated_trace(self):
        result = self.run_capture()
        self.assertEqual(len(self.phone.turns), 48)
        self.assertEqual(result["status"], "within_bounds")
        self.assertEqual(result, runner.replay(self.out))
        next(self.out.rglob("*.perfetto-trace")).write_bytes(b"edited")
        with self.assertRaises(ValueError):
            runner.replay(self.out)
        with self.assertRaises(FileExistsError):
            self.run_capture()

    def test_real_driver_stops_and_localizes_early_regression(self):
        self.phone.effect = 80
        result = self.run_capture()
        self.assertEqual(len(self.phone.turns), 22)
        self.assertEqual(result["regressions"], ["fullMs"])
        self.assertEqual(result["diagnosticDeltas"]["afterFirstDrawMs"], 80)
        self.assertEqual(result["metrics"]["fullMs"]["traces"]["B"], "01-B/home.perfetto-trace")
        self.assertEqual(result, runner.replay(self.out))
        (self.out / "12-A").mkdir()
        with self.assertRaises(ValueError):
            runner.replay(self.out)

    def test_identical_apps_cannot_be_promoted_on_order_bias(self):
        self.phone.effect = -80
        self.files["B"] = self.files["A"]
        self.hashes["B"] = self.hashes["A"]
        self.assertEqual(self.run_capture()["status"], "calibration_failed")

    def test_reject_environment_and_install_failures_before_instrumentation(self):
        self.phone.saver = "1"
        with self.assertRaises(ValueError):
            self.run_capture()
        self.phone.saver = "0"
        self.phone.bad_install = True
        self.out = self.root / "again"
        with self.assertRaises(ValueError):
            self.run_capture()
        self.assertFalse(self.phone.turns)

    def test_preserve_previous_media_and_reject_swapped_apk(self):
        self.phone.root_file = "previous.trace"
        with self.assertRaisesRegex(ValueError, "media"):
            self.run_capture()
        self.out = self.root / "other"
        self.phone.root_file = ""
        self.files["B"].write_bytes(b"replaced")
        with self.assertRaisesRegex(ValueError, "staged"):
            self.run_capture()
        self.assertFalse(self.phone.turns)
        self.assertFalse(self.phone.installs)

    def test_apk_contract(self):
        for tree in ("base", "candidate"):
            for module in ("androidApp", "baselineProfile"):
                outputs = self.root / tree / module / "build/outputs"
                apk = outputs / "apk/full/benchmarkRelease/example.apk"
                apk.parent.mkdir(parents=True)
                mapping = outputs / "mapping/fullBenchmarkRelease/mapping.txt"
                mapping.parent.mkdir(parents=True)
                mapping.write_text("R8")
                with zipfile.ZipFile(apk, "w") as archive:
                    archive.writestr("lib/arm64-v8a/lib.so", tree)
                    archive.writestr("assets/dexopt/baseline.prof", "profile")
        namespace = 'xmlns:android="http://schemas.android.com/apk/res/android"'
        app = f"""<manifest {namespace} package="{runner.APP}" android:versionCode="3">
            <uses-sdk android:minSdkVersion="24"/>
            <application><profileable android:shell="true"/>
            <meta-data android:name="io.sentry.environment" android:value="benchmark"/>
            <meta-data android:name="io.sentry.auto-init" android:value="false"/></application></manifest>"""
        tester = f"""<manifest {namespace} package="{TEST}">
            <uses-sdk android:minSdkVersion="28"/>
            <instrumentation android:name="androidx.test.runner.AndroidJUnitRunner"
                android:targetPackage="{TEST}"/></manifest>"""
        builds = self.root / "base", self.root / "candidate"
        def inspect(apk):
            return (tester if "baselineProfile" in apk.parts else app).encode()
        with patch.object(runner, "apk_manifest", inspect), patch.object(runner, "command", return_value="Number of signers: 1\nSigner #1 certificate SHA-256 digest: " + "a"*64):
            files, hashes, minimum_api = runner.apks(*builds)
            self.assertEqual(minimum_api, 34)
            self.assertEqual(hashes["B"], runner.digest(files["B"]))
            original_tester = tester
            tester = tester.replace(f'package="{TEST}"', f'package="{TEST}" android:sharedUserId="production"')
            with self.assertRaisesRegex(ValueError, "shared user"):
                runner.apks(*builds)
            tester = original_tester.replace(f'targetPackage="{TEST}"', 'targetPackage="production"')
            with self.assertRaisesRegex(ValueError, "instrumentation"):
                runner.apks(*builds)

    def test_preflight_before_any_install_and_failed_slot_kept(self):
        self.phone.root_file = "previous.trace"
        with self.assertRaisesRegex(ValueError, "media"):
            self.run_capture()
        self.assertFalse(self.phone.installs)
        self.assertFalse(self.phone.removed)
        self.phone.root_file = ""
        self.out = self.root / "failed"
        self.phone.fail_instrument = True
        with self.assertRaises(runner.CommandFailure):
            self.run_capture()
        self.assertTrue(self.phone.turns)
        self.assertTrue(self.phone.remote)
        self.assertFalse(self.phone.removed)
        self.assertTrue((self.out / "failure.json").is_file())
        failure = next(self.out.glob("*/failure.json")).read_text()
        self.assertNotIn("private user text", failure)
        slot = next(self.out.glob("*/failure.json")).parent
        self.assertFalse((slot / "timing.txt").exists())
        self.assertEqual((slot / "timing-failed.txt").read_text(), f"NUVIO_JOURNEY {self.phone.turns[-1]} 800 1400\n")
        self.assertFalse((self.out / "result.json").exists())
        with self.assertRaisesRegex(ValueError, "interrupted"):
            runner.replay(self.out)

    def test_oversized_output_kept_without_transfer(self):
        self.phone.excess_bytes = True
        with self.assertRaisesRegex(ValueError, "size ceiling"):
            self.run_capture()
        self.assertFalse(self.phone.removed)
        self.assertTrue(self.phone.remote)
        self.assertFalse((self.out / "result.json").exists())

    def test_timing_record_independently_reparsed(self):
        self.run_capture()
        path = next(self.out.glob("*/timing.txt"))
        body = path.read_text()
        path.write_text(body.replace("800", "900"))
        with self.assertRaises(ValueError):
            runner.replay(self.out)

    def test_pinned_device_identity_before_mutation(self):
        boot = "01234567-89ab-cdef-0123-456789abcdef"
        state = {"serial": "phone", "boot": boot, "mutated": False}
        def cmd(*args, **kwargs):
            if args == ("adb", "devices", "-l"):
                return "List of devices attached\nphone device transport_id:7"
            assert args[:3] == ("adb", "-t", "7")
            if args[3:] == ("get-serialno",):
                return state["serial"]
            if args[3:] == ("shell", "cat", "/proc/sys/kernel/random/boot_id"):
                return state["boot"]
            if args[3:] == ("shell", "am", "get-current-user"):
                return "0"
            state["mutated"] = True
            return ""
        with patch.object(runner, "command", side_effect=cmd):
            with self.assertRaisesRegex(ValueError, "intended"):
                runner.phone("other")
            phone = runner.phone("phone")
            state["boot"] = "11111111-2222-3333-4444-555555555555"
            with self.assertRaisesRegex(ValueError, "identity"):
                phone("shell", "mkdir", "/data/local/tmp/nuvio-example")
        self.assertFalse(state["mutated"])

    def test_bounded_subprocess_output(self):
        self.assertEqual(runner.command(sys.executable, "-c", "print('ok')", max_output=16), "ok")
        with self.assertRaises(runner.CommandFailure):
            runner.command(sys.executable, "-c", "print('a'*32)", max_output=16)
        dest = self.root / "bounded"
        with self.assertRaises(runner.CommandFailure):
            runner.command(sys.executable, "-c", "print('a'*32)", output_file=dest, max_output=16)
        self.assertLessEqual(dest.stat().st_size, 16)

    def test_signer_and_manifest_guard(self):
        with patch.object(runner, "command", return_value="Number of signers: 2\nSigner #1 certificate SHA-256 digest: " + "a"*64):
            with self.assertRaisesRegex(ValueError, "signer"):
                runner.signer(self.files["A"])
        with patch.object(runner, "command", return_value="Number of signers: 1\nSigner #1 certificate SHA-256 digest: " + "a"*64 +
                          "\nSigner #2 certificate SHA-256 digest: " + "b"*64):
            with self.assertRaisesRegex(ValueError, "signer"):
                runner.signer(self.files["A"])

    def test_other_user_package_prevents_install(self):
        self.phone.other_package = True
        with self.assertRaisesRegex(ValueError, "another user"):
            self.run_capture()
        self.assertFalse(self.phone.installs)
        self.assertFalse(self.phone.removed)

    def test_local_mutation_after_verified_transfer_rejected(self):
        original = runner.observation
        def mutate(root, token, timing):
            file = root / "report.json"
            with file.open("a") as out:
                out.write("\n")
            return original(root, token, timing)
        with patch.object(runner, "observation", side_effect=mutate):
            with self.assertRaisesRegex(ValueError, "verified transfer"):
                self.run_capture()
        self.assertFalse(self.phone.removed)
        self.assertFalse((self.out / "result.json").exists())

    def test_replay_strict_plan_and_directory(self):
        self.run_capture()
        path = self.out / "plan.json"
        original = json.loads(path.read_text())
        for key, value in (("seed", True), ("id", "../foreign"),
                           ("sha256", {"A":"invalid","B":"invalid","test":"invalid"})):
            changed = dict(original, **{key:value})
            path.write_text(json.dumps(changed))
            with self.assertRaisesRegex(ValueError, "invalid capture"):
                runner.replay(self.out)
        changed = dict(original, protocol=dict(original["protocol"], version=2.0))
        path.write_text(json.dumps(changed))
        with self.assertRaisesRegex(ValueError, "legacy capture"):
            runner.replay(self.out)
        path.write_text(json.dumps(original))
        link = self.root / "linked"
        link.symlink_to(self.out, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "linked"):
            runner.replay(link)
        slot = self.out / "01-A"
        moved = self.root / "moved-slot"
        slot.rename(moved)
        slot.symlink_to(moved, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "linked"):
            runner.replay(self.out)

    def test_bounded_strict_record_reader(self):
        path = self.root / "record.json"
        path.write_bytes(b" " * (runner.MAX_RECORD_BYTES + 1))
        with self.assertRaises(ValueError):
            runner.read(path)
        path.write_text('{"value":1e309}')
        with self.assertRaisesRegex(ValueError, "nonfinite"):
            runner.read(path)
        path.write_text('{"value":NaN}')
        with self.assertRaisesRegex(ValueError, "nonfinite"):
            runner.read(path)
        target = self.root / "linked.json"
        target.symlink_to(path)
        with self.assertRaises(ValueError):
            runner.read(target)

    def test_failure_is_never_an_observation(self):
        for text in (log("stale"), log("t") + "\nINSTRUMENTATION_STATUS_CODE: -2",
                     log("t") * 2, log("t").replace("OK (1 test)", "OK (0 tests)")):
            with self.assertRaises(ValueError):
                runner.times(text, "t")


if __name__ == "__main__":
    unittest.main()
