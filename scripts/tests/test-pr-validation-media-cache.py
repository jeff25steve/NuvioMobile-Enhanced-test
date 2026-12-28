"""Exercise the actual bootstrap with disposable pins and no SDK or network."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import textwrap
import unittest

ROOT = Path(__file__).resolve().parents[2]
BOOT = Path("tools/media3/prepare-patched-ui-for-app-build.sh")
AAR = Path("tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar")


class CacheTests(unittest.TestCase):
    def test_benchmark_reuses_host_public_aar_and_fallback_checks_exact_cache(self):
        workflow = (ROOT / ".github/workflows/android-startup-profile-benchmark.yml").read_text()
        host = (ROOT / ".github/workflows/android-host-regression.yml").read_text()
        self.assertNotIn("\n  patched-media3-ui:", workflow)
        self.assertIn("publish_patched_media3_ui: true", workflow)
        self.assertIn("needs: [preflight, host-tests]", workflow)
        self.assertIn("publish_patched_media3_ui:", host)
        self.assertIn("default: false", host.split("publish_patched_media3_ui:", 1)[1].split("permissions:", 1)[0])
        prepare = host.index("Prepare patched Media3 UI 1.11.1 for the app dependency graph")
        stage = host.index("Stage verified Media3 UI for benchmark cache")
        save = host.index("Save verified Media3 UI")
        gate = host.index("Enforce no new Android host regression failures")
        self.assertLess(prepare, stage)
        self.assertLess(stage, save)
        self.assertLess(save, gate)
        cache_condition = ("success() && inputs.publish_patched_media3_ui && github.event_name == 'push'"
                           " && github.ref == 'refs/heads/main-build-testing'"
                           " && steps.media3-ui-cache.outputs.cache-hit != 'true'"
                           " && steps.media3-ui-cache.outputs.cache-primary-key != ''")
        self.assertIn(cache_condition, host[stage:save])
        self.assertIn(cache_condition, host[save:gate])
        verify_host = host.index("Verify patched Media3 UI AAR for benchmark publication")
        publish = host.index("Upload patched Media3 UI AAR")
        self.assertLess(gate, verify_host)
        self.assertLess(verify_host, publish)
        publication_condition = ("success() && inputs.publish_patched_media3_ui && "
                                 "(github.event_name == 'push' || github.event_name == 'workflow_dispatch')"
                                 " && github.ref == 'refs/heads/main-build-testing'")
        self.assertIn(publication_condition, host[verify_host:publish])
        publish_step = host[publish:].split("\n      - name:", 1)[0]
        self.assertIn(publication_condition, publish_step)
        self.assertNotIn("pull_request", publish_step)
        job = workflow.split("\n  build:", 1)[1].split("\n  bundle:", 1)[0]
        before, after = job.split("id: inspect-ui", 1)
        self.assertIn("actions/cache/restore@v6", before)
        self.assertIn("continue-on-error: true", before)
        self.assertIn('if [[ ! -e "$aar" && ! -L "$aar" ]]; then', before)
        check, setup = after.split("run: |", 1)[1].split("      - name:", 1)
        setup, verify = setup.split("Build and verify fallback patched Media3 UI AAR", 1)
        self.assertEqual(2, setup.count("if: steps.media3-ui-fallback.outputs.required == 'true' && steps.inspect-ui.outputs.verified != 'true'"))
        self.assertIn("gradle/actions/wrapper-validation@v6", setup)
        self.assertIn("if: steps.media3-ui-fallback.outputs.required == 'true'", verify.split("run: sh tools/media3/prepare-patched-ui-for-app-build.sh")[0])
        consumer_verify = verify.split("Verify patched Media3 UI AAR before Gradle resolution", 1)[1].split("      - name:", 1)[0]
        self.assertNotIn("if:", consumer_verify)
        for pin in ("95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab",
                    "6ca522abe745785ef62b6a06793ff1af87399c35"):
            self.assertIn(pin, host[stage:save])
            self.assertIn(pin, host[verify_host:publish])
            self.assertIn(pin, consumer_verify)
        data = b"qualified fixture"
        bootstrap = (ROOT / BOOT).read_text()
        with tempfile.TemporaryDirectory() as tmp:
            cache = Path(tmp) / "media3-ui.aar"
            output = Path(tmp) / "outputs"
            for value, expected in ((None, False), (b"bad", False), (data, True)):
                if value is not None:
                    cache.write_bytes(value)
                output.write_text("")
                probe = textwrap.dedent(check)
                for key, fixture in (
                    ("EXPECTED_UI_SHA256", hashlib.sha256(data).hexdigest()),
                    ("EXPECTED_UI_GIT_BLOB", subprocess.check_output(
                        ["git", "hash-object", "--stdin"], input=data).decode().strip()),
                ):
                    pin = bootstrap.split(key + '="', 1)[1].split('"', 1)[0]
                    self.assertIn(pin, probe)
                    probe = probe.replace(pin, fixture)
                subprocess.run(["bash", "-ec", probe], check=True,
                               env=dict(os.environ, RUNNER_TEMP=tmp, GITHUB_OUTPUT=str(output)))
                self.assertEqual(expected, "verified=true" in output.read_text().splitlines())

    def test_verify_before_install(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / BOOT).parent.mkdir(parents=True)
            out = root / AAR
            out.parent.mkdir(parents=True)
            mirror = Path(".github/gradle/maven-central-mirror.init.gradle")
            (root / mirror).parent.mkdir(parents=True)
            (root / mirror).write_text("fixture")
            source = (ROOT / BOOT).read_text()
            data = b"qualified fixture"
            blob = subprocess.check_output(["git", "hash-object", "--stdin"], input=data).decode().strip()
            cache = root / "cached.aar"
            for contents, expected_blob, valid in [(data, blob, True), (b"bad", blob, False), (data, "wrong", False)]:
                with self.subTest(valid=valid, blob=expected_blob):
                    out.unlink(missing_ok=True)
                    cache.write_bytes(contents)
                    script = source.replace("95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab", hashlib.sha256(data).hexdigest())
                    (root / BOOT).write_text(script.replace("6ca522abe745785ef62b6a06793ff1af87399c35", expected_blob))
                    env = dict(os.environ, GRADLE_USER_HOME=tmp, MEDIA3_UI_CACHE_FILE=str(cache))
                    result = subprocess.run(["sh", str(root / BOOT)], env=env, capture_output=True)
                    if valid:
                        self.assertEqual(0, result.returncode, result.stderr)
                        self.assertEqual(data, out.read_bytes())
                    else:
                        self.assertFalse(out.exists())
                        self.assertIn(b"ignoring invalid cache", result.stderr)


if __name__ == "__main__":
    unittest.main()
