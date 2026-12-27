#!/usr/bin/env python3
"""Verify APK files against a generated Nuvio provenance manifest."""

from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import re
import sys
from typing import Any


def reject_symlink_path(path: pathlib.Path, description: str) -> None:
    if any(component.is_symlink() for component in (path, *path.parents)):
        raise ValueError(f"{description} path must not traverse symlinks: {path}")


def parse_apk_spec(spec: str) -> tuple[str, pathlib.Path]:
    variant, separator, raw_path = spec.partition("=")
    if not separator or variant not in {"full-debug", "playstore-debug"} or not raw_path:
        raise ValueError(f"Invalid APK specification {spec!r}; expected full-debug=PATH or playstore-debug=PATH.")
    path = pathlib.Path(raw_path)
    reject_symlink_path(path, "APK")
    if not path.is_file() or path.stat().st_size <= 0:
        raise ValueError(f"APK must be a non-empty regular file: {path}")
    return variant, path


def sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def verify_manifest(
    manifest_path: pathlib.Path, apk_specs: list[str], uploaded_digests: list[str] | None = None,
) -> list[str]:
    reject_symlink_path(manifest_path, "Provenance manifest")
    try:
        manifest: Any = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as error:
        raise ValueError(f"Cannot read provenance JSON: {error}") from error

    if (
        not isinstance(manifest, dict)
        or type(manifest.get("schema_version")) is not int
        or manifest["schema_version"] != 1
    ):
        raise ValueError("Unsupported or malformed APK provenance schema.")
    artifacts = manifest.get("artifacts")
    if not isinstance(artifacts, list) or not artifacts:
        raise ValueError("Provenance manifest must contain at least one artifact.")

    supplied: dict[str, pathlib.Path] = {}
    for spec in apk_specs:
        variant, path = parse_apk_spec(spec)
        if variant in supplied:
            raise ValueError(f"Duplicate supplied APK variant: {variant}")
        supplied[variant] = path

    recorded: dict[str, dict[str, Any]] = {}
    for item in artifacts:
        if not isinstance(item, dict):
            raise ValueError("Every provenance artifact entry must be an object.")
        variant = item.get("variant")
        if not isinstance(variant, str) or variant not in {"full-debug", "playstore-debug"}:
            raise ValueError(f"Invalid manifest APK variant: {variant!r}")
        if variant in recorded:
            raise ValueError(f"Duplicate manifest APK variant: {variant!r}")
        file_name = item.get("file_name")
        size_bytes = item.get("size_bytes")
        digest = item.get("sha256")
        if not isinstance(file_name, str) or not file_name:
            raise ValueError(f"Missing file name for {variant}.")
        if not isinstance(size_bytes, int) or isinstance(size_bytes, bool) or size_bytes <= 0:
            raise ValueError(f"Invalid file size for {variant}.")
        if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise ValueError(f"Invalid SHA-256 for {variant}.")
        recorded[variant] = item

    if set(recorded) != set(supplied):
        missing = sorted(set(recorded) - set(supplied))
        unexpected = sorted(set(supplied) - set(recorded))
        raise ValueError(f"APK variant mismatch; missing={missing}, unexpected={unexpected}.")

    if uploaded_digests is not None:
        uploads = {}
        for spec in uploaded_digests:
            variant, _, digest = spec.partition("=")
            if variant not in recorded or variant in uploads or not re.fullmatch(r"[0-9a-f]{64}", digest):
                raise ValueError("Invalid, unexpected or duplicate uploaded APK digest.")
            uploads[variant] = digest
        if uploads != {variant: item["sha256"] for variant, item in recorded.items()}:
            raise ValueError("Uploaded APK digests do not match the final provenance manifest.")

    verified = []
    for variant, path in supplied.items():
        item = recorded[variant]
        if path.name != item["file_name"]:
            raise ValueError(f"File name mismatch for {variant}: expected {item['file_name']!r}, got {path.name!r}.")
        actual_size = path.stat().st_size
        if actual_size != item["size_bytes"]:
            raise ValueError(f"File size mismatch for {variant}: expected {item['size_bytes']}, got {actual_size}.")
        actual_digest = sha256_file(path)
        if actual_digest != item["sha256"]:
            raise ValueError(f"SHA-256 mismatch for {variant}: expected {item['sha256']}, got {actual_digest}.")
        verified.append(variant)
    return verified


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", required=True, type=pathlib.Path)
    parser.add_argument("--apk", action="append", default=[], metavar="VARIANT=PATH")
    parser.add_argument("--uploaded-sha256", action="append", metavar="VARIANT=SHA256",
                        help="Require exact unarchived upload digests for every APK.")
    args = parser.parse_args()
    try:
        if not args.apk:
            raise ValueError("At least one APK must be supplied.")
        verified = verify_manifest(args.manifest, args.apk, args.uploaded_sha256)
    except (OSError, ValueError) as error:
        print(f"ERROR: APK provenance verification failed: {error}", file=sys.stderr)
        return 2
    print("Verified APK provenance: " + ", ".join(verified))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
