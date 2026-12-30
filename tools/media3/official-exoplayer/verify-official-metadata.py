#!/usr/bin/env python3
"""Check that the pinned patched core does not alter official dependency semantics."""
import hashlib
import json
import pathlib
import sys
import zipfile

GAV = pathlib.Path("androidx/media3/media3-exoplayer/1.11.1")
POM_SHA256 = "f540fd426f3ed2cf58792fad094052876817d764f88b2a072e530105dfe9d797"
# Derived from exact Google Maven official .module SHA a4a419958d5822bf0b217f35b1cce9ca2bd6616650220807ca68570fcf2f0b75.
# Only build provenance and variant file fingerprints are excluded.
OFFICIAL_MODULE_STRUCTURE_SHA256 = "abd403de9cc9613e7c542e944b0f7156e629b18665d182be7a4db66f1fa5f09a"


def module_structure_sha256(module: bytes) -> str:
    parsed = json.loads(module)
    parsed.pop("createdBy")
    for variant in parsed["variants"]:
        variant.pop("files")
    canonical = json.dumps(parsed, sort_keys=True, separators=(",", ":"), ensure_ascii=True)
    return hashlib.sha256(canonical.encode()).hexdigest()


def verify_public_metadata(repository: pathlib.Path) -> dict:
    module = repository / GAV
    pom = hashlib.sha256((module / "media3-exoplayer-1.11.1.pom").read_bytes()).hexdigest()
    structure = module_structure_sha256((module / "media3-exoplayer-1.11.1.module").read_bytes())
    with zipfile.ZipFile(module / "media3-exoplayer-1.11.1.aar") as aar:
        native = sorted(x for x in aar.namelist() if x.startswith(("jni/", "lib/")) or x.endswith(".so"))
    if pom != POM_SHA256 or structure != OFFICIAL_MODULE_STRUCTURE_SHA256 or native:
        raise ValueError("Patched ExoPlayer must preserve official dependency semantics and contain no native payload")
    return {"official_pom_sha256": pom, "official_module_structure_sha256": structure, "native_entries": native}


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("usage: verify-official-metadata.py MAVEN_REPOSITORY")
    print(json.dumps(verify_public_metadata(pathlib.Path(sys.argv[1])), sort_keys=True))
