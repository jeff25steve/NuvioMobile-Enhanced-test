#!/usr/bin/env python3
"""Measure and pin actual installed public Android/Rust toolchain content."""
import hashlib
import json
import os
import pathlib
import platform
import shutil
import stat
import subprocess
import sys
import time

MAX_FILES = 400_000
MAX_BYTES = 24 * 1024**3


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest_file(path):
    before = path.stat()
    with path.open('rb') as stream:
        result = hashlib.file_digest(stream, 'sha256').hexdigest()
    after = path.stat()
    require((before.st_dev, before.st_ino, before.st_size, before.st_mtime_ns) ==
            (after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns), 'toolchain file changed while hashing')
    return result, before.st_size


def tree_fingerprint(path):
    root = pathlib.Path(path).resolve(strict=True)
    require(root.is_dir(), 'toolchain root missing')
    start = time.monotonic()
    digest = hashlib.sha256()
    files = links = directories = count = 0
    size = 0

    def record(*parts):
        for part in parts:
            encoded = os.fsencode(str(part))
            digest.update(len(encoded).to_bytes(8, 'big'))
            digest.update(encoded)

    for folder, dirs, names in os.walk(root, followlinks=False):
        dirs.sort(key=os.fsencode)
        names.sort(key=os.fsencode)
        for name in sorted(dirs + names, key=os.fsencode):
            item = pathlib.Path(folder) / name
            relative = item.relative_to(root)
            info = item.lstat()
            count += 1
            require(count <= MAX_FILES, 'toolchain inventory exceeds file limit')
            if stat.S_ISLNK(info.st_mode):
                resolved = item.resolve(strict=True)
                require(resolved.is_relative_to(root), 'toolchain link escapes reviewed root')
                record('link', relative, stat.S_IMODE(info.st_mode), os.readlink(item), resolved.relative_to(root))
                links += 1
            elif stat.S_ISDIR(info.st_mode):
                record('dir', relative, stat.S_IMODE(info.st_mode))
                directories += 1
            elif stat.S_ISREG(info.st_mode):
                sha, length = digest_file(item)
                size += length
                require(size <= MAX_BYTES, 'toolchain inventory exceeds byte limit')
                record('file', relative, stat.S_IMODE(info.st_mode), length, sha)
                files += 1
            else:
                raise ValueError('special toolchain file')
    require(files > 0, 'empty toolchain tree')
    return {'sha256': digest.hexdigest(), 'files': files, 'links': links, 'directories': directories,
            'bytes': size, 'elapsed_s': round(time.monotonic() - start, 3)}


def command(*args, cwd):
    return subprocess.check_output(args, cwd=cwd, text=True, stderr=subprocess.STDOUT).strip()


