import importlib.util
import io
import json
import pathlib
import unittest
import zipfile

spec = importlib.util.spec_from_file_location('verifier', pathlib.Path(__file__).with_name('verify-attribution.py'))
v = importlib.util.module_from_spec(spec)
spec.loader.exec_module(v)


def jar(entries):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, 'w') as archive:
        for name, body in entries.items():
            archive.writestr(zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0)), body)
    return buf.getvalue()


def metadata(sources):
    return {'variants': [
        {'name': 'releaseVariantReleaseRuntimePublication', 'dependencies': [{'group': 'example', 'module': 'unchanged'}],
         'files': [{'name': v.AAR, 'url': v.AAR}]},
        {'name': 'releaseVariantReleaseSourcePublication', 'files': [{'name': v.SOURCES, 'url': v.SOURCES, **v.fingerprints(sources)}]},
    ]}


class AttributionOracleTest(unittest.TestCase):
    def setUp(self):
        self.entries = {name: b'/*\n * Copyright (C) ' + year + b' The Android Open Source Project\n *\n * Licensed under Apache.\n */\nclass Example {}\n'
                        for name, year in v.SOURCE_FILES.items()}
        self.entries['other.java'] = b'unchanged'
        old_sources = jar(self.entries)
        self.old = {v.AAR: b'runtime', v.POM: b'pom', v.SOURCES: old_sources,
                    v.MODULE: json.dumps(metadata(old_sources)).encode()}
        self.new_entries = {name: body.replace(b'\n *\n', b'\n' + v.NOTICE, 1) if name in v.SOURCE_FILES else body
                            for name, body in self.entries.items()}
        self.new = self.with_sources(self.new_entries)

    def with_sources(self, entries):
        source = jar(entries)
        return {**self.old, v.SOURCES: source, v.MODULE: json.dumps(metadata(source)).encode()}

    def test_exact_notice_only(self):
        self.assertTrue(v.verify(self.old, self.new)['exact_attribution_only'])

    def test_runtime_and_pom_unchanged(self):
        for name in (v.AAR, v.POM):
            with self.subTest(name=name), self.assertRaises(ValueError):
                v.verify(self.old, {**self.new, name: b'changed'})

    def test_missing_notice_extra_line_or_unrelated_source_rejected(self):
        name = next(iter(v.SOURCE_FILES))
        for entries in ({**self.new_entries, name: self.entries[name]},
                        {**self.new_entries, name: self.new_entries[name] + b'\n'},
                        {**self.new_entries, 'other.java': b'changed'},
                        {**self.new_entries, 'extra.java': b'added'}):
            with self.subTest(entries=len(entries)), self.assertRaises(ValueError):
                v.verify(self.old, self.with_sources(entries))

    def test_dependency_or_forged_source_fingerprint_rejected(self):
        for change in ('dependency', 'fingerprint'):
            module = json.loads(self.new[v.MODULE])
            if change == 'dependency':
                module['variants'][0]['dependencies'][0]['module'] = 'changed'
            else:
                module['variants'][1]['files'][0]['sha256'] = '0' * 64
            with self.subTest(change=change), self.assertRaises(ValueError):
                v.verify(self.old, {**self.new, v.MODULE: json.dumps(module).encode()})

    def test_source_entry_order_change_rejected(self):
        with self.assertRaises(ValueError):
            v.verify(self.old, self.with_sources(dict(reversed(list(self.new_entries.items())))))

    def test_source_entry_metadata_change_rejected(self):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, 'w') as archive:
            for name, body in self.new_entries.items():
                entry = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                if name == 'other.java':
                    entry.external_attr = 0o777 << 16
                archive.writestr(entry, body)
        changed = buf.getvalue()
        with self.assertRaises(ValueError):
            v.verify(self.old, {**self.new, v.SOURCES: changed, v.MODULE: json.dumps(metadata(changed)).encode()})

    def test_duplicate_module_key_rejected(self):
        bad = self.new[v.MODULE].replace(b'{"variants":', b'{"variants": [], "variants":', 1)
        with self.assertRaises(ValueError):
            v.verify(self.old, {**self.new, v.MODULE: bad})


if __name__ == '__main__':
    unittest.main()
