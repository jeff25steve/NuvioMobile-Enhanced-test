#!/usr/bin/env python3
"""Verify only attribution bytes changed in the independently rebuilt publication."""
import copy
import hashlib
import io
import json
import pathlib
import stat
import sys
import zipfile

GAV = pathlib.Path('androidx/media3/media3-exoplayer/1.11.1')
PREFIX = 'media3-exoplayer-1.11.1.'
AAR, POM, MODULE = (PREFIX + x for x in ('aar', 'pom', 'module'))
SOURCES = 'media3-exoplayer-1.11.1-sources.jar'
PRIOR = {
    AAR: 'da399ad3d6fc3ea51f456aba9537807e27732c6ab69778e81d065ad52176b7c5',
    POM: 'f540fd426f3ed2cf58792fad094052876817d764f88b2a072e530105dfe9d797',
    MODULE: '627f98ceeb16c89ecc520944e95f5edd8ac380d5665dcf239de9aa4335486a7d',
    SOURCES: 'f32a371fa15ed7f22436af7c8d934d680567b571492b09e834c44ad7e680a4de',
}
NOTICE = b' * Modified by Nuvio: adapted progressive retry-position correction (AndroidX 9cd61d99).\n'
SOURCE_FILES = {
    'androidx/media3/exoplayer/source/ProgressiveMediaPeriod.java': b'2016',
    'androidx/media3/exoplayer/source/ProgressiveMediaExtractor.java': b'2020',
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def read_publication(repository):
    module = pathlib.Path(repository) / GAV
    return {name: (module / name).read_bytes() for name in PRIOR}


def zip_entries(body):
    with zipfile.ZipFile(io.BytesIO(body)) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)), 'duplicate sources JAR entry')
        for entry in archive.infolist():
            kind = stat.S_IFMT(entry.external_attr >> 16)
            require(kind in (0, stat.S_IFREG, stat.S_IFDIR), 'unexpected special source entry')
        metadata = {entry.filename: (
            entry.date_time, entry.compress_type, entry.flag_bits,
            entry.create_system, entry.create_version, entry.extract_version,
            entry.reserved, entry.volume, entry.internal_attr, entry.external_attr,
            entry.extra, entry.comment) for entry in archive.infolist()}
        sizes = {entry.filename: (entry.CRC, entry.file_size, entry.compress_size) for entry in archive.infolist()}
        return {name: archive.read(name) for name in names}, metadata, sizes, archive.comment


def unique_object(items):
    result = {}
    for key, value in items:
        require(key not in result, 'duplicate module metadata key')
        result[key] = value
    return result


def descriptor(module):
    variants = [v for v in module['variants'] if v['name'] == 'releaseVariantReleaseSourcePublication']
    require(len(variants) == 1, 'expected exactly one sources variant')
    files = variants[0]['files']
    require(len(files) == 1 and files[0]['name'] == SOURCES and files[0]['url'] == SOURCES,
            'unexpected source descriptor')
    return files[0]


def fingerprints(body):
    return {'size': len(body), **{algorithm: hashlib.new(algorithm, body).hexdigest()
                                 for algorithm in ('sha512', 'sha256', 'sha1', 'md5')}}


def verify(old, new):
    require(set(old) == set(new) == set(PRIOR), 'publication inventory changed')
    require(old[AAR] == new[AAR], 'runtime AAR changed')
    require(old[POM] == new[POM], 'POM changed')
    before, before_meta, before_sizes, before_comment = zip_entries(old[SOURCES])
    after, after_meta, after_sizes, after_comment = zip_entries(new[SOURCES])
    require(list(before) == list(after), 'source JAR inventory or order changed')
    require(before_meta == after_meta and before_comment == after_comment, 'source JAR metadata changed')
    require(set(SOURCE_FILES) <= before.keys(), 'modified source missing')
    changed = {name for name in before if before[name] != after[name]}
    require(changed == set(SOURCE_FILES), 'not exactly the two modified source entries')
    require(all(before_sizes[name] == after_sizes[name] for name in before if name not in changed), 'unchanged entry size/CRC changed')
    for name, year in SOURCE_FILES.items():
        header = b'/*\n * Copyright (C) ' + year + b' The Android Open Source Project\n *\n'
        require(before[name].startswith(header), 'source header preimage changed: ' + name)
        expected = header[:-3] + NOTICE + before[name][len(header):]
        require(after[name] == expected, 'not exactly one attribution line replacement: ' + name)
        require(after[name].count(b'\n') == before[name].count(b'\n'), 'source line count changed')
    old_module = json.loads(old[MODULE], object_pairs_hook=unique_object)
    new_module = json.loads(new[MODULE], object_pairs_hook=unique_object)
    expected_module = copy.deepcopy(old_module)
    old_source_descriptor = descriptor(expected_module)
    old_fingerprints = fingerprints(old[SOURCES])
    require(all(old_source_descriptor.get(k) == v for k, v in old_fingerprints.items()),
            'qualified source metadata mismatch')
    old_source_descriptor.update(fingerprints(new[SOURCES]))
    require(new_module == expected_module, 'metadata changed beyond the source JAR fingerprints')
    return {
        'exact_attribution_only': True,
        'source_entries': len(before),
        'source_archive_order_metadata_and_unchanged_entry_crc_sizes_identical': True,
        'changed_source_entries': sorted(changed),
        'other_source_entries_byte_identical': len(before) - len(changed),
        'runtime_aar_sha256': sha(new[AAR]),
        'pom_sha256': sha(new[POM]),
        'module_only_source_fingerprints_changed': True,
        'files': {name: {'previous_sha256': sha(old[name]), 'new_sha256': sha(new[name]),
                         'size_bytes': len(new[name])} for name in PRIOR},
    }


def main():
    if len(sys.argv) != 4:
        raise SystemExit('usage: verify-attribution.py QUALIFIED_REPOSITORY REBUILT_REPOSITORY NEW_EVIDENCE_DIRECTORY')
    old, new = read_publication(sys.argv[1]), read_publication(sys.argv[2])
    require(all(sha(old[name]) == digest for name, digest in PRIOR.items()), 'prior exact publication mismatch')
    result = verify(old, new)
    root = pathlib.Path(sys.argv[3])
    target = root / 'candidate' / 'repository' / GAV
    target.mkdir(parents=True, exist_ok=False)
    for name, body in new.items():
        (target / name).write_bytes(body)
        require(sha((target / name).read_bytes()) == result['files'][name]['new_sha256'], 'copied candidate mismatch')
    (root / 'attribution-only.json').write_text(json.dumps(result, indent=2) + '\n')
    print('PASS: identical AAR/POM and all source entries except two exact attribution lines; module source fingerprints only.')
    print(json.dumps(result, sort_keys=True))


if __name__ == '__main__':
    try:
        main()
    except (ValueError, KeyError, TypeError, OSError, zipfile.BadZipFile) as error:
        raise SystemExit('FAIL: ' + str(error))
