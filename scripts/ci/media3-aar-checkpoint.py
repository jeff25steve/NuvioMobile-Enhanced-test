#!/usr/bin/env python3
"""Reuse only a completed, same-PR native qualification with exact inputs.

No Gradle state, source checkout, APK, configuration or credentials are reused.
Every rejection falls back to fresh native qualification.
"""
import csv
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tempfile
from urllib.parse import quote
import zipfile

NATIVE_JOB = "Build native FFmpeg 9.1, verify seven AARs and compile Android apps"
HOST_JOB = "Run Android host regression suite on the FFmpeg candidate / Android host regression suite"
FRESH_STEPS = (
    "Validate migration source and build contracts",
    "Verify the isolated Media3 build toolchain",
    "Checkout pinned custom Media3 source",
    "Build and verify the seven-AAR family",
    "Summarize Media3 JUnit failures",
    "Upload the complete verified custom AAR family and provenance",
)
NATIVE_ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
NATIVE_REPORTS = {
    "native-build/media3-native-dependencies.txt",
    "native-build/media3-ffmpeg-native-build.txt",
    "native-build/source-patch-provenance.txt",
}
NATIVE_CHECKS = (
    "seven release AAR outputs", "custom public API inspection with javap",
    "four-ABI decoder artifact coverage", "16 KiB ELF LOAD segment alignment",
    "Media3 host unit tests", "FFmpeg downmix native math tests",
)
PREFIXES = ("tools/media3/", "scripts/media3/", "scripts/tests/test-media3-", "composeApp/libs/")
FILES = {
    ".github/workflows/build-media3-custom-aars.yml",
    ".github/gradle/maven-central-mirror.init.gradle",
    "scripts/ci/summarize-media3-junit.py", "scripts/ci/media3-aar-checkpoint.py",
    "gradle/libs.versions.toml",
}
MAX_BYTES = 128 * 1024 * 1024


class ReuseRejected(Exception):
    pass


def require(condition):
    if not condition:
        raise ReuseRejected()


def sha(value):
    return isinstance(value, str) and re.fullmatch(r"[a-f0-9]{40}", value) is not None


def artifact_name(run_id, attempt):
    return f"media3-1.11.1-custom-aar-family-{run_id}-{attempt}"


def eligible_run(current, run):
    try:
        prs = run["pull_requests"]
        return (
            type(run["id"]) is int and run["id"] < current["run_id"]
            and type(run["run_attempt"]) is int and run["run_attempt"] > 0
            and run["workflow_id"] == current["workflow_id"]
            and run["event"] == "pull_request" and run["status"] == "completed"
            and run["conclusion"] in ("success", "failure", "cancelled")
            and sha(run["head_sha"]) and run["head_branch"] == current["branch"]
            and run["head_repository"]["id"] == current["repo_id"]
            and len(prs) == 1 and prs[0]["number"] == current["pr"]
            and prs[0]["head"]["repo"]["id"] == current["repo_id"]
            and prs[0]["base"]["repo"]["id"] == current["repo_id"]
            and prs[0]["base"]["ref"] == "main-build-testing"
        )
    except (KeyError, TypeError):
        return False


def eligible_jobs(jobs):
    native = [j for j in jobs if j.get("name") == NATIVE_JOB]
    host = [j for j in jobs if j.get("name") == HOST_JOB]
    if len(native) != 1 or len(host) != 1 or host[0].get("conclusion") != "success":
        return False
    return all(
        [s.get("conclusion") for s in native[0].get("steps", []) if s.get("name") == name] == ["success"]
        for name in FRESH_STEPS
    )


def eligible_artifact(current, run, artifact):
    try:
        provenance = artifact["workflow_run"]
        return (
            type(artifact["id"]) is int and artifact["id"] > 0
            and artifact["name"] == artifact_name(run["id"], run["run_attempt"])
            and artifact["expired"] is False
            and 0 < artifact["size_in_bytes"] <= MAX_BYTES
            and re.fullmatch(r"sha256:[a-f0-9]{64}", artifact["digest"]) is not None
            and provenance["id"] == run["id"] and provenance["head_sha"] == run["head_sha"]
            and provenance["head_repository_id"] == current["repo_id"]
            and provenance["repository_id"] == current["repo_id"]
        )
    except (KeyError, TypeError):
        return False


def family_names(root):
    spec = json.loads((root / "tools/media3/manifest/1.11.1.json").read_bytes())
    return spec, {item["file"] for item in spec["artifacts"]}


