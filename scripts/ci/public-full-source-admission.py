#!/usr/bin/env python3
"""Read-only exact protected parent + source-only ABI overlay admission."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess

HEX = re.compile(r"[0-9a-f]{40}\Z")
SHA256 = re.compile(r"[0-9a-f]{64}\Z")
PILOT_PATHS = set((
    '.github/workflows/research-full-public-stock-cache.yml',
    'scripts/ci/download_public_media.py',
    'scripts/ci/full-public-compiler-cache.py',
    'scripts/ci/media_admission.py',
    'scripts/ci/public-full-research-lock.json',
    'scripts/ci/public-gradle-cache-archive.py',
    'scripts/ci/public-full-source-admission.py',
    'scripts/gradle/full-public-compiler-cache.init.gradle',
    'scripts/tests/test-full-public-compiler-cache.py',
    'scripts/ci/stock_invalidation.py',
    'scripts/tests/test_stock_invalidation.py',
))


def require(ok, message):
    if not ok:
        raise ValueError(message)


def git(root, *args):
    return subprocess.check_output(['git', '-C', str(root), *args])


def leaves(root, ref):
    values = {}
    raw = git(root, 'ls-tree', '-r', '-z', ref)
    require(len(raw) < 8 * 1024**2, 'Tracked tree inventory bound')
    for row in raw.split(b'\0'):
        if not row:
            continue
        left, path = row.split(b'\t', 1)
        mode, _, digest = left.decode('ascii').split(' ')
        path = path.decode('utf-8', 'strict')
        require(path not in values and HEX.fullmatch(digest), 'Invalid tracked tree entry')
        values[path] = (mode, digest)
    require(0 < len(values) < 20000, 'Tracked tree size')
    return values


def tree_hash(entries):
    nodes = {}
    for path, leaf in entries.items():
        parts = path.split('/')
        require(all(p not in ('', '.', '..') for p in parts), 'Invalid tree path')
        node = nodes
        for part in parts[:-1]:
            node = node.setdefault(part, {})
            require(isinstance(node, dict), 'Conflicting tree path')
        require(parts[-1] not in node, 'Duplicate tree path')
        node[parts[-1]] = leaf
    def digest(node):
        rows = []
        for name, value in node.items():
            if isinstance(value, dict):
                mode, sha = '40000', digest(value)
                key = name.encode() + b'/'
            else:
                mode, sha = value
                key = name.encode()
            rows.append((key, mode.encode() + b' ' + name.encode() + b'\0' + bytes.fromhex(sha)))
        body = b''.join(row for _, row in sorted(rows))
        return hashlib.sha1(f'tree {len(body)}\0'.encode() + body).hexdigest()
    return digest(nodes)


def validate_overlay(parent, head, lock, read_blob):
    overlay = lock['source_overlay']
    require(type(overlay) is list and len(overlay) == 26, 'Wrong exact prerequisite inventory')
    expected_base_tree = lock['expected_base_tree']
    expected_source_tree = lock['expected_source_only_tree']
    require(HEX.fullmatch(expected_base_tree) and HEX.fullmatch(expected_source_tree)
            and tree_hash(parent) == expected_base_tree, 'Protected source tree differs from reattestation')
    expected = dict(parent)
    paths = set()
    for item in overlay:
        require(set(item) == {'path', 'pre', 'post', 'sha256', 'bytes'}, 'Invalid source overlay receipt')
        path = item['path']
        require(type(path) is str and path not in paths and path not in PILOT_PATHS, 'Duplicate source overlay path')
        paths.add(path)
        pre, post = item['pre'], item['post']
        require(pre is None or (type(pre) is list and len(pre) == 2 and pre[0] == '100644' and HEX.fullmatch(pre[1])), 'Invalid source preimage')
        require(type(post) is list and len(post) == 2 and post[0] == '100644' and HEX.fullmatch(post[1]), 'Invalid source postimage')
        require(parent.get(path) == (None if pre is None else tuple(pre)) and head.get(path) == tuple(post), 'Source prerequisite drift: ' + path)
        require(type(item['bytes']) is int and 0 < item['bytes'] <= 1024**2 and SHA256.fullmatch(item['sha256']), 'Invalid source digest')
        data = read_blob(post[1])
        require(len(data) == item['bytes'] and hashlib.sha256(data).hexdigest() == item['sha256'], 'Source prerequisite bytes drift: ' + path)
        expected[path] = tuple(post)
    require(tree_hash(expected) == expected_source_tree, 'Source-only prerequisite tree mismatch')
    require(all(path not in parent and head.get(path, (None,))[0] == '100644' for path in PILOT_PATHS), 'Research script not an exact new regular entry')
    require({k: v for k, v in head.items() if k not in PILOT_PATHS} == expected, 'Unexpected non-research source change')
    return expected_source_tree


def validate_media_predecessor(parent, media, lock):
    require(tree_hash(media) == lock['media_source_tree'], 'Public media producer tree drift')
    delta = lock['media_source_exact_delta']
    path = delta['path']
    require(path == 'composeApp/src/commonMain/kotlin/com/nuvio/app/features/audiosync/SubtitleAudioAligner.kt', 'Unadmitted public media predecessor delta')
    require(media.get(path) == tuple(delta['pre']) and parent.get(path) == tuple(delta['post']), 'ASR source delta drift')
    require({k for k in set(media) | set(parent) if media.get(k) != parent.get(k)} == {path}, 'Unexpected media/toolchain source delta')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--lock', type=Path, required=True)
    parser.add_argument('--root', type=Path, default=Path.cwd())
    args = parser.parse_args()
    root = args.root.resolve(strict=True)
    require(args.lock.stat().st_size <= 1024**2, 'Source lock bound')
    lock = json.loads(args.lock.read_text())
    base = lock['expected_base']
    require(HEX.fullmatch(base), 'Unresolved or invalid protected parent; HOLD')
    head = git(root, 'rev-parse', 'HEAD').decode().strip()
    parents = [line[7:] for line in git(root, 'cat-file', '-p', head).decode().split('\n\n', 1)[0].splitlines() if line.startswith('parent ')]
    require(parents == [base], 'Research commit is not the sole exact protected child')
    parent = leaves(root, base)
    media_source = lock['head']
    require(HEX.fullmatch(media_source), 'Invalid public media predecessor')
    base_parents = [line[7:] for line in git(root, 'cat-file', '-p', base).decode().split('\n\n', 1)[0].splitlines() if line.startswith('parent ')]
    require(base_parents == [media_source], 'Media producer is not exact sole protected predecessor')
    validate_media_predecessor(parent, leaves(root, media_source), lock)
    checked = leaves(root, head)
    require(tree_hash(checked) == git(root, 'rev-parse', 'HEAD^{tree}').decode().strip(), 'Research tree identity mismatch')
    tree = validate_overlay(parent, checked, lock, lambda oid: git(root, 'cat-file', 'blob', oid))
    require(not git(root, 'status', '--porcelain').strip(), 'Tracked research source changed')
    print('Exact source-only ABI prerequisite admitted: ' + tree)

if __name__ == '__main__':
    main()
