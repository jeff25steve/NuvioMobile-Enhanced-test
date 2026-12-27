#!/usr/bin/env python3
"""Regression tests for APK provenance verification."""

import hashlib
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts" / "ci" / "verify_apk_provenance.py"


class VerifyApkProvenanceTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = pathlib.Path(self.temporary.name)
        self.full = self.root / "full-debug.apk"
        self.store = self.root / "playstore-debug.apk"
        self.full.write_bytes(b"full debug artifact")
        self.store.write_bytes(b"play store artifact")
        self.manifest = self.root / "provenance.json"
        self.write_manifest()

    def artifact(self, variant, path):
        return {
            "variant": variant,
            "file_name": path.name,
            "size_bytes": path.stat().st_size,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
        }

    def write_manifest(self, artifacts=None, **overrides):
        manifest = {
            "schema_version": 1,
            "repository": "jeff25steve/NuvioMobile-Enhanced-test",
            "tested_commit": "a" * 40,
            "artifacts": artifacts if artifacts is not None else [
                self.artifact("full-debug", self.full),
                self.artifact("playstore-debug", self.store),
            ],
        }
        manifest.update(overrides)
        self.manifest.write_text(json.dumps(manifest), encoding="utf-8")

    def verify(self, *specs, uploaded=()):
        command = [sys.executable, str(SCRIPT), "--manifest", str(self.manifest)]
        for spec in specs:
            command.extend(["--apk", spec])
        for digest in uploaded:
            command.extend(["--uploaded-sha256", digest])
        return subprocess.run(command, text=True, capture_output=True)

    def test_verifies_all_apks_against_manifest(self):
        result = self.verify(f"full-debug={self.full}", f"playstore-debug={self.store}")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Verified APK provenance", result.stdout)

    def test_uploaded_bytes_must_match_each_final_variant(self):
        args = [f"full-debug={self.full}", f"playstore-debug={self.store}"]
        full = "full-debug=" + hashlib.sha256(self.full.read_bytes()).hexdigest()
        store = "playstore-debug=" + hashlib.sha256(self.store.read_bytes()).hexdigest()
        self.assertEqual(self.verify(*args, uploaded=[store, full]).returncode, 0)
        for invalid in ([store], [full, full], [full, store, full], ["full-debug=", store],
                        [full, "playstore-debug=" + "0" * 64], ["bad", store]):
            with self.subTest(uploaded=invalid):
                self.assertNotEqual(self.verify(*args, uploaded=invalid).returncode, 0)
        # A later Gradle phase replaces an already uploaded APK, then a new valid
        # manifest is generated from that replacement. File-only checks would pass.
        self.full.write_bytes(b"subsequent build")
        self.write_manifest()
        self.assertNotEqual(self.verify(*args, uploaded=[full, store]).returncode, 0)

    def test_rejects_modified_apk_bytes(self):
        self.full.write_bytes(b"evil debug artifact")
        result = self.verify(f"full-debug={self.full}", f"playstore-debug={self.store}")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("SHA-256 mismatch", result.stderr)

    def test_rejects_size_mismatch(self):
        self.full.write_bytes(b"short")
        result = self.verify(f"full-debug={self.full}", f"playstore-debug={self.store}")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("File size mismatch", result.stderr)

    def test_rejects_file_name_mismatch(self):
        renamed = self.root / "renamed.apk"
        renamed.write_bytes(self.full.read_bytes())
        result = self.verify(f"full-debug={renamed}", f"playstore-debug={self.store}")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("File name mismatch", result.stderr)

    def test_rejects_missing_or_unexpected_variant(self):
        missing = self.verify(f"full-debug={self.full}")
        self.assertNotEqual(missing.returncode, 0)
        self.assertIn("variant mismatch", missing.stderr)
        unexpected = self.verify(f"full-debug={self.full}", f"playstore-debug={self.store}",
                                 f"full-debug={self.full}")
        self.assertNotEqual(unexpected.returncode, 0)

    def test_rejects_duplicate_manifest_variants(self):
        self.write_manifest(artifacts=[
            self.artifact("full-debug", self.full),
            self.artifact("full-debug", self.full),
        ])
        result = self.verify(f"full-debug={self.full}")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Duplicate manifest APK variant", result.stderr)

    def test_rejects_malformed_manifest_and_unsupported_schema(self):
        self.manifest.write_text("{", encoding="utf-8")
        malformed = self.verify(f"full-debug={self.full}")
        self.assertNotEqual(malformed.returncode, 0)
        for schema_version in (2, True, "1"):
            with self.subTest(schema_version=schema_version):
                self.write_manifest(schema_version=schema_version)
                unsupported = self.verify(f"full-debug={self.full}", f"playstore-debug={self.store}")
                self.assertNotEqual(unsupported.returncode, 0)
                self.assertIn("Unsupported", unsupported.stderr)

    def test_rejects_non_string_manifest_variant_without_traceback(self):
        self.write_manifest(artifacts=[{"variant": ["full-debug"]}])
        result = self.verify(f"full-debug={self.full}")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Invalid manifest APK variant", result.stderr)
        self.assertNotIn("Traceback", result.stderr)

    def test_rejects_symlinked_apk(self):
        link = self.root / "linked.apk"
        link.symlink_to(self.full)
        result = self.verify(f"full-debug={link}", f"playstore-debug={self.store}")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("symlink", result.stderr.lower())

    def test_rejects_apk_path_inside_symlinked_parent_directory(self):
        real_directory = self.root / "real-apks"
        real_directory.mkdir()
        real_apk = real_directory / "full-debug.apk"
        real_apk.write_bytes(self.full.read_bytes())
        redirected_directory = self.root / "redirected-apks"
        redirected_directory.symlink_to(real_directory, target_is_directory=True)

        result = self.verify(
            f"full-debug={redirected_directory / real_apk.name}",
            f"playstore-debug={self.store}",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("symlink", result.stderr.lower())

    def test_rejects_symlinked_manifest(self):
        real_manifest = self.root / "real-provenance.json"
        self.manifest.rename(real_manifest)
        self.manifest.symlink_to(real_manifest)

        result = self.verify(f"full-debug={self.full}", f"playstore-debug={self.store}")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("symlink", result.stderr.lower())


if __name__ == "__main__":
    unittest.main(verbosity=2)
