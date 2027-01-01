#!/usr/bin/env bash
set -Eeuo pipefail
[[ $# -eq 4 ]] || { echo "Usage: collector SOURCE DESTINATION MARKER FLAVOR" >&2; exit 2; }
command -v python3 >/dev/null 2>&1 || { echo "python3 is required to validate Macrobenchmark JSON reports." >&2; exit 1; }
validator="$(dirname "$(realpath "$0")")/validate-android-macrobenchmark-json.py"
[[ -s "$validator" ]] || { echo "Missing AndroidX Macrobenchmark JSON validator: $validator" >&2; exit 1; }

# One interpreter for the entire capture. Validate the JSON bytes being
# published and hash each trace as it streams into private staging.
exec python3 -I - "$validator" "$@" <<'PY'
import ctypes
import hashlib
import os
from pathlib import Path
import runpy
import signal
import stat
import sys
import tempfile


def inventory(variant, marker):
    files = {}

    def raise_error(error):
        raise error

    for directory, _, filenames in os.walk(variant, onerror=raise_error):
        for name in sorted(filenames):
            if not name.endswith(("benchmarkData.json", ".trace", ".perfetto-trace")):
                continue
            path = Path(directory) / name
            info = path.lstat()
            if info.st_mtime_ns <= marker:
                continue
            if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or path.resolve() != path:
                raise ValueError(f"Expected a regular result file without aliases: {path}")
            if not info.st_size:
                raise ValueError(f"Empty Macrobenchmark result: {path}")
            if any(c in str(path) for c in "\t\r\n"):
                raise ValueError("Unsafe path in result inventory")
            files[path] = info
    return files


def unchanged_result(expected, current):
    return (
        stat.S_ISREG(current.st_mode)
        and current.st_nlink == 1
        and os.path.samestat(expected, current)
        and current.st_size == expected.st_size
        and current.st_mtime_ns == expected.st_mtime_ns
        and current.st_ctime_ns == expected.st_ctime_ns
    )


def open_inventory_result(root, relative):
    # Descriptor-relative opens prevent ancestor and final-component symlink
    # replacement; nonblocking open cannot wait on a substituted FIFO.
    if not all(hasattr(os, name) for name in ("O_NOFOLLOW", "O_DIRECTORY", "O_NONBLOCK")) or os.open not in os.supports_dir_fd:
        raise ValueError("Host cannot safely open inventoried benchmark paths")
    dir_flags = os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW
    directory = os.open(root, dir_flags)
    try:
        for part in relative.parts[:-1]:
            child = os.open(part, dir_flags, dir_fd=directory)
            os.close(directory)
            directory = child
        return os.open(relative.name, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK, dir_fd=directory)
    finally:
        os.close(directory)


def copy_result(path, expected, root, staging, manifest):
    relative = path.relative_to(root)
    target = staging / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    digest = hashlib.sha256()
    source_fd = open_inventory_result(root, relative)
    try:
        if not unchanged_result(expected, os.fstat(source_fd)):
            raise ValueError(f"Replaced Macrobenchmark result: {path}")
        target_fd = os.open(target, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
        with os.fdopen(target_fd, "wb") as dst:
            remaining = expected.st_size
            while remaining:
                chunk = os.read(source_fd, min(remaining, 1024 * 1024))
                if not chunk:
                    raise ValueError(f"Truncated Macrobenchmark result: {path}")
                dst.write(chunk)
                digest.update(chunk)
                remaining -= len(chunk)
            # Never stream more than the inventoried byte count. One EOF
            # probe and the final identity/size/timestamp check detect growth.
            if os.read(source_fd, 1) or not unchanged_result(expected, os.fstat(source_fd)):
                raise ValueError(f"Changed Macrobenchmark result: {path}")
    finally:
        os.close(source_fd)
    if target.stat().st_size != expected.st_size:
        raise ValueError(f"Truncated Macrobenchmark result: {path}")
    os.utime(target, ns=(expected.st_atime_ns, expected.st_mtime_ns))
    manifest.write(f"{relative}\t{expected.st_size} bytes\tsha256:{digest.hexdigest()}\n")
    return digest.digest()


def publish_no_replace(staging, dest):
    # POSIX rename can replace an empty destination directory. Use the
    # platform's exclusive rename, and fail closed if unavailable.
    libc = ctypes.CDLL(None, use_errno=True)
    src, dst = os.fsencode(staging), os.fsencode(dest)
    if sys.platform.startswith("linux") and hasattr(libc, "renameat2"):
        rename = libc.renameat2
        rename.argtypes = [ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint]
        rename.restype = ctypes.c_int
        result = rename(-100, src, -100, dst, 1)  # AT_FDCWD, RENAME_NOREPLACE
    elif sys.platform == "darwin" and hasattr(libc, "renamex_np"):
        rename = libc.renamex_np
        rename.argtypes = [ctypes.c_char_p, ctypes.c_char_p, ctypes.c_uint]
        rename.restype = ctypes.c_int
        result = rename(src, dst, 4)  # RENAME_EXCL
    else:
        raise ValueError("Host cannot atomically publish benchmark results without overwrite")
    if result != 0:
        code = ctypes.get_errno()
        raise OSError(code, os.strerror(code), str(dest))


TERMINATION_SIGNALS = tuple(getattr(signal, name) for name in ("SIGINT", "SIGTERM", "SIGHUP") if hasattr(signal, name))


def install_signal_handlers():
    def interrupted(signum, _frame):
        # Permit one controlled unwind; repeated cancellation must not
        # interrupt staging cleanup. SIGKILL cannot be handled.
        for sig in TERMINATION_SIGNALS:
            signal.signal(sig, signal.SIG_IGN)
        raise SystemExit(128 + signum)

    for sig in TERMINATION_SIGNALS:
        signal.signal(sig, interrupted)


def check_traces(data, report, traces):
    used = set()
    for benchmark in data["benchmarks"]:
        name = benchmark["name"]
        repeats = benchmark.get("repeatIterations")
        if type(repeats) is not int or repeats <= 0:
            raise ValueError(f"{name}: repeatIterations must be a positive integer")
        outputs = benchmark.get("profilerOutputs")
        if not isinstance(outputs, list):
            raise ValueError(f"{name}: profilerOutputs is missing; trace provenance is incomplete")
        perfetto = [item for item in outputs if item["type"] == "PerfettoTrace"]
        if len(perfetto) != repeats:
            raise ValueError(f"{name}: expected {repeats} PerfettoTrace references, found {len(perfetto)}")
        for item in perfetto:
            trace = report.parent / item["filename"]
            if trace in used:
                raise ValueError(f"{name}: duplicate trace file reference: {trace}")
            if trace not in traces:
                raise ValueError(f"{name}: referenced trace was not produced in this run: {trace}")
            used.add(trace)
    return used


def require_trusted_directory_chain(path, private_leaf=True, own_leaf=False):
    # A private child is not safe if another user can replace an ancestor.
    # Canonical paths are walked with lstat; sticky shared ancestors are
    # allowed only for a trusted directory owner and trusted-owned child.
    if not hasattr(os, "geteuid"):
        raise ValueError("Host cannot verify benchmark directory ownership")
    uid = os.geteuid()
    for current in (path, *path.parents):
        info = current.lstat()
        if not stat.S_ISDIR(info.st_mode) or info.st_uid not in (0, uid):
            raise ValueError(f"Untrusted benchmark directory owner or path: {current}")
        leaf = current == path
        if own_leaf and leaf and info.st_uid != uid:
            raise ValueError(f"Benchmark destination parent must be caller-owned: {current}")
        if info.st_mode & 0o022 and (
            (private_leaf and leaf) or not info.st_mode & stat.S_ISVTX
        ):
            raise ValueError(f"Benchmark directory has a replaceable writable ancestor: {current}")


def prepare_destination_parent(path):
    # Validate the nearest existing ancestor before creating anything; a
    # direct private child under /tmp is valid, a nonsticky shared parent is not.
    missing = []
    current = path
    while not current.exists():
        if os.path.lexists(current) or current.name in ("", ".", ".."):
            raise ValueError(f"Invalid benchmark destination ancestor: {current}")
        missing.append(current.name)
        current = current.parent
    current = current.resolve(strict=True)
    require_trusted_directory_chain(current, private_leaf=not missing, own_leaf=not missing)
    for name in reversed(missing):
        current = current / name
        current.mkdir(mode=0o700, exist_ok=True)
        require_trusted_directory_chain(current, own_leaf=True)
    return current


def collect(validator, source, destination, marker, flavor):
    if flavor not in ("full", "playstore"):
        raise ValueError(f"Unsupported flavor: {flavor}")
    if not Path(marker).is_file():
        raise ValueError(f"Missing freshness marker: {marker}")
    root = Path(source).resolve(strict=True)
    require_trusted_directory_chain(root)
    variant = root / f"{flavor}BenchmarkReleaseAndroidTest"
    if not variant.is_dir() or variant.is_symlink():
        raise ValueError(f"Missing AndroidX output for {flavor}: {variant}")
    require_trusted_directory_chain(variant)
    dest = Path(destination)
    if os.path.lexists(dest):
        raise ValueError(f"Refusing to overwrite existing benchmark results: {dest}")
    files = inventory(variant, Path(marker).stat().st_mtime_ns)
    reports = [path for path in files if path.name.endswith("benchmarkData.json")]
    if len(reports) != 1:
        raise ValueError(f"Expected exactly one fresh benchmarkData.json for {flavor}; found {len(reports)}.")
    report = reports[0]
    traces = sorted(files.keys() - {report})
    if any(report.parent not in path.parents for path in traces):
        raise ValueError("Fresh traces from another device cannot be mixed into this capture")

    parent = prepare_destination_parent(dest.parent)
    dest = parent / dest.name
    if not hasattr(signal, "pthread_sigmask"):
        raise ValueError("Host cannot safely admit benchmark staging")
    previous_mask = signal.pthread_sigmask(signal.SIG_BLOCK, TERMINATION_SIGNALS)
    try:
        with tempfile.TemporaryDirectory(dir=parent, prefix=f"{dest.name}.staging.") as tmp:
            # Unblock only after the cleanup context has acquired the directory.
            signal.pthread_sigmask(signal.SIG_SETMASK, previous_mask)
            staging = Path(tmp)
            manifest_fd = os.open(staging / "copied-results.txt", os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
            with os.fdopen(manifest_fd, "w", encoding="utf-8") as manifest:
                copy_result(report, files[report], root, staging, manifest)
                staged_report = staging / report.relative_to(root)
                data = runpy.run_path(validator)["read_report"](staged_report)
                print(f"PASS: valid AndroidX Macrobenchmark report with {len(data['benchmarks'])} startup cases")
                referenced = check_traces(data, report, set(traces))
                declared = {report.parent / output["filename"]
                            for case in data["benchmarks"] for output in case["profilerOutputs"]}
                if set(traces) - declared:
                    raise ValueError("Refusing to publish unreferenced traces")
                seen = set()
                for trace in traces:
                    digest = copy_result(trace, files[trace], root, staging, manifest)
                    if trace in referenced:
                        if digest in seen:
                            raise ValueError(f"Duplicate per-iteration Perfetto trace contents: {trace}")
                        seen.add(digest)
                print(f"Verified {len(seen)} fresh per-iteration Perfetto traces against {report.name}.")
            publish_no_replace(staging, dest)
    finally:
        signal.pthread_sigmask(signal.SIG_SETMASK, previous_mask)
    print(f"Preserved {flavor}: one JSON report and {len(traces)} trace file(s).")


if __name__ == "__main__":
    install_signal_handlers()
    try:
        collect(*sys.argv[1:])
    except (OSError, ValueError) as error:
        raise SystemExit(f"Rejected Macrobenchmark collection: {error}")
PY
