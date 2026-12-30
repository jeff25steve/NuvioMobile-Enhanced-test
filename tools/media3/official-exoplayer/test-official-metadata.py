"""Mutation coverage for the structural dependency oracle (no network)."""
import importlib.util
import pathlib
import unittest
import json
import hashlib
import tempfile
import zipfile
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("metadata", pathlib.Path(__file__).with_name("verify-official-metadata.py"))
metadata = importlib.util.module_from_spec(spec)
spec.loader.exec_module(metadata)


class OfficialMetadataTest(unittest.TestCase):
    def test_only_build_origin_and_artifact_fingerprints_are_excluded(self):
        module = {
            "createdBy": {"gradle": {"version": "9.1.0"}},
            "component": {"group": "androidx.media3", "module": "media3-exoplayer", "version": "1.11.1"},
            "variants": [{"name": "runtime", "attributes": {"usage": "java-runtime"},
                          "dependencies": [{"group": "androidx.media3", "module": "media3-common",
                                            "version": {"requires": "1.11.1"}}],
                          "files": [{"sha256": "official", "size": 1}]}],
        }
        def digest():
            return metadata.module_structure_sha256(json.dumps(module).encode())
        expected = digest()
        module["createdBy"]["gradle"]["version"] = "9.6.1"
        module["variants"][0]["files"] = [{"sha256": "patched", "size": 2}]
        self.assertEqual(expected, digest())
        module["variants"][0]["dependencies"][0]["version"]["requires"] = "1.11.2"
        self.assertNotEqual(expected, digest())
        module["variants"][0]["dependencies"][0]["version"]["requires"] = "1.11.1"
        module["variants"][0]["attributes"]["usage"] = "java-api"
        self.assertNotEqual(expected, digest())

    def test_native_payload_and_dependency_expansion_fail_closed(self):
        module = {"createdBy": {"gradle": {"version": "9.1.0"}},
                  "variants": [{"name": "runtime", "dependencies": [], "files": []}]}
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            gav = root / metadata.GAV
            gav.mkdir(parents=True)
            pom = b"fixture-pom"
            (gav / "media3-exoplayer-1.11.1.pom").write_bytes(pom)
            mod = gav / "media3-exoplayer-1.11.1.module"
            mod.write_text(json.dumps(module))
            aar = gav / "media3-exoplayer-1.11.1.aar"
            def write_aar(native=False):
                with zipfile.ZipFile(aar, "w") as archive:
                    archive.writestr("classes.jar", b"fixture")
                    if native:
                        archive.writestr("jni/arm64-v8a/libextra.so", b"fixture")
            with patch.object(metadata, "POM_SHA256", hashlib.sha256(pom).hexdigest()), \
                 patch.object(metadata, "OFFICIAL_MODULE_STRUCTURE_SHA256", metadata.module_structure_sha256(mod.read_bytes())):
                write_aar()
                self.assertEqual([], metadata.verify_public_metadata(root)["native_entries"])
                write_aar(native=True)
                with self.assertRaises(ValueError):
                    metadata.verify_public_metadata(root)
                write_aar()
                module["variants"][0]["dependencies"].append({"group": "example", "module": "unexpected"})
                mod.write_text(json.dumps(module))
                with self.assertRaises(ValueError):
                    metadata.verify_public_metadata(root)


if __name__ == "__main__":
    unittest.main()
