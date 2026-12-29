#!/usr/bin/env python3
"""Admit only the exact independently qualified source/app research artifact."""
import hashlib
import json
import pathlib
import stat
import sys
import zipfile

REPO = "jeff25steve/NuvioMobile-Enhanced-test"
REPO_ID = 1400738910
RUN = 52221380922
HEAD = "c78486b284b1601bb57f981fb5ca1a719b131782"
ARTIFACT = 18019469578
ARCHIVE = "d17869234d1991ca0cff926b74ddf14d7791b44ba4a6c80d0566fc69b21e8e8b"
GAV_PATH = "repository/androidx/media3/media3-exoplayer/1.11.1/media3-exoplayer-1.11.1."
FILES = {
    GAV_PATH + "aar": "da399ad3d6fc3ea51f456aba9537807e27732c6ab69778e81d065ad52176b7c5",
    GAV_PATH + "pom": "f540fd426f3ed2cf58792fad094052876817d764f88b2a072e530105dfe9d797",
    GAV_PATH + "module": "627f98ceeb16c89ecc520944e95f5edd8ac380d5665dcf239de9aa4335486a7d",
    GAV_PATH.removesuffix(".") + "-sources.jar": "f32a371fa15ed7f22436af7c8d934d680567b571492b09e834c44ad7e680a4de",
    "qualification.json": "1be935c297a6c2a587515d0cad77772d9c5fe31faf40ce46dd51f0c2372c94bc",
}

def require(condition, message):
    if not condition:
        raise SystemExit("FAIL: " + message)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def verify_run(run, artifact):
    require(run.get("id") == RUN and run.get("head_sha") == HEAD
            and run.get("event") == "pull_request"
            and run.get("status") == "completed" and run.get("conclusion") == "success"
            and run.get("repository", {}).get("id") == REPO_ID
            and run.get("repository", {}).get("full_name") == REPO,
            "source and actual debug-app qualification must be the exact successful run")
    arun = artifact.get("workflow_run") or {}
    require(artifact.get("id") == ARTIFACT
            and artifact.get("name") == "official-exoplayer-qualified-maven"
            and artifact.get("expired") is False
            and artifact.get("digest") == "sha256:" + ARCHIVE
            and arun.get("id") == RUN and arun.get("head_sha") == HEAD
            and arun.get("repository_id") == REPO_ID and arun.get("head_repository_id") == REPO_ID,
            "artifact must be from the exact same repository and source head")

def extract(archive, target):
    require(sha(archive.read_bytes()) == ARCHIVE, "artifact ZIP SHA-256 mismatch")
    require(not target.exists(), "target must be fresh")
    with zipfile.ZipFile(archive) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "duplicate archive paths")
        for entry in z.infolist():
            name = pathlib.PurePosixPath(entry.filename)
            require(not name.is_absolute() and ".." not in name.parts
                    and "\\" not in entry.filename
                    and not stat.S_ISLNK(entry.external_attr >> 16),
                    "unsafe archive entry")
        for path, digest in FILES.items():
            require(path in names and sha(z.read(path)) == digest, "qualified file mismatch: " + path)
        target.mkdir(parents=True)
        for path in FILES:
            z.extract(path, target)
    print("PASS: exact independently qualified source and debug-app artifact reused.")

if __name__ == "__main__":
    require(len(sys.argv) == 5, "usage: verify-qualified-artifact.py run.json artifact.json zip target")
    verify_run(json.loads(pathlib.Path(sys.argv[1]).read_text()), json.loads(pathlib.Path(sys.argv[2]).read_text()))
    extract(pathlib.Path(sys.argv[3]), pathlib.Path(sys.argv[4]))
