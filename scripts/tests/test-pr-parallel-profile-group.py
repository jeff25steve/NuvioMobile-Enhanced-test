#!/usr/bin/env python3
"""Exercise split profile signing/identity admission without Android builds."""
import base64
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import textwrap
import unittest

ROOT = Path(os.environ.get("NUVIO_REPO_ROOT", Path(__file__).resolve().parents[2]))
HELPER = ROOT / "scripts/ci/verify-pr-apk-signing-group.py"
WORKFLOW = ROOT / ".github/workflows/pr-full-debug-build.yml"
CERT = "a" * 64
DEBUG_APP_ID = "com.nuviodebug.com"
PROFILE_APP_ID = "com.nuvio.media.benchmark"
TEST_ID = "com.nuvio.android.baselineprofile"


class SplitProfileSigningTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        sdk = self.root / "sdk"
        signer = sdk / "build-tools/36.0.0/apksigner"
        analyzer = sdk / "cmdline-tools/latest/bin/apkanalyzer"
        for p in (signer, analyzer):
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text("""#!/usr/bin/env python3
import json,sys,pathlib
d=json.loads(pathlib.Path(sys.argv[-1]).read_text())
if not d.get("valid",True):sys.exit(1)
if pathlib.Path(sys.argv[0]).name=="apksigner":
 print("Number of signers:",d.get("signers",1))
 print("Signer #1 certificate SHA-256 digest:",d["cert"])
elif sys.argv[2]=="application-id":
 print(d["app"])
else:
 print('<manifest package="'+d["app"]+'" xmlns:android="http://schemas.android.com/apk/res/android"><instrumentation android:targetPackage="'+d.get("target","wrong")+'"/></manifest>')
""")
            p.chmod(0o700)
        self.env = dict(os.environ, ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk),
                        PATH=f"{analyzer.parent}:{os.environ['PATH']}", RUN_FULL="true", RUN_PLAYSTORE="true")

    def add(self, flavor, variant, kind, cert=CERT, app=None, target=TEST_ID, **extra):
        module = "androidApp" if kind == "app" else "baselineProfile"
        path = self.root / module / "build/outputs/apk" / flavor / variant / f"{module}-{flavor}-{variant}.apk"
        path.parent.mkdir(parents=True, exist_ok=True)
        if app is None:
            app = (DEBUG_APP_ID if variant == "debug" else PROFILE_APP_ID) if kind == "app" else TEST_ID
        path.write_text(json.dumps(dict(cert=cert, app=app, target=target, **extra)))
        return path

    def debug(self):
        self.add("full","debug","app")
        return self.add("playstore","debug","app")

    def profile(self):
        for flavor in ("full","playstore"):
            self.add(flavor,"nonMinifiedRelease","app")
            self.add(flavor,"nonMinifiedRelease","test")
            self.add(flavor,"benchmarkRelease","test")
        return self.root / "baselineProfile/build/outputs/apk/playstore/benchmarkRelease/baselineProfile-playstore-benchmarkRelease.apk"

    def invoke(self, group, **overrides):
        return subprocess.run([sys.executable,str(HELPER),group],cwd=self.root,env=dict(self.env,**overrides),
                              capture_output=True,text=True,timeout=10)

    def test_debug_group_requires_same_certificate_and_exact_application_id(self):
        store=self.debug()
        result=self.invoke("debug")
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertIn("count=2",result.stdout)
        self.add("playstore","debug","app",cert="b"*64)
        self.assertNotEqual(self.invoke("debug").returncode,0)
        self.add("playstore","debug","app",app=PROFILE_APP_ID)
        self.assertNotEqual(self.invoke("debug").returncode,0)
        store.unlink()
        self.assertEqual(self.invoke("debug",RUN_PLAYSTORE="false").returncode,0)

    def test_profile_group_checks_both_capture_pairs_and_benchmark_tests(self):
        self.profile()
        result=self.invoke("profile")
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertIn("count=6",result.stdout)
        self.add("full","benchmarkRelease","app")
        self.assertEqual(self.invoke("profile").returncode,0)
        self.add("full","benchmarkRelease","app",cert="b"*64)
        self.assertNotEqual(self.invoke("profile").returncode,0)

    def test_profile_group_rejects_bad_target_id_missing_or_unsigned_artifact(self):
        test=self.profile()
        for attrs in (dict(target=PROFILE_APP_ID),dict(app=DEBUG_APP_ID),dict(valid=False),dict(signers=2),dict(cert="b"*64)):
            self.add("playstore","benchmarkRelease","test",**attrs)
            self.assertNotEqual(self.invoke("profile").returncode,0,attrs)
        test.unlink()
        self.assertNotEqual(self.invoke("profile").returncode,0)

    def test_nested_or_symlink_apk_entries_do_not_escape_group_verification(self):
        self.profile()
        capture = self.root / "androidApp/build/outputs/apk/full/nonMinifiedRelease"
        nested = capture / "baselineProfiles"
        nested.mkdir()
        (nested / "profile.dm").write_bytes(b"expected non-APK")
        self.assertEqual(self.invoke("profile").returncode, 0)
        extra = nested / "unexpected.apk"
        extra.write_text(json.dumps(dict(cert=CERT, app=PROFILE_APP_ID)))
        self.assertNotEqual(self.invoke("profile").returncode, 0)
        extra.unlink()
        (capture / "linked-directory").symlink_to(nested, target_is_directory=True)
        self.assertNotEqual(self.invoke("profile").returncode, 0)

    def test_public_discovery_digest_is_exact_and_never_transports_private_values(self):
        text = WORKFLOW.read_text()
        plan = text.split("      - name: Resolve shared public runtime discovery for split APK groups", 1)[1]
        plan = textwrap.dedent(plan.split("        run: |\n", 1)[1].split("\n  # The startup contract", 1)[0])
        full = text.split("\n  full-debug-build:", 1)[1].split("\n  split-profile-build:", 1)[0]
        store = text.split("\n  split-profile-build:", 1)[1].split("\n  required-apk-verdict:", 1)[0]
        scripts = [
            textwrap.dedent(lane.split("      - name: Prepare runtime properties", 1)[1]
                            .split("        run: |\n", 1)[1].split("\n      - name:", 1)[0])
            for lane in (full, store)
        ]
        self.assertEqual(scripts[0].rstrip(), scripts[1].rstrip())
        fake = self.root / "curl"
        fake.write_text('#!/bin/sh\nprintf "%s" "$MOCK_DISCOVERY"\n')
        fake.chmod(0o700)
        env = dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}",
                   MOCK_DISCOVERY=json.dumps({"backend_url":"https://example.invalid","publishable_key":"PUBLIC_SENTINEL"}),
                   GITHUB_OUTPUT=str(self.root / "plan-output"),
                   LOCAL_PROPERTIES_BASE64=base64.b64encode(b"TMDB_API_KEY=PRIVATE_SENTINEL\n").decode(),
                   SPLIT_PROFILES="true")
        result = subprocess.run(["bash", "-c", plan], cwd=self.root, env=env, capture_output=True, text=True, timeout=5)
        self.assertEqual(result.returncode, 0, result.stderr)
        output = (self.root / "plan-output").read_text()
        expect = hashlib.sha256(json.dumps(["https://example.invalid","PUBLIC_SENTINEL"], separators=(",",":")).encode()).hexdigest()
        self.assertEqual(output, "digest=" + expect + "\n")
        self.assertNotIn("SENTINEL", output + result.stdout + result.stderr)
        env["PUBLIC_DISCOVERY_DIGEST"] = expect
        actual_properties = []
        for index, script in enumerate(scripts):
            folder = self.root / f"lane{index}"
            folder.mkdir()
            result = subprocess.run(["bash", "-c", script], cwd=folder, env=env, capture_output=True, text=True, timeout=5)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertNotIn("SENTINEL", result.stdout + result.stderr)
            properties = (folder/"local.properties").read_text()
            self.assertIn("PRIVATE_SENTINEL", properties)
            self.assertIn("NUVIO_SUPABASE_ANON_KEY=PUBLIC_SENTINEL", properties)
            actual_properties.append(properties)
            result = subprocess.run(["bash", "-c", script], cwd=folder, env=dict(env, MOCK_DISCOVERY=json.dumps(
                {"backend_url":"https://example.invalid","publishable_key":"CHANGED_SENTINEL"})),
                capture_output=True, text=True, timeout=5)
            self.assertNotEqual(result.returncode, 0)
            self.assertNotIn("SENTINEL", result.stdout + result.stderr)
        self.assertEqual(actual_properties[0], actual_properties[1])

    def test_workflow_separates_signing_groups_not_distributions(self):
        text=WORKFLOW.read_text()
        self.assertEqual(text.count("name: Build fullDebug APK\n"),1)
        full=text.split("\n  full-debug-build:",1)[1].split("\n  split-profile-build:",1)[0]
        profile=text.split("\n  split-profile-build:",1)[1].split("\n  required-apk-verdict:",1)[0]
        self.assertIn("Prime four-ABI Rust cache (not APK validation)",full)
        self.assertIn(":androidApp:assembleFullDebug",full)
        self.assertIn(":androidApp:assemblePlaystoreDebug",full)
        self.assertIn("needs.plan.outputs.split_profiles != 'true'",full)
        self.assertIn("needs.plan.outputs.split_profiles == 'true'",profile)
        self.assertNotIn(":androidApp:assembleFullDebug",profile)
        self.assertNotIn(":androidApp:assemblePlaystoreDebug",profile)
        for marker in (":baselineProfile:assembleFullBenchmarkRelease",":baselineProfile:assemblePlaystoreBenchmarkRelease",
                       ":androidApp:assembleFullNonMinifiedRelease",":androidApp:assemblePlaystoreNonMinifiedRelease"):
            self.assertIn(marker,profile)
        self.assertIn("cache-read-only: true",profile)
        self.assertIn("name: macrobenchmark-instrumentation-apks",profile)
        self.assertNotIn("actions/download-artifact",profile)
        self.assertIn("verify-pr-apk-signing-group.py debug",full)
        self.assertIn("verify-pr-apk-signing-group.py profile",profile)
        self.assertIn("needs: [plan, full-debug-build, split-profile-build]",text)
        self.assertIn("Resolve shared public runtime discovery for split APK groups",text)
        for name in ("Build Full Macrobenchmark instrumentation APK",
                     "Build Full profile-capture APK pair",
                     "Build Play Store Macrobenchmark instrumentation APK",
                     "Build Play Store profile-capture APK pair",
                     "Upload Macrobenchmark instrumentation APKs"):
            block = full.split("      - name: " + name + "\n", 1)[1]
            self.assertIn("needs.plan.outputs.split_profiles != 'true'", block.splitlines()[0])
        self.assertLess(full.index("Verify split debug group application IDs and common signer"),
                        full.index("Upload split Full debug APK"))
        self.assertLess(full.index("Verify split debug group application IDs and common signer"),
                        full.index("Upload split Play Store debug APK"))
        self.assertLess(profile.index("Verify split profile group application IDs"),
                        profile.index("Upload Macrobenchmark instrumentation APKs"))
        self.assertIn("steps.upload-split-full.outputs.artifact-digest || steps.upload-full.outputs.artifact-digest", full)
        self.assertIn("steps.upload-split-playstore.outputs.artifact-digest || steps.upload-playstore.outputs.artifact-digest", full)
        plan = text.split("      - name: Resolve shared public runtime discovery for split APK groups",1)[1].split("\n  # The startup contract",1)[0]
        self.assertNotIn("secrets.",plan)
        self.assertIn("printf 'digest=%s",plan)

if __name__=="__main__":
    unittest.main()
