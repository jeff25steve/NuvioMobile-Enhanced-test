#!/usr/bin/env python3
"""Write a verifiable, non-secret provenance manifest for built Android APKs."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import pathlib
import re
import sys
from typing import Any


def sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def read_gradle_wrapper(path: pathlib.Path) -> dict[str, str]:
    if not path.is_file():
        raise ValueError(f"Gradle wrapper properties file is missing: {path}")
    values: dict[str, list[str]] = {}
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        if not raw_line or raw_line.lstrip().startswith(("#", "!")) or "=" not in raw_line:
            continue
        key, value = raw_line.split("=", 1)
        values.setdefault(key.strip(), []).append(value.strip())

    urls = values.get("distributionUrl", [])
    checksums = values.get("distributionSha256Sum", [])
    if len(urls) != 1 or len(checksums) != 1:
        raise ValueError("Gradle wrapper must declare exactly one distribution URL and SHA-256.")
    distribution_url = urls[0].replace("\\:", ":")
    match = re.fullmatch(
        r"https://services[.]gradle[.]org/distributions/gradle-([0-9]+[.][0-9]+[.][0-9]+)-bin[.]zip",
        distribution_url,
    )
    if not match:
        raise ValueError("Gradle wrapper distribution URL must identify an exact official -bin version.")
    if not re.fullmatch(r"[0-9a-fA-F]{64}", checksums[0]):
        raise ValueError("Gradle wrapper distribution SHA-256 must contain exactly 64 hexadecimal characters.")
    return {
        "version": match.group(1),
        "distribution_url": distribution_url,
        "distribution_sha256": checksums[0].lower(),
    }


def parse_apk_spec(spec: str) -> tuple[str, pathlib.Path]:
    label, separator, raw_path = spec.partition("=")
    if not separator or label not in {"full-debug", "playstore-debug"} or not raw_path:
        raise ValueError(f"Invalid APK specification {spec!r}; expected full-debug=PATH or playstore-debug=PATH.")
    path = pathlib.Path(raw_path)
    if not path.is_file() or path.is_symlink() or path.stat().st_size <= 0:
        raise ValueError(f"APK must be a non-empty regular file: {path}")
    return label, path


def require_commit_sha(value: str, label: str) -> str:
    if not re.fullmatch(r"[0-9a-fA-F]{40}", value):
        raise ValueError(f"{label} must be a full 40-character hexadecimal commit SHA.")
    return value.lower()


def build_manifest(apk_specs: list[str], wrapper_path: pathlib.Path, env: dict[str, str]) -> dict[str, Any]:
    artifacts = []
    seen: set[str] = set()
    for spec in apk_specs:
        variant, path = parse_apk_spec(spec)
        if variant in seen:
            raise ValueError(f"Duplicate APK variant: {variant}")
        seen.add(variant)
        artifacts.append({
            "variant": variant,
            "file_name": path.name,
            "size_bytes": path.stat().st_size,
            "sha256": sha256_file(path),
        })

    pull_request_number = env.get("PR_NUMBER", "").strip()
    pull_request = None
    if pull_request_number:
        if not pull_request_number.isdigit():
            raise ValueError("PR_NUMBER must be numeric when supplied.")
        pull_request = {
            "number": int(pull_request_number),
            "head_sha": require_commit_sha(env.get("PR_HEAD_SHA", ""), "PR_HEAD_SHA"),
            "base_sha": require_commit_sha(env.get("PR_BASE_SHA", ""), "PR_BASE_SHA"),
        }

    required = ("GITHUB_REPOSITORY", "GITHUB_WORKFLOW", "GITHUB_EVENT_NAME",
                "GITHUB_REF", "GITHUB_SHA", "GITHUB_RUN_ID", "GITHUB_RUN_ATTEMPT")
    missing = [key for key in required if not env.get(key)]
    if missing:
        raise ValueError("Missing GitHub build identity: " + ", ".join(missing))

    tested_commit = require_commit_sha(env["GITHUB_SHA"], "GITHUB_SHA")
    if not env["GITHUB_RUN_ID"].isdigit():
        raise ValueError("GITHUB_RUN_ID must be numeric.")

    try:
        run_attempt = int(env["GITHUB_RUN_ATTEMPT"])
    except ValueError as error:
        raise ValueError("GITHUB_RUN_ATTEMPT must be an integer.") from error
    if run_attempt < 1:
        raise ValueError("GITHUB_RUN_ATTEMPT must be at least one.")

    return {
        "schema_version": 1,
        "repository": env["GITHUB_REPOSITORY"],
        "workflow": env["GITHUB_WORKFLOW"],
        "event_name": env["GITHUB_EVENT_NAME"],
        "ref": env["GITHUB_REF"],
        "run_id": env["GITHUB_RUN_ID"],
        "run_attempt": run_attempt,
        "tested_commit": tested_commit,
        "pull_request": pull_request,
        "gradle": read_gradle_wrapper(wrapper_path),
        "artifacts": artifacts,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, type=pathlib.Path)
    parser.add_argument(
        "--wrapper-properties",
        type=pathlib.Path,
        default=pathlib.Path("gradle/wrapper/gradle-wrapper.properties"),
    )
    parser.add_argument("--apk", action="append", default=[], metavar="VARIANT=PATH")
    args = parser.parse_args()
    try:
        if not args.apk:
            raise ValueError("At least one built APK must be supplied.")
        manifest = build_manifest(args.apk, args.wrapper_properties, dict(os.environ))
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(
            json.dumps(manifest, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
    except (OSError, ValueError) as error:
        print(f"ERROR: cannot write APK provenance: {error}", file=sys.stderr)
        return 2
    print(f"Generated APK provenance for {len(manifest['artifacts'])} artifact(s): {args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