def verify_family(root, folder, checkpoint=False):
    spec, aar_names = family_names(root)
    expected = aar_names | NATIVE_REPORTS | {"SHA256SUMS", "manifest.tsv", "build-spec.json",
                                            "build-result.json", "source-patch-provenance.txt"}
    if checkpoint:
        expected.add("checkpoint.json")
    actual = set()
    for path in folder.rglob("*"):
        require(not path.is_symlink())
        if path.is_dir():
            require(path.relative_to(folder).as_posix() == "native-build")
            continue
        require(path.is_file() and 0 < path.stat().st_size <= MAX_BYTES)
        actual.add(path.relative_to(folder).as_posix())
    require(actual == expected)
    require(sum((folder / p).stat().st_size for p in actual) <= MAX_BYTES)
    require((folder / "build-spec.json").read_bytes() == (root / "tools/media3/manifest/1.11.1.json").read_bytes())
    result = json.loads((folder / "build-result.json").read_bytes())
    build_result = result.pop("build_result")
    require(build_result["status"] == "built" and build_result["source_commit"] == spec["source"]["commit"])
    require(build_result["toolchain"] == spec["toolchain"] and build_result["source_patch_files"] == spec["source_patch_files"])
    require(set(build_result["native_reports"]) == NATIVE_REPORTS and build_result["artifact_report"] == "manifest.tsv")
    require(tuple(build_result["checks"]) == NATIVE_CHECKS)
    require(result["ffmpeg"]["native_build"]["status"] == "built")
    result["ffmpeg"]["native_build"]["status"] = spec["ffmpeg"]["native_build"]["status"]
    require(len(result["artifacts"]) == len(spec["artifacts"]))
    sums, rows = set(), {}
    for item, original in zip(result["artifacts"], spec["artifacts"]):
        name = original["file"]
        require(item["file"] == name)
        data = (folder / name).read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        blob = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
        require(item["target_sha256"] == digest and item["target_git_blob_sha1"] == blob)
        abis = item.pop("native_abis")
        require(set(abis) == (NATIVE_ABIS if "decoder-" in name else set()))
        item["target_sha256"] = original["target_sha256"]
        if "target_git_blob_sha1" in original:
            item["target_git_blob_sha1"] = original["target_git_blob_sha1"]
        else:
            item.pop("target_git_blob_sha1")
        sums.add(f"{digest}  ./{name}")
        rows[name] = [name, digest, blob, ",".join(sorted(abis)) or "none"]
    require(result == spec)
    require((folder / "SHA256SUMS").read_text().splitlines() == sorted(sums, key=lambda line: line.split("./")[1]))
    report = list(csv.reader(io.StringIO((folder / "manifest.tsv").read_text()), delimiter="\t"))
    require(report[0] == ["artifact", "sha256", "git_blob_sha1", "native_abis"])
    require(len(report[1:]) == len(rows) and {row[0]:row for row in report[1:]} == rows)
    require((folder / "source-patch-provenance.txt").read_bytes() == (folder / "native-build/source-patch-provenance.txt").read_bytes())


def cmd(root, *args):
    return subprocess.run(args, cwd=root, check=True, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, timeout=45).stdout


def git(root, *args):
    return cmd(root, "git", *args)


def recipe(root, rev):
    require(sha(rev))
    records = git(root, "ls-tree", "-r", "-z", rev).split(b"\0")
    selected = []
    for row in records:
        if not row:
            continue
        meta, name = row.split(b"\t", 1)
        path = name.decode()
        if path in FILES or path.startswith(PREFIXES):
            require(meta.split()[1] == b"blob")
            selected.append(row)
    require(len(selected) > 20)
    return hashlib.sha256(b"\0".join(selected)).hexdigest()


def toolchain(root):
    values = []
    for variable in ("ImageOS", "ImageVersion", "MEDIA3_SOURCE_COMMIT", "ANDROID_NDK_VERSION", "ANDROID_CMAKE_VERSION"):
        values.append(os.environ[variable].encode())
    for args in (("java", "-version"), ("python3", "--version"), ("cmake", "--version"),
                 ("meson", "--version"), ("ninja", "--version"), ("nasm", "-v"),
                 ("cc", "--version"), ("ld", "--version"), ("uname", "-sm")):
        result = subprocess.run(args, cwd=root, check=True, stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, timeout=45)
        values.append(result.stdout)
    values.append((Path(os.environ["ANDROID_NDK_HOME"]) / "source.properties").read_bytes())
    return hashlib.sha256(b"\0".join(values)).hexdigest()


def context(root):
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_bytes())
    require(os.environ["GITHUB_EVENT_NAME"] == "pull_request")
    pr = event["pull_request"]
    repo = event["repository"]
    require(pr["head"]["repo"]["id"] == pr["base"]["repo"]["id"] == repo["id"])
    require(pr["base"]["ref"] == "main-build-testing")
    checkout = os.environ["GITHUB_SHA"]
    require(sha(checkout) and sha(pr["head"]["sha"]) and sha(pr["base"]["sha"]))
    require(git(root, "rev-parse", "HEAD").decode().strip() == checkout)
    require(git(root, "show", "-s", "--format=%P", checkout).decode().split() == [pr["base"]["sha"], pr["head"]["sha"]])
    git(root, "diff", "--quiet", "HEAD", "--", "tools/media3", "scripts/media3",
        "scripts/tests", "composeApp/libs", *sorted(FILES))
    return {"schema": 1, "repo_id": repo["id"], "repo": os.environ["GITHUB_REPOSITORY"],
            "pr": pr["number"], "branch": pr["head"]["ref"], "head_sha": pr["head"]["sha"],
            "base_sha": pr["base"]["sha"], "checkout_sha": checkout,
            "run_id": int(os.environ["GITHUB_RUN_ID"]), "attempt": int(os.environ["GITHUB_RUN_ATTEMPT"]),
            "recipe": recipe(root, checkout), "toolchain": toolchain(root)}