def main():
    if len(sys.argv) != 3:
        raise SystemExit('usage: fingerprint-toolchain.py NATIVE_WORKSPACE EVIDENCE_JSON')
    start = time.monotonic()
    workspace = pathlib.Path(sys.argv[1]).resolve(strict=True)
    # Scope only reviewed standard CI. Existing task retains its full env/config inputs;
    # reject additional custom compiler/wrapper/target/linker flags rather than
    # declaring this narrow qualification complete for arbitrary user toolchains.
    custom = ('RUSTC', 'RUSTC_WRAPPER', 'RUSTC_WORKSPACE_WRAPPER', 'RUSTFLAGS', 'CARGO_BUILD_RUSTC',
              'CARGO_BUILD_RUSTC_WRAPPER', 'CARGO_BUILD_RUSTC_WORKSPACE_WRAPPER', 'CARGO_BUILD_RUSTFLAGS',
              'CARGO_ENCODED_RUSTFLAGS', 'CARGO_TARGET_DIR', 'CARGO_BUILD_TARGET',
              'CC', 'CXX', 'AR', 'CFLAGS', 'CXXFLAGS', 'CPPFLAGS', 'LIBCLANG_PATH',
              'BINDGEN_EXTRA_CLANG_ARGS', 'RUSTC_BOOTSTRAP')
    prefixes = ('CARGO_BUILD_', 'CARGO_TARGET_', 'CARGO_PROFILE_RELEASE_', 'CARGO_NDK_', 'CFLAGS_', 'CXXFLAGS_',
                'CC_', 'CXX_', 'AR_', 'BINDGEN_')
    require(not any(os.environ.get(name) for name in custom), 'custom compiler/build environment outside research scope')
    require(not any(value for name, value in os.environ.items() if name.startswith(prefixes)),
            'custom target/toolchain flags outside research scope')
    require(platform.system() == 'Linux' and platform.machine() == 'x86_64', 'unsupported research host')
    require(os.environ.get('ImageOS') and os.environ.get('ImageVersion'), 'hosted image identity unavailable')
    ndk = pathlib.Path(os.environ['ANDROID_NDK_HOME']).resolve(strict=True)
    require(ndk == pathlib.Path(os.environ['ANDROID_NDK_ROOT']).resolve(strict=True)
            and 'Pkg.Revision = 28.2.13676358' in (ndk / 'source.properties').read_text().splitlines(),
            'unexpected Android NDK identity')
    cargo_home = pathlib.Path(os.environ.get('CARGO_HOME', pathlib.Path.home() / '.cargo')).resolve(strict=True)
    # Repo and user Cargo/rustup configs already enter the Gradle key. Restrict
    # the canary to absent custom configs rather than reading arbitrary secrets.
    config = [cargo_home / 'config', cargo_home / 'config.toml']
    for directory in (workspace, *workspace.parents):
        config.extend((directory / '.cargo/config', directory / '.cargo/config.toml',
                       directory / 'rust-toolchain', directory / 'rust-toolchain.toml'))
    require(not any(p.exists() or p.is_symlink() for p in config), 'custom Cargo/rustup config outside research scope')
    sysroot = pathlib.Path(command('rustc', '--print', 'sysroot', cwd=workspace)).resolve(strict=True)
    actual_rustc = pathlib.Path(command('rustup', 'which', 'rustc', cwd=workspace)).resolve(strict=True)
    actual_cargo = pathlib.Path(command('rustup', 'which', 'cargo', cwd=workspace)).resolve(strict=True)
    require(actual_rustc.is_relative_to(sysroot) and actual_cargo.is_relative_to(sysroot), 'unexpected Rust toolchain')
    tools = {}
    for name in ('rustup', 'rustc', 'cargo', 'cargo-ndk'):
        expected = cargo_home / 'bin' / name
        resolved = shutil.which(name)
        require(resolved is not None and pathlib.Path(resolved).resolve() == expected.resolve(strict=True),
                'unreviewed Rust executable resolution')
        tools[name] = digest_file(expected)[0]
    require('4.1.2' in command('cargo', 'ndk', '--version', cwd=workspace), 'unexpected cargo-ndk version')
    ndk_tree = tree_fingerprint(ndk)
    rust_tree = tree_fingerprint(sysroot)
    sdk = pathlib.Path(os.environ['ANDROID_HOME'])
    normalized = {
        'ndk_tree': ndk_tree['sha256'], 'rust_tree': rust_tree['sha256'], 'executables': tools,
        'ndk_source_properties': digest_file(ndk / 'source.properties')[0],
        'sdk_android_jar': digest_file(sdk / 'platforms/android-36/android.jar')[0],
        'sdk_build_tools': digest_file(sdk / 'build-tools/36.0.0/source.properties')[0],
        'rustc_version_digest': hashlib.sha256(command('rustc','--version','--verbose',cwd=workspace).encode()).hexdigest(),
        'cargo_version_digest': hashlib.sha256(command('cargo','--version','--verbose',cwd=workspace).encode()).hexdigest(),
        'cargo_ndk_version_digest': hashlib.sha256(command('cargo','ndk','--version',cwd=workspace).encode()).hexdigest(),
        'java_version_digest': hashlib.sha256(command('java','-version',cwd=workspace).encode()).hexdigest(),
        'host': {'system': platform.system(), 'arch': platform.machine(), 'image_os': os.environ['ImageOS'],
                 'image_version': os.environ['ImageVersion'], 'os_release': digest_file(pathlib.Path('/etc/os-release'))[0],
                 'glibc_version_digest': hashlib.sha256(command('ldd','--version',cwd=workspace).encode()).hexdigest()},
    }
    combined = hashlib.sha256(json.dumps(normalized, sort_keys=True, separators=(',', ':')).encode()).hexdigest()
    result = {'combined_sha256': combined, 'identity': normalized, 'ndk': ndk_tree, 'rust_sysroot': rust_tree,
              'total_elapsed_s': round(time.monotonic() - start, 3)}
    pathlib.Path(sys.argv[2]).write_text(json.dumps(result, indent=2) + '\n')
    print(json.dumps(result, sort_keys=True))


if __name__ == '__main__':
    try:
        main()
    except (ValueError, KeyError, OSError, subprocess.SubprocessError) as error:
        raise SystemExit('FAIL: ' + str(error))
