#!/usr/bin/env python3
"""Compare a genuinely rebuilt Maven publication to the immutable qualified bytes."""
import hashlib
import json
import pathlib
import sys

GAV_PATH = pathlib.Path("androidx/media3/media3-exoplayer/1.11.1")
EXPECTED = {
    "media3-exoplayer-1.11.1.aar": "da399ad3d6fc3ea51f456aba9537807e27732c6ab69778e81d065ad52176b7c5",
    "media3-exoplayer-1.11.1.pom": "f540fd426f3ed2cf58792fad094052876817d764f88b2a072e530105dfe9d797",
    "media3-exoplayer-1.11.1.module": "627f98ceeb16c89ecc520944e95f5edd8ac380d5665dcf239de9aa4335486a7d",
    "media3-exoplayer-1.11.1-sources.jar": "f32a371fa15ed7f22436af7c8d934d680567b571492b09e834c44ad7e680a4de",
}


def inspect(repository: pathlib.Path) -> dict:
    module = repository / GAV_PATH
    evidence = {"gav": "androidx.media3:media3-exoplayer:1.11.1", "files": {}}
    for name, expected in EXPECTED.items():
        path = module / name
        actual = None
        size = None
        if path.is_file() and not path.is_symlink() and path.resolve().is_relative_to(repository.resolve()):
            with path.open("rb") as stream:
                actual = hashlib.file_digest(stream, "sha256").hexdigest()
            size = path.stat().st_size
        evidence["files"][name] = {
            "expected_sha256": expected,
            "actual_sha256": actual,
            "size_bytes": size,
            "matches": actual == expected,
        }
    evidence["exact_match"] = all(file["matches"] for file in evidence["files"].values())
    return evidence


def main() -> int:
    if len(sys.argv) != 3:
        raise SystemExit("usage: verify-rebuild.py REPOSITORY EVIDENCE_JSON")
    evidence = inspect(pathlib.Path(sys.argv[1]))
    pathlib.Path(sys.argv[2]).write_text(json.dumps(evidence, indent=2) + "\n")
    print("Exact qualified publication reproducible:", evidence["exact_match"])
    return 0 if evidence["exact_match"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