def api(root, endpoint):
    return json.loads(cmd(root, "gh", "api", endpoint))


def seal(root, folder):
    current = context(root)
    verify_family(root, folder)
    (folder / "checkpoint.json").write_text(json.dumps(current, sort_keys=True) + "\n")


def extract(raw, destination):
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        members = archive.infolist()
        require(len(members) <= 16 and sum(m.file_size for m in members) <= MAX_BYTES)
        seen = set()
        for member in members:
            path = Path(member.filename)
            require(not path.is_absolute() and ".." not in path.parts and member.filename not in seen)
            require(not member.is_dir() and not stat.S_ISLNK(member.external_attr >> 16))
            seen.add(member.filename)
            target = destination / path
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("xb") as file:
                file.write(archive.read(member))


def verify_checkpoint(root, folder, current, previous):
    verify_family(root, folder, checkpoint=True)
    prior = json.loads((folder / "checkpoint.json").read_bytes())
    for key in ("schema", "repo_id", "repo", "pr", "branch", "recipe", "toolchain"):
        require(prior[key] == current[key])
    require(prior["run_id"] == previous["id"] and prior["attempt"] == previous["run_attempt"]
            and prior["head_sha"] == previous["head_sha"])
    require(sha(prior["checkout_sha"]) and sha(prior["base_sha"]))
    try:
        parents = git(root, "show", "-s", "--format=%P", prior["checkout_sha"]).decode().split()
    except subprocess.CalledProcessError:
        git(root, "fetch", "--no-tags", "--depth=1", "origin", prior["checkout_sha"])
        parents = git(root, "show", "-s", "--format=%P", prior["checkout_sha"]).decode().split()
    require(parents == [prior["base_sha"], previous["head_sha"]])
    git(root, "merge-base", "--is-ancestor", prior["base_sha"], current["base_sha"])
    require(recipe(root, prior["checkout_sha"]) == current["recipe"])


def reuse(root, folder):
    current = context(root)
    repo_api = f"repos/{current['repo']}/actions"
    current_run = api(root, f"{repo_api}/runs/{current['run_id']}")
    current["workflow_id"] = current_run["workflow_id"]
    runs = api(root, f"{repo_api}/workflows/{current['workflow_id']}/runs?event=pull_request&branch={quote(current['branch'], safe='')}&per_page=20")["workflow_runs"]
    for previous in runs:
        if not eligible_run(current, previous):
            continue
        try:
            run_id, attempt = previous["id"], previous["run_attempt"]
            jobs = api(root, f"{repo_api}/runs/{run_id}/attempts/{attempt}/jobs?per_page=100")["jobs"]
            if not eligible_jobs(jobs):
                continue
            artifacts = api(root, f"{repo_api}/runs/{run_id}/artifacts?per_page=100")["artifacts"]
            candidates = [a for a in artifacts if eligible_artifact(current, previous, a)]
            if len(candidates) != 1:
                continue
            artifact = candidates[0]
            raw = cmd(root, "gh", "api", f"{repo_api}/artifacts/{artifact['id']}/zip")
            require(len(raw) <= MAX_BYTES and "sha256:" + hashlib.sha256(raw).hexdigest() == artifact["digest"])
            folder.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(dir=folder.parent) as tmp:
                staging = Path(tmp) / "family"
                staging.mkdir()
                extract(raw, staging)
                verify_checkpoint(root, staging, current, previous)
                require(not folder.exists())
                staging.rename(folder)
            print(f"Reused native qualification from run {run_id}, attempt {attempt}, artifact {artifact['id']}.")
            with Path(os.environ["GITHUB_OUTPUT"]).open("a") as out:
                out.write("reused=true\n")
            return
        except (ReuseRejected, subprocess.SubprocessError, OSError, ValueError, KeyError, TypeError, IndexError, zipfile.BadZipFile):
            continue
    print("No exact eligible native qualification; building fresh.")


def main():
    root = Path.cwd()
    folder = root / "build/media3-1.11.1-aars"
    try:
        if sys.argv[1:] == ["seal"]:
            seal(root, folder)
        elif sys.argv[1:] == ["reuse"]:
            reuse(root, folder)
        else:
            raise SystemExit("Expected seal or reuse.")
    except (ReuseRejected, subprocess.SubprocessError, OSError, ValueError, KeyError, TypeError, IndexError, zipfile.BadZipFile):
        print("Native checkpoint unavailable; no reuse authorized.")


if __name__ == "__main__":
    main()
