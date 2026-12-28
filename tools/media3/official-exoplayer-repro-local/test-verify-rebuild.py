import hashlib
import pathlib
import tempfile
import unittest
from unittest.mock import patch
import importlib.util

spec = importlib.util.spec_from_file_location("verify_rebuild", pathlib.Path(__file__).with_name("verify-rebuild.py"))
verify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)


class QualificationTests(unittest.TestCase):
    def test_exact_bytes_and_bad_missing_or_symlink_file(self):
        with tempfile.TemporaryDirectory() as root:
            repo = pathlib.Path(root)
            path = repo / verify.GAV_PATH
            path.mkdir(parents=True)
            data = {name: name.encode() for name in verify.EXPECTED}
            expected = {name: hashlib.sha256(body).hexdigest() for name, body in data.items()}
            for name, body in data.items():
                (path / name).write_bytes(body)
            with patch.object(verify, "EXPECTED", expected):
                self.assertTrue(verify.inspect(repo)["exact_match"])
                jar = path / "media3-exoplayer-1.11.1-sources.jar"
                jar.write_bytes(b"changed")
                self.assertFalse(verify.inspect(repo)["exact_match"])
                jar.unlink()
                self.assertFalse(verify.inspect(repo)["exact_match"])
                target = repo / "elsewhere"
                target.write_bytes(data[jar.name])
                jar.symlink_to(target)
                self.assertFalse(verify.inspect(repo)["exact_match"])


if __name__ == "__main__":
    unittest.main()
