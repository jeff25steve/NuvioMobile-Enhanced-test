#!/usr/bin/env python3
"""Regression tests for the Android APK provenance sidecar generator."""

import hashlib
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts" / "ci" / "apk_provenance.py"


class ApkProvenanceTests(unittest.TestCase):
    def run_generator(self, root, *apk_args, wrapper_checksum="b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b", env_overrides=None):
        output = root / "provenance.json"
        wrapper = root / "gradle-wrapper.properties"
        wrapper.write_text(
            "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.9.4-bin.zip\n"
            f"distributionSha256Sum={wrapper_checksum}\n",
            encoding="utf-8",
        )
        env = os.environ.copy()
        env.update({
            "GITHUB_REPOSITORY": "jeff25steve/NuvioMobile-Enhanced-test",
            "GITHUB_WORKFLOW": "PR Full Debug Build",
            "GITHUB_EVENT_NAME": "pull_request",
            "GITHUB_REF": "refs/pull/401/merge",
            "GITHUB_SHA": "c" * 40,
            "GITHUB_RUN_ID": "505999",
            "GITHUB_RUN_ATTEMPT": "2",
            "PR_NUMBER": "401",
            "PR_HEAD_SHA": "a" * 40,
            "PR_BASE_SHA": "b" * 40,
            "NUVIO_TEST_SECRET": "must-not-appear-in-provenance",
        })
        if env_overrides:
            env.update(env_overrides)
        command = [
            sys.executable, str(SCRIPT), "--output", str(output),
            "--wrapper-properties", str(wrapper),
        ]
        for label, path in apk_args:
            command.extend(["--apk", f"{label}={path}"])
        return subprocess.run(command, cwd=ROOT, env=env, text=True, capture_output=True), output

    def test_manifest_binds_each_apk_digest_to_pr_and_exact_build_context(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = pathlib.Path(temporary)
            full = root / "full-debug.apk"
            store = root / "playstore-debug.apk"
            full.write_bytes(b"full debug apk bytes")
            store.write_bytes(b"play store apk bytes")

            result, output = self.run_generator(
                root, ("full-debug", full), ("playstore-debug", store)
            )

            self.assertEqual(result.returncode, 0, result.stderr)
            serialized = output.read_text(encoding="utf-8")
            manifest = json.loads(serialized)
            self.assertEqual(manifest["schema_version"], 1)
            self.assertEqual(manifest["repository"], "jeff25steve/NuvioMobile-Enhanced-test")
            self.assertEqual(manifest["pull_request"]["number"], 401)
            self.assertEqual(manifest["pull_request"]["head_sha"], "a" * 40)
            self.assertEqual(manifest["pull_request"]["base_sha"], "b" * 40)
            self.assertEqual(manifest["tested_commit"], "c" * 40)
            self.assertEqual(manifest["gradle"]["version"], "9.9.4")
            self.assertEqual(
                manifest["gradle"]["distribution_sha256"],
                "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b",
            )
            artifacts = {item["variant"]: item for item in manifest["artifacts"]}
            self.assertEqual(
                artifacts["full-debug"]["sha256"],
                hashlib.sha256(full.read_bytes()).hexdigest(),
            )
            self.assertEqual(artifacts["full-debug"]["size_bytes"], full.stat().st_size)
            self.assertEqual(
                artifacts["playstore-debug"]["sha256"],
                hashlib.sha256(store.read_bytes()).hexdigest(),
            )
            self.assertNotIn("must-not-appear-in-provenance", serialized)
            self.assertNotIn("NUVIO_TEST_SECRET", serialized)

    def test_manifest_generation_fails_closed_when_no_apk_is_supplied(self):
        with tempfile.TemporaryDirectory() as temporary:
            result, output = self.run_generator(pathlib.Path(temporary))
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(output.exists())

    def test_manifest_generation_rejects_empty_apk(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = pathlib.Path(temporary)
            empty = root / "empty.apk"
            empty.touch()
            result, output = self.run_generator(root, ("full-debug", empty))
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(output.exists())

    def test_manifest_generation_rejects_invalid_wrapper_checksum(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = pathlib.Path(temporary)
            apk = root / "full-debug.apk"
            apk.write_bytes(b"apk")
            result, output = self.run_generator(root, ("full-debug", apk), wrapper_checksum="not-a-sha256")
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(output.exists())

    def test_manifest_generation_rejects_duplicate_variants(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = pathlib.Path(temporary)
            apk = root / "full-debug.apk"
            apk.write_bytes(b"apk")
            result, output = self.run_generator(
                root, ("full-debug", apk), ("full-debug", apk)
            )
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(output.exists())

    def test_manifest_generation_rejects_malformed_commit_identity(self):
        invalid_identities = (
            {"GITHUB_SHA": "not-a-commit"},
            {"PR_HEAD_SHA": "short"},
            {"PR_BASE_SHA": ""},
        )
        for override in invalid_identities:
            with self.subTest(override=override), tempfile.TemporaryDirectory() as temporary:
                root = pathlib.Path(temporary)
                apk = root / "full-debug.apk"
                apk.write_bytes(b"apk")
                result, output = self.run_generator(
                    root, ("full-debug", apk), env_overrides=override
                )
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse(output.exists())

    def test_manifest_generation_rejects_non_numeric_workflow_run_id(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = pathlib.Path(temporary)
            apk = root / "full-debug.apk"
            apk.write_bytes(b"apk")
            result, output = self.run_generator(
                root, ("full-debug", apk), env_overrides={"GITHUB_RUN_ID": "run-id"}
            )
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(output.exists())


if __name__ == "__main__":
    unittest.main(verbosity=2)
