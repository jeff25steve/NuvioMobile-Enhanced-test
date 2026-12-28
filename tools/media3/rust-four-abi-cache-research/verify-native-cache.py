#!/usr/bin/env python3
"""Prove only the exact public four-ABI buildRust outputs can enter a local cache."""
import hashlib
import io
import json
import pathlib
import re
import shutil
import stat
import subprocess
import sys
import tarfile

ABIS = {
    'arm64-v8a': ('ELF64', 'AArch64', 16384),
    'armeabi-v7a': ('ELF32', 'ARM', 4096),
    'x86': ('ELF32', 'Intel 80386', 4096),
    'x86_64': ('ELF64', 'Advanced Micro Devices X86-64', 16384),
}
LIB = 'libaiostreams_native.so'
TASK = ':androidApp:buildRust'
EXPECTED = {f'{abi}/{LIB}' for abi in ABIS}
JNI = {'JNI_OnLoad', *{f'Java_com_nuvio_app_features_player_aiostreams_Thumbnails_{x}'
                       for x in ('open', 'want', 'prepare', 'close')}}
MAX_MEMBER = 64 * 1024 * 1024
MAX_ARCHIVE = 256 * 1024 * 1024


def require(condition, message):
    if not condition:
        raise ValueError(message)


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def llvm(llvm_readelf, *args):
    return subprocess.check_output([str(llvm_readelf), *map(str, args)], text=True, stderr=subprocess.STDOUT)


def output_inventory(directory, llvm_readelf):
    require(directory.is_dir() and not directory.is_symlink(), 'invalid native output root')
    regular = set()
    for path in directory.rglob('*'):
        require(not path.is_symlink(), 'linked native output')
        relative = path.relative_to(directory).as_posix()
        if path.is_dir():
            require(relative in ABIS, 'unexpected native output directory')
        else:
            require(path.is_file() and relative in EXPECTED, 'unexpected native output file/type')
            regular.add(relative)
    require(regular == EXPECTED, 'expected exactly four ABI libraries')
    data = {}
    for abi, (elf_class, machine, alignment) in ABIS.items():
        relative = f'{abi}/{LIB}'
        path = directory / relative
        require(0 < path.stat().st_size <= MAX_MEMBER, 'unexpected native library size')
        header = llvm(llvm_readelf, '-h', '-lW', path)
        require(re.search(r'^\s*Class:\s*' + re.escape(elf_class) + r'\s*$', header, re.M), 'ELF class mismatch')
        require(re.search(r'^\s*Machine:\s*' + re.escape(machine) + r'\s*$', header, re.M), 'ELF machine mismatch')
        require(re.search(r'^\s*Type:\s*DYN\b', header, re.M), 'ELF not a shared object')
        require(re.search(r'^\s*Data:.*little endian', header, re.M), 'unexpected ELF endianness')
        loads = [line.split() for line in header.splitlines() if re.match(r'^\s*LOAD\s', line)]
        require(loads, 'no PT_LOAD segments')
        alignments = []
        for fields in loads:
            offset, virtual, align = int(fields[1], 16), int(fields[2], 16), int(fields[-1], 16)
            require(align >= alignment and (offset - virtual) % align == 0,
                    'PT_LOAD alignment/congruence mismatch')
            alignments.append(align)
        dynamic = llvm(llvm_readelf, '-dW', path)
        symbols = llvm(llvm_readelf, '--dyn-syms', '--wide', path)
        defined = {line.split()[-1].split('@')[0] for line in symbols.splitlines()
                   if re.search(r'\b(?:GLOBAL|WEAK)\b', line) and not re.search(r'\bUND\b', line) and line.split()}
        require(JNI <= defined, 'JNI public entrypoint missing')
        data[relative] = {'sha256': sha(path), 'size_bytes': path.stat().st_size,
                          'class': elf_class, 'machine': machine, 'min_load_alignment': min(alignments),
                          'needed': re.findall(r'\(NEEDED\).*\[([^\]]+)\]', dynamic),
                          'soname': re.findall(r'\(SONAME\).*\[([^\]]+)\]', dynamic),
                          'jni': sorted(JNI), 'dynamic_symbol_count': len(defined)}
    return data


def archive_guard(stream, inventory):
    seen = set()
    payloads = set()
    metadata = 0
    expanded = 0
    with tarfile.open(fileobj=stream, mode='r:gz') as archive:
        for member in archive:
            require(len(seen) < 20, 'too many native cache entries')
            path = pathlib.PurePosixPath(member.name)
            require(member.name not in seen and not path.is_absolute() and '..' not in path.parts
                    and '\\' not in member.name and path.parts and str(path) == member.name.rstrip('/'),
                    'unsafe/duplicate native cache path')
            seen.add(member.name)
            require(member.isdir() or member.isfile(), 'special native cache entry')
            require(0 <= member.size <= MAX_MEMBER, 'native cache entry too large')
            expanded += member.size
            require(expanded <= MAX_ARCHIVE, 'native cache expanded size limit')
            if member.name == 'METADATA':
                require(member.isfile() and member.size <= 64 * 1024 and not member.mode & 0o111,
                        'invalid Gradle origin metadata')
                metadata += 1
                continue
            require(path.parts[0] == 'tree-jniLibs', 'unexpected native output property')
            relative = pathlib.PurePosixPath(*path.parts[1:]).as_posix()
            if member.isdir():
                require(relative == '.' or relative in ABIS, 'unexpected native cache folder')
                continue
            require(relative in EXPECTED and relative not in payloads, 'unexpected native cache file')
            require(member.size == inventory[relative]['size_bytes'], 'native cache size mismatch')
            with archive.extractfile(member) as data:
                require(hashlib.file_digest(data, 'sha256').hexdigest() == inventory[relative]['sha256'],
                        'native cache bytes differ from fresh output')
            payloads.add(relative)
    require(metadata == 1 and payloads == EXPECTED, 'incomplete exact native cache')
    return {'members': len(seen), 'expanded_bytes': expanded}


