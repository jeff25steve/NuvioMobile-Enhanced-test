#!/usr/bin/env python3
"""Fail-closed contracts for compiler-only reflection surface qualification."""
import importlib.util
import pathlib
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("proof", pathlib.Path(__file__).with_name("qualify-compile-reflect-surface.py"))
proof = importlib.util.module_from_spec(spec)
spec.loader.exec_module(proof)


class Tests(unittest.TestCase):
    def row(self, name, sha="a"*64, size=1):
        return {"name": name, "sha256": sha, "bytes": size, "kind": "file"}

    def test_only_exact_reflect_input_removed_preserving_order(self):
        reflect = self.row(proof.REFLECT_NAME, proof.REFLECT_SHA, 3808541)
        ordinary = [self.row("foo.jar"), self.row("bar.jar", "b"*64)]
        baseline = [ordinary[0], reflect, ordinary[1]]
        self.assertTrue(proof.exact_compile_cut(baseline, ordinary))
        self.assertFalse(proof.exact_compile_cut(baseline, ordinary[::-1]))
        self.assertFalse(proof.exact_compile_cut(baseline, ordinary + [self.row("added.jar")]))
        self.assertFalse(proof.exact_compile_cut(ordinary, ordinary))
        self.assertFalse(proof.exact_compile_cut([ordinary[0], self.row(proof.REFLECT_NAME)], [ordinary[0]]))
        self.assertFalse(proof.exact_compile_cut([reflect, reflect], []))

    def test_runtime_requires_exact_unchanged_artifact_identity_and_reflect(self):
        reflect = {"coordinate": proof.REFLECT_COORD, "sha256": proof.REFLECT_SHA, "bytes": 3808541}
        other = {"coordinate": "example:artifact:1", "sha256": "a"*64, "bytes": 1}
        self.assertTrue(proof.exact_runtime([reflect, other], [reflect, other]))
        self.assertFalse(proof.exact_runtime([reflect, other], [other]))
        self.assertFalse(proof.exact_runtime([other], [other]))
        self.assertFalse(proof.exact_runtime([reflect, other], [reflect, dict(other, sha256="b"*64)]))

    def test_complete_payload_hashes_profiles_and_compression_and_rejects_duplicate(self):
        with tempfile.TemporaryDirectory() as d:
            p = pathlib.Path(d) / "probe.apk"
            def write(profile=b"prof", method=zipfile.ZIP_STORED, duplicate=False):
                with zipfile.ZipFile(p, "w") as z:
                    z.writestr("classes.dex", b"dex")
                    z.writestr("AndroidManifest.xml", b"manifest")
                    z.writestr("resources.arsc", b"table")
                    z.writestr("assets/dexopt/baseline.prof", profile, compress_type=method)
                    z.writestr("assets/dexopt/baseline.profm", b"meta")
                    if duplicate:
                        z.writestr("classes.dex", b"second")
            write()
            first = proof.payload_identity(p)
            write(profile=b"changed")
            self.assertNotEqual(first, proof.payload_identity(p))
            write(method=zipfile.ZIP_DEFLATED)
            self.assertNotEqual(first, proof.payload_identity(p))
            write(duplicate=True)
            with self.assertRaises(proof.TrialError):
                proof.payload_identity(p)


if __name__ == "__main__":
    unittest.main()
