import hashlib
import io
import zipfile
import pathlib
import tempfile
import unittest
from unittest.mock import patch
import importlib.util

spec = importlib.util.spec_from_file_location("verify_rebuild", pathlib.Path(__file__).with_name("verify-publication.py"))
verify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)


def fixtures_with_notices(include_notices=True):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as archive:
        for name in verify.SOURCE_NOTICE_NAMES:
            content = b"/*\n * Copyright\n" + (verify.SOURCE_NOTICE_LINE if include_notices else b" *") + b"\n * Licensed under Apache.\n */\n"
            archive.writestr(name, content)
    files = {name: name.encode() for name in verify.EXPECTED}
    files["media3-exoplayer-1.11.1-sources.jar"] = output.getvalue()
    return files


class QualificationTests(unittest.TestCase):
    def test_manifest_rejects_duplicate_missing_extra_or_blank_rows(self):
        with tempfile.TemporaryDirectory() as root:
            path = pathlib.Path(root) / "manifest"
            lines = [f"{value}  {name}" for name, value in verify.EXPECTED.items()]
            path.write_text("\n".join(lines) + "\n")
            self.assertEqual(verify.EXPECTED, verify.read_expected(path))
            for invalid in [lines[:-1], lines + [lines[0]], lines + ["a" * 64 + "  extra.jar"], lines + [""], [lines[0].upper()] + lines[1:]]:
                path.write_text("\n".join(invalid) + "\n")
                with self.assertRaises(ValueError):
                    verify.read_expected(path)

    def test_exact_bytes_and_bad_missing_or_symlink_file(self):
        with tempfile.TemporaryDirectory() as root:
            repo = pathlib.Path(root)
            path = repo / verify.GAV_PATH
            path.mkdir(parents=True)
            data = fixtures_with_notices()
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


    def test_exact_hashes_without_required_source_notices_fail_closed(self):
        with tempfile.TemporaryDirectory() as root:
            repo = pathlib.Path(root)
            module = repo / verify.GAV_PATH
            module.mkdir(parents=True)
            data = fixtures_with_notices(include_notices=False)
            expected = {name: hashlib.sha256(body).hexdigest() for name, body in data.items()}
            for name, body in data.items():
                (module / name).write_bytes(body)
            with patch.object(verify, "EXPECTED", expected):
                proof = verify.inspect(repo, installed=True)
                self.assertTrue(all(entry["matches"] for entry in proof["files"].values()))
                self.assertFalse(proof["source_notices_match"])
                self.assertFalse(proof["exact_match"])

    def test_exact_atomic_install_never_copies_extras_or_replaces_corrupt_destination(self):
        with tempfile.TemporaryDirectory() as root:
            top = pathlib.Path(root)
            source, destination = top / "source", top / "destination"
            module = source / verify.GAV_PATH
            module.mkdir(parents=True)
            data = fixtures_with_notices()
            expected = {name: hashlib.sha256(body).hexdigest() for name, body in data.items()}
            for name, body in data.items():
                (module / name).write_bytes(body)
            (module / "untrusted.extra").write_bytes(b"not copied")
            with patch.object(verify, "EXPECTED", expected):
                verify.install(source, destination)
                self.assertTrue(verify.inspect(destination)["exact_match"])
                installed = destination / verify.GAV_PATH
                self.assertEqual(set(expected), {p.name for p in installed.iterdir()})
                self.assertTrue(verify.inspect(source)["exact_match"])
                self.assertFalse(verify.inspect(source, installed=True)["exact_match"])
                self.assertTrue(verify.inspect(destination, installed=True)["exact_match"])
                (installed / "extra.jar").write_bytes(b"disallowed installed metadata")
                self.assertFalse(verify.inspect(destination, installed=True)["exact_match"])
                (installed / "extra.jar").unlink()
                link_destination = top / "link-destination"
                link_destination.mkdir()
                (link_destination / "androidx").symlink_to(destination / "androidx", target_is_directory=True)
                self.assertFalse(verify.inspect(link_destination, installed=True)["exact_match"])
                self.assertFalse(verify.inspect(link_destination)["exact_match"])
                root_link = top / "source-link"
                root_link.symlink_to(source, target_is_directory=True)
                self.assertFalse(verify.inspect(root_link)["exact_match"])
                with self.assertRaises(ValueError):
                    verify.install(root_link, top / "rejected-copy")
                with self.assertRaises(ValueError):
                    verify.install(source, link_destination)
                verify.install(source, destination)  # idempotent exact destination
                (installed / next(iter(expected))).write_bytes(b"corrupt")
                with self.assertRaises(ValueError):
                    verify.install(source, destination)
                self.assertFalse(verify.inspect(destination)["exact_match"])
                (module / next(iter(expected))).write_bytes(b"corrupt")
                absent = top / "absent"
                with self.assertRaises(ValueError):
                    verify.install(source, absent)
                self.assertFalse(absent.exists())


if __name__ == "__main__":
    unittest.main()