def task_key(log, stored=False):
    pattern = (r"Stored cache entry for task ':androidApp:buildRust' with cache key ([0-9a-f]{32,64})" if stored
               else r"Build cache key for task ':androidApp:buildRust' is ([0-9a-f]{32,64})")
    return set(re.findall(pattern, log))


def status(log):
    matches = re.findall(r'^> Task :androidApp:buildRust(?: (FROM-CACHE|UP-TO-DATE|NO-SOURCE|SKIPPED|FAILED))?\s*$', log, re.M)
    return next((s for s in reversed(matches) if s), 'EXECUTED' if matches else 'MISSING')


def admit(output, readelf, producer_log, producer_cache, consumer_cache, evidence):
    inventory = output_inventory(output, readelf)
    log = producer_log.read_text(errors='replace')
    require(status(log) == 'EXECUTED', 'producer Rust task not fresh')
    keys = task_key(log)
    require(len(keys) == 1 and task_key(log, stored=True) == keys, 'exact producer Gradle cache key not stored')
    key = next(iter(keys))
    entry = producer_cache / key
    require(entry.is_file() and not entry.is_symlink() and entry.stat().st_size <= MAX_ARCHIVE, 'invalid producer cache entry')
    with entry.open('rb') as data:
        summary = archive_guard(data, inventory)
    consumer_cache.mkdir(exist_ok=False)
    shutil.copyfile(entry, consumer_cache / key)
    require(sha(entry) == sha(consumer_cache / key), 'copied native cache archive changed')
    result = {'key': key, 'archive_sha256': sha(entry), 'archive_bytes': entry.stat().st_size,
              'archive': summary, 'libraries': inventory}
    evidence.write_text(json.dumps(result, indent=2) + '\n')
    print('PASS: exact single buildRust task archive and four fresh public libraries admitted locally')


def compare(admitted_path, output, readelf, consumer_log, consumer_cache, evidence):
    admitted = json.loads(admitted_path.read_text())
    actual = output_inventory(output, readelf)
    log = consumer_log.read_text(errors='replace')
    outcome = status(log)
    require(outcome in ('EXECUTED','FROM-CACHE'), 'native consumer did not execute or restore')
    require(actual == admitted['libraries'], 'relocated native library bytes/ELF metadata differ')
    entry = consumer_cache / admitted['key']
    require(sha(entry) == admitted['archive_sha256'], 'admitted native cache archive changed')
    keys = {p.name for p in consumer_cache.iterdir() if re.fullmatch(r'[0-9a-f]{32,64}', p.name)}
    require(keys == {admitted['key']}, 'consumer wrote unexpected cache entry')
    cached = re.findall(r'^> Task (\S+) FROM-CACHE\s*$', log, re.M)
    require(set(cached) <= {TASK}, 'non-Rust task restored from build cache')
    if outcome == 'FROM-CACHE':
        require(task_key(log) == {admitted['key']}, 'cache hit without exact recomputed key')
    evidence.write_text(json.dumps({'status': outcome, 'keys': sorted(task_key(log)), 'libraries': actual}, indent=2) + '\n')
    require(outcome == 'FROM-CACHE', 'no exact Gradle cache hit; safe fresh execution, hypothesis rejected')
    print('PASS: exact relocated Gradle buildRust key hit and raw output equality')


def oracle(consumer_path, output, readelf, oracle_log, evidence):
    consumer = json.loads(consumer_path.read_text())
    actual = output_inventory(output, readelf)
    require(status(oracle_log.read_text(errors='replace')) == 'EXECUTED', 'direct native oracle did not freshly execute')
    require(actual == consumer['libraries'], 'fresh independent raw four-ABI output differs')
    evidence.write_text(json.dumps({'exact_four_abi_reproducibility': True, 'libraries': actual}, indent=2) + '\n')
    print('PASS: same qualified toolchain, independently rebuilt exact four public native libraries')


def main():
    mode, *args = sys.argv[1:]
    {'admit': admit, 'compare': compare, 'oracle': oracle}[mode](*map(pathlib.Path,args))


if __name__ == '__main__':
    try:
        main()
    except (ValueError, KeyError, OSError, tarfile.TarError, subprocess.SubprocessError) as error:
        raise SystemExit('FAIL: ' + str(error))
