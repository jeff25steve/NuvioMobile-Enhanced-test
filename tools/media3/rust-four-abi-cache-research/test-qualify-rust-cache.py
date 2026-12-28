#!/usr/bin/env python3
import hashlib
import importlib.util
import io
import pathlib
import tarfile
import tempfile
import unittest

root = pathlib.Path(__file__).parent

def module(name, filename):
    spec = importlib.util.spec_from_file_location(name, root / filename)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod

v = module('verifier', 'verify-native-cache.py')
f = module('fingerprint', 'fingerprint-toolchain.py')


def archive(files):
    stream = io.BytesIO()
    with tarfile.open(fileobj=stream, mode='w:gz') as tar:
        for path, body, kind in files:
            item = tarfile.TarInfo(path)
            item.type = kind
            item.mode = 0o644
            item.size = len(body)
            if kind == tarfile.SYMTYPE:
                item.linkname = 'target'
            tar.addfile(item, io.BytesIO(body))
    stream.seek(0)
    return stream


class NativeArchiveTest(unittest.TestCase):
    def setUp(self):
        self.payload = {name: name.encode() for name in v.EXPECTED}
        self.inventory = {name: {'size_bytes': len(body), 'sha256': hashlib.sha256(body).hexdigest()}
                          for name, body in self.payload.items()}
        self.entries = [('METADATA', b'origin', tarfile.REGTYPE)] + [
            ('tree-jniLibs/' + name, body, tarfile.REGTYPE) for name, body in self.payload.items()]

    def test_exact_four_fresh_payloads_admitted(self):
        self.assertEqual(v.archive_guard(archive(self.entries), self.inventory)['members'], 5)

    def test_extra_duplicate_traversal_and_link_rejected(self):
        for bad in [
            ('tree-jniLibs/extra.jar', b'not allowed', tarfile.REGTYPE),
            ('tree-jniLibs/../x.so', b'x', tarfile.REGTYPE),
            ('tree-jniLibs/linked.so', b'', tarfile.SYMTYPE),
            self.entries[1],
        ]:
            with self.subTest(path=bad[0]), self.assertRaises(ValueError):
                v.archive_guard(archive(self.entries + [bad]), self.inventory)

    def test_changed_or_missing_abi_rejected(self):
        name, body, kind = self.entries[1]
        for entries in (self.entries[1:], self.entries[:-1], [self.entries[0], (name, body+b'x', kind), *self.entries[2:]]):
            with self.subTest(length=len(entries)), self.assertRaises(ValueError):
                v.archive_guard(archive(entries), self.inventory)

    def test_gradle_task_key_and_status(self):
        key = 'a' * 32
        log = (f"Build cache key for task '{v.TASK}' is {key}\n"
               f"Stored cache entry for task '{v.TASK}' with cache key {key}\n"
               f"> Task {v.TASK}\n")
        self.assertEqual(v.task_key(log), {key})
        self.assertEqual(v.task_key(log, stored=True), {key})
        self.assertEqual(v.status(log), 'EXECUTED')
        self.assertEqual(v.status(log + f"> Task {v.TASK} FROM-CACHE\n"), 'FROM-CACHE')


class ToolchainFingerprintTest(unittest.TestCase):
    def test_relocation_same_content_and_mode_link_change(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for name in ('a', 'b'):
                directory = root / name
                directory.mkdir()
                (directory / 'compiler').write_bytes(b'reviewed bytes')
                (directory / 'alias').symlink_to('compiler')
            a, b = root / 'a', root / 'b'
            initial = f.tree_fingerprint(a)['sha256']
            self.assertEqual(initial, f.tree_fingerprint(b)['sha256'])
            (b / 'compiler').write_bytes(b'changed bytes')
            self.assertNotEqual(initial, f.tree_fingerprint(b)['sha256'])
            (b / 'compiler').write_bytes(b'reviewed bytes')
            (b / 'compiler').chmod(0o755)
            self.assertNotEqual(initial, f.tree_fingerprint(b)['sha256'])

    def test_external_toolchain_link_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / 'outside').write_bytes(b'outside')
            inner = root / 'tree'
            inner.mkdir()
            (inner / 'link').symlink_to('../outside')
            with self.assertRaises(ValueError):
                f.tree_fingerprint(inner)


if __name__ == '__main__':
    unittest.main()
