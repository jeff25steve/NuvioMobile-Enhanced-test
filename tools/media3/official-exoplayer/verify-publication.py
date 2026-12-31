#!/usr/bin/env python3
"""Compare a genuinely rebuilt Maven publication to the immutable qualified bytes."""
import hashlib
import json
import os
import shutil
import tempfile
import pathlib
import re
import sys
import zipfile

GAV_PATH = pathlib.Path("androidx/media3/media3-exoplayer/1.11.1")
REQUIRED_NAMES = {
    "media3-exoplayer-1.11.1.aar",
    "media3-exoplayer-1.11.1.pom",
    "media3-exoplayer-1.11.1.module",
    "media3-exoplayer-1.11.1-sources.jar",
}


def read_expected(path: pathlib.Path) -> dict:
    entries = {}
    for line in path.read_text().splitlines():
        match = re.fullmatch(r"([0-9a-f]{64})  ([a-z0-9.-]+)", line)
        if not match or match[2] not in REQUIRED_NAMES or match[2] in entries:
            raise ValueError("Invalid pinned ExoPlayer publication manifest")
        entries[match[2]] = match[1]
    if set(entries) != REQUIRED_NAMES:
        raise ValueError("Incomplete pinned ExoPlayer publication manifest")
    return entries


EXPECTED = read_expected(pathlib.Path(__file__).with_name("publication.sha256"))

SOURCE_NOTICE_NAMES = (
    "androidx/media3/exoplayer/source/ProgressiveMediaPeriod.java",
    "androidx/media3/exoplayer/source/ProgressiveMediaExtractor.java",
)
SOURCE_NOTICE_LINE = b" * Modified by Nuvio: adapted progressive retry-position correction (AndroidX 9cd61d99)."


def verify_source_notices(jar: pathlib.Path) -> bool:
    try:
        with zipfile.ZipFile(jar) as source:
            entries = source.infolist()
            for name in SOURCE_NOTICE_NAMES:
                matches = [entry for entry in entries if entry.filename == name]
                if len(matches) != 1 or matches[0].is_dir():
                    return False
                with source.open(matches[0]) as stream:
                    header = stream.read(1024).splitlines()[:8]
                if header.count(SOURCE_NOTICE_LINE) != 1:
                    return False
            return True
    except (OSError, ValueError, RuntimeError, zipfile.BadZipFile, NotImplementedError):
        return False


def inspect(repository: pathlib.Path, *, installed: bool = False) -> dict:
    module = repository / GAV_PATH
    evidence = {"gav": "androidx.media3:media3-exoplayer:1.11.1", "files": {}}
    # Reject linked roots/ancestors and module parents before reading any file.
    repository = repository.absolute()
    module = repository / GAV_PATH
    path = repository
    has_links = any(p.is_symlink() for p in (repository, *repository.parents))
    for part in GAV_PATH.parts:
        path = path / part
        has_links = has_links or path.is_symlink()
    for name, expected in EXPECTED.items():
        path = module / name
        actual = None
        size = None
        if not has_links and path.is_file() and not path.is_symlink() and path.resolve().is_relative_to(repository.resolve()):
            with path.open("rb") as stream:
                actual = hashlib.file_digest(stream, "sha256").hexdigest()
            size = path.stat().st_size
        evidence["files"][name] = {
            "expected_sha256": expected,
            "actual_sha256": actual,
            "size_bytes": size,
            "matches": actual == expected,
        }
    exact_entries = not has_links and module.is_dir() and {entry.name for entry in module.iterdir()} == set(EXPECTED)
    evidence["installed_layout_matches"] = not has_links and exact_entries
    fingerprints_match = all(file["matches"] for file in evidence["files"].values())
    evidence["source_notices_match"] = fingerprints_match and verify_source_notices(
        module / "media3-exoplayer-1.11.1-sources.jar"
    )
    evidence["exact_match"] = fingerprints_match and evidence["source_notices_match"] and (
        not has_links and (not installed or evidence["installed_layout_matches"])
    )
    return evidence


def install(source: pathlib.Path, destination: pathlib.Path) -> None:
    if not inspect(source)["exact_match"]:
        raise ValueError("Source Maven publication fingerprint mismatch")
    module = destination / GAV_PATH
    cursor = destination
    if any(p.is_symlink() for p in (destination.absolute(), *destination.absolute().parents)):
        raise ValueError("Invalid destination Maven root")
    for part in GAV_PATH.parts:
        cursor = cursor / part
        if cursor.is_symlink():
            raise ValueError("Invalid destination Maven path")
    if not module.resolve().is_relative_to(destination.resolve()):
        raise ValueError("Invalid destination Maven path")
    if module.exists():
        if inspect(destination, installed=True)["exact_match"]:
            return
        raise ValueError("Existing destination Maven publication is incomplete or invalid")
    module.parent.mkdir(parents=True, exist_ok=True)
    # Copy only the exact reviewed files. Do not copy any extra cache entries,
    # checksum sidecars or supplied links into the maintained Maven repository.
    with tempfile.TemporaryDirectory(prefix=".exo-prepared-", dir=module.parent) as tmp:
        stage = pathlib.Path(tmp) / "publication"
        stage.mkdir()
        for name, expected in EXPECTED.items():
            target = stage / name
            shutil.copyfile(source / GAV_PATH / name, target)
            with target.open("rb") as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != expected:
                    raise ValueError("Copied publication fingerprint mismatch")
        try:
            os.rename(stage, module)
        except FileExistsError:
            if not inspect(destination, installed=True)["exact_match"]:
                raise
    if not inspect(destination, installed=True)["exact_match"]:
        raise ValueError("Installed publication fingerprint mismatch")


def main() -> int:
    if len(sys.argv) not in (3, 4):
        raise SystemExit("usage: verify-publication.py --check REPOSITORY | --check-source REPOSITORY | --install SOURCE_REPOSITORY DESTINATION_REPOSITORY")
    if sys.argv[1] in ("--check", "--check-source") and len(sys.argv) == 3:
        if not inspect(pathlib.Path(sys.argv[2]), installed=sys.argv[1] == "--check")["exact_match"]:
            print("FAIL: exact ExoPlayer Maven publication is missing or invalid", file=sys.stderr)
            return 1
        print("PASS: verified all four pinned ExoPlayer Maven publication files")
        return 0
    if sys.argv[1] == "--install" and len(sys.argv) == 4:
        try:
            install(pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3]))
        except (OSError, ValueError) as error:
            print("FAIL: " + type(error).__name__, file=sys.stderr)
            return 1
        print("PASS: installed exact ExoPlayer Maven publication")
        return 0
    raise SystemExit("Invalid publication verification arguments")


if __name__ == "__main__":
    raise SystemExit(main())
