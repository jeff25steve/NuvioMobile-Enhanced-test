"""Admission contract for the not-yet-wired composite preparation action."""
import pathlib
import subprocess
import os
import hashlib
import tempfile
import unittest
import yaml

ROOT = pathlib.Path(__file__).resolve().parents[3]
ACTION = ROOT / ".github/actions/prepare-official-exoplayer/action.yml"
PREPARE = ROOT / "tools/media3/prepare-patched-exoplayer-for-app-build.sh"


class PreparationContract(unittest.TestCase):
    def test_exact_cache_restore_and_trusted_save(self):
        action = yaml.safe_load(ACTION.read_text())
        self.assertEqual("false", action["inputs"]["publish_cache"]["default"])
        self.assertEqual("composite", action["runs"]["using"])
        steps = action["runs"]["steps"]
        restore = next(s for s in steps if s.get("id") == "cache")
        inspect = next(s for s in steps if s.get("id") == "inspect")
        prepare = next(s for s in steps if s["name"] == "Prepare and verify")
        stage = next(s for s in steps if s.get("id") == "stage")
        save = next(s for s in steps if s.get("uses") == "actions/cache/save@v6")
        self.assertEqual("false", action["inputs"]["setup_source_toolchain"]["default"])
        self.assertIn('python3 "$verify" --check "$repo"', inspect["run"])
        self.assertIn('python3 "$verify" --check "$CACHE_REPO"', inspect["run"])
        for step in (s for s in steps if s.get("uses") in ("gradle/actions/wrapper-validation@v6", "actions/setup-java@v6")):
            self.assertIn("inputs.setup_source_toolchain == 'true'", step["if"])
            self.assertIn("steps.inspect.outputs.source_required == 'true'", step["if"])
        self.assertEqual("actions/cache/restore@v6", restore["uses"])
        self.assertNotIn("restore-keys", restore["with"])
        self.assertEqual("actions/cache/save@v6", save["uses"])
        self.assertEqual(restore["with"]["path"], save["with"]["path"])
        self.assertIn("steps.cache.outputs.cache-primary-key", save["with"]["key"])
        for step in (stage, save):
            for predicate in ("github.event_name == 'push'", "github.ref == 'refs/heads/main-build-testing'",
                              "inputs.publish_cache == 'true'"):
                self.assertIn(predicate, step["if"])
        self.assertIn("steps.stage.outputs.ready == 'true'", save["if"])
        self.assertIn(" --verify-only", prepare["run"])
        for step in (inspect, prepare, stage):
            subprocess.run(["bash", "-n"], input=step["run"], text=True, check=True)

    def test_transport_local_cache_checks_are_distinct(self):
        script = PREPARE.read_text()
        self.assertIn('python3 "$verify" --check "$2"\n    exec python3 "$verify" --install "$2" "$output_repo"', script)
        self.assertIn('exec python3 "$verify" --check "$output_repo"', script)
        self.assertIn('if python3 "$verify" --check "$MEDIA3_EXOPLAYER_CACHE_DIR"; then', script)
        self.assertNotIn('--check-source "$MEDIA3_EXOPLAYER_CACHE_DIR"', script)
        subprocess.run(["bash", "-n", str(PREPARE)], check=True)

    def test_source_mirror_is_invocation_local_and_no_duplicate_hooks(self):
        helper = ROOT / "tools/media3/official-exoplayer/source-mirror.sh"
        script = PREPARE.read_text()
        self.assertIn('source "$repo_root/tools/media3/official-exoplayer/source-mirror.sh"', script)
        self.assertEqual(2, script.count('./gradlew "${SOURCE_MIRROR_ARGS[@]}" :lib-exoplayer:'))
        self.assertNotIn('install -m 0644 "$mirror"', script)
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            mirror, gradle = root / "mirror.gradle", root / "gradle"
            mirror.write_text("// exact fixture\\n")
            def verify(expected):
                subprocess.run([
                    "bash", "-eu", "-c",
                    'source "$1"; official_source_mirror_args "$2" "$3"; '
                    '[[ "${#SOURCE_MIRROR_ARGS[@]}" == "$4" ]]; '
                    'if [[ "$4" == 2 ]]; then '
                    '[[ "${SOURCE_MIRROR_ARGS[0]}" == --init-script && "${SOURCE_MIRROR_ARGS[1]}" == "$2" ]]; fi',
                    "fixture", str(helper), str(mirror), str(gradle), str(expected),
                ], check=True)
            verify(2)
            self.assertFalse(gradle.exists())
            init_dir = gradle / "init.d"
            init_dir.mkdir(parents=True)
            other = init_dir / "existing.gradle"
            other.write_text("// different hook\\n")
            verify(2)
            self.assertEqual("// different hook\\n", other.read_text())
            other.write_bytes(mirror.read_bytes())
            verify(0)
            self.assertEqual(["existing.gradle"], sorted(p.name for p in init_dir.iterdir()))
            self.assertEqual(mirror.read_bytes(), other.read_bytes())
            other.unlink()
            root_hook = gradle / "init.gradle"
            root_hook.write_bytes(mirror.read_bytes())
            verify(0)
            self.assertEqual([], list(init_dir.iterdir()))

    def test_exact_canonical_production_patch_migration(self):
        for name, expected in (
            ("0031-exoplayer-progressive-retry-position.patch",
             "458776b312dac55bc825e5c97b6f5fa187738ab065405a46e0fe301eeae00654"),
            ("0032-exoplayer-modification-notices.patch",
             "a567ef8409206758c3140191e894086a9c8d10424b6cb8266e95c0fda466b89b"),
        ):
            production = ROOT / "tools/media3/official-exoplayer" / name
            historical = ROOT / "tools/media3/official-exoplayer-attribution-research" / name
            self.assertEqual(expected, hashlib.sha256(production.read_bytes()).hexdigest())
            self.assertEqual(expected, hashlib.sha256(historical.read_bytes()).hexdigest())
            self.assertEqual(production.read_bytes(), historical.read_bytes())

    def test_cold_source_refuses_credential_inputs_without_logging_values(self):
        script = PREPARE.read_text()
        names = ("RELEASE_PROPERTIES_BASE64", "RELEASE_KEYSTORE_BASE64", "LOCAL_PROPERTIES_BASE64",
                 "NUVIO_LOCAL_PROPERTIES_BASE64", "NUVIO_RELEASE_KEYSTORE_BASE64")
        for marker in ("Refusing official ExoPlayer source execution",
                       "unset GH_TOKEN GITHUB_TOKEN ACTIONS_RUNTIME_TOKEN",
                       "GIT_CONFIG_GLOBAL=/dev/null"):
            self.assertLess(script.index(marker), script.index('git -C "$temp_root" clone --filter=blob:none'))
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            env = dict(os.environ)
            for name in names:
                env.pop(name, None)
            for name in names:
                with self.subTest(name=name):
                    fake = "fixture-value-never-print-" + name
                    proc = subprocess.run(
                        ["bash", str(PREPARE), "--qualify-source", str(root / name)],
                        env=dict(env, **{name: fake}), text=True, capture_output=True,
                    )
                    self.assertNotEqual(0, proc.returncode)
                    self.assertIn("credential input present: " + name, proc.stderr)
                    self.assertNotIn(fake, proc.stdout + proc.stderr)

            # Empty CI inputs are harmless. Reach a fake wrong-JDK sentinel
            # (not Git/network), with all credential names removed.
            bin_dir = root / "bin"
            bin_dir.mkdir()
            java = bin_dir / "java"
            java.write_text("""#!/bin/bash
set -eu
[[ ! -v RELEASE_PROPERTIES_BASE64 && ! -v RELEASE_KEYSTORE_BASE64 && ! -v LOCAL_PROPERTIES_BASE64 ]]
touch "$JAVA_SENTINEL"
echo 'openjdk version "17.0.0"' >&2
""")
            java.chmod(0o755)
            sentinel = root / "reached-java"
            clean = dict(env, **{name: "" for name in names})
            clean.update(PATH=str(bin_dir) + os.pathsep + env["PATH"], JAVA_SENTINEL=str(sentinel))
            proc = subprocess.run(["bash", str(PREPARE), "--qualify-source", str(root / "empty")],
                                  env=clean, text=True, capture_output=True)
            self.assertNotEqual(0, proc.returncode)
            self.assertNotIn("credential input present:", proc.stderr)
            self.assertTrue(sentinel.exists())


if __name__ == "__main__":
    unittest.main()
